package io.github.thejohnd0e.fotolan.frame

import androidx.lifecycle.ViewModel
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.settings.SlideshowSettings
import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.viewer.PhotoDecodeException
import io.github.thejohnd0e.fotolan.viewer.Viewport
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

/** Why the slideshow stopped advancing. */
sealed interface FrameStop {
    /** Listing failed, or the connection failed while reading a photo. */
    data class Library(val failure: LibraryFailure) : FrameStop
    data object NoPhotos : FrameStop
    data object AllUnreadable : FrameStop
}

sealed interface FrameState<out T> {
    data object Idle : FrameState<Nothing>
    data class Starting(val folder: FolderRef) : FrameState<Nothing>
    data class Showing<T>(val folder: FolderRef, val photo: PhotoRef, val image: T) : FrameState<T>
    /** Not advancing. [lastImage] stays on screen behind the message, if one was shown. */
    data class Stopped<T>(
        val folder: FolderRef,
        val reason: FrameStop,
        val lastImage: T?,
        val beforeFirstPhoto: Boolean,
    ) : FrameState<T>
}

/**
 * Slideshow (on TV, the photo frame) over exactly one folder (no subfolders). Order and time per slide come from [settings], read
 * when a slideshow starts and again after a pause. Each slide stays that long after it is shown; the timer never runs while a photo loads. Unreadable photos are skipped once per cycle;
 * a connection failure or a folder with nothing showable stops advancing until [retry]. Nothing is
 * retried automatically.
 */
class FrameViewModel<T : Any>(
    private val library: PhotoLibrary,
    private val load: suspend (PhotoRef, Viewport) -> T,
    private val random: Random = Random.Default,
    private val settings: suspend () -> SlideshowSettings = { SlideshowSettings() },
    /** The order of the photos when they are not shuffled. */
    private val order: suspend () -> PhotoOrder = { PhotoOrder.DEFAULT },
) : ViewModel() {
    private val _state = MutableStateFlow<FrameState<T>>(FrameState.Idle)
    val state: StateFlow<FrameState<T>> = _state.asStateFlow()

    private val _paused = MutableStateFlow(false)

    /** True while the user holds the photo on screen; see [pause]. */
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private var folder: FolderRef? = null
    private var viewport = Viewport(1, 1)
    private var cycle: ShuffleCycle? = null
    private var photos: List<PhotoRef> = emptyList()
    private var shuffled = true
    private var photoCount = 0
    private var slideMillis = 0L
    private var pending: PhotoRef? = null
    private val failedSinceShown = mutableSetOf<PhotoRef>()
    private var lastImage: T? = null
    private var lastPhoto: PhotoRef? = null
    private var job: Job? = null

    fun start(folder: FolderRef, viewport: Viewport) {
        reset()
        this.folder = folder
        this.viewport = viewport
        _state.value = FrameState.Starting(folder)
        play()
    }

    /**
     * Resumes after a stop. After a connection failure the photo that failed is tried again; an empty
     * or entirely unreadable folder is listed again from scratch. The last photo stays on screen meanwhile.
     */
    fun retry() {
        val stopped = _state.value as? FrameState.Stopped ?: return
        if (stopped.reason !is FrameStop.Library) {
            cycle = null
            pending = null
            failedSinceShown.clear()
        }
        val image = lastImage
        val photo = lastPhoto
        _state.value = if (image != null && photo != null) FrameState.Showing(stopped.folder, photo, image) else FrameState.Starting(stopped.folder)
        play()
    }

    fun stop() {
        reset()
        _state.value = FrameState.Idle
    }

    /** Holds the photo on screen until [resume]. Only while a photo is shown; a stopped slideshow has [retry]. */
    fun pause() {
        if (_state.value !is FrameState.Showing || _paused.value) return
        job?.cancel() // also a photo still loading: it is loaded again after resume
        job = null
        _paused.value = true
    }

    /**
     * Goes on; the photo on screen first stays its full time again. Time and order are read again, as
     * they may have changed during the pause; a new order begins after the photo on screen.
     */
    fun resume() {
        if (!_paused.value) return
        _paused.value = false
        play(holdFirst = true)
    }

    override fun onCleared() {
        job?.cancel()
    }

    private fun reset() {
        job?.cancel()
        job = null
        _paused.value = false
        folder = null
        cycle = null
        photos = emptyList()
        photoCount = 0
        pending = null
        failedSinceShown.clear()
        lastImage = null
        lastPhoto = null
    }

    private fun play(holdFirst: Boolean = false) {
        val folder = folder ?: return
        job?.cancel()
        job = viewModelScope.launch {
            if (cycle == null) {
                val photos = try {
                    order().sort(library.list(folder).photos)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LibraryException) {
                    ensureActive()
                    stopWith(folder, FrameStop.Library(e.failure))
                    return@launch
                } catch (e: Exception) {
                    ensureActive()
                    stopWith(folder, FrameStop.Library(LibraryFailure.IO))
                    return@launch
                }
                ensureActive()
                if (photos.isEmpty()) {
                    stopWith(folder, FrameStop.NoPhotos)
                    return@launch
                }
                this@FrameViewModel.photos = photos
                photoCount = photos.size
                val chosen = settings()
                slideMillis = chosen.seconds * 1_000L
                shuffled = chosen.shuffle
                cycle = ShuffleCycle(photos, random, chosen.shuffle)
            }
            if (holdFirst) {
                val chosen = settings()
                ensureActive()
                slideMillis = chosen.seconds * 1_000L
                if (chosen.shuffle != shuffled) {
                    shuffled = chosen.shuffle
                    cycle = reordered(chosen.shuffle)
                }
                if (photoCount == 1) return@launch // nothing to change to
                delay(slideMillis)
            }
            while (true) {
                val photo = pending ?: cycle?.next() ?: return@launch
                pending = photo
                val outcome: Outcome<T> = try {
                    Outcome.Shown(load(photo, viewport))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: PhotoDecodeException) {
                    Outcome.Unreadable
                } catch (e: LibraryException) {
                    if (e.failure in SKIPPABLE) Outcome.Unreadable else Outcome.Broken(e.failure)
                } catch (e: Exception) {
                    Outcome.Broken(LibraryFailure.IO)
                }
                ensureActive()
                when (outcome) {
                    is Outcome.Shown -> {
                        pending = null
                        failedSinceShown.clear()
                        cycle?.markDisplayed(photo)
                        lastImage = outcome.image
                        lastPhoto = photo
                        _state.value = FrameState.Showing(folder, photo, outcome.image)
                        if (photoCount == 1) return@launch // nothing to change to
                        delay(slideMillis)
                    }
                    Outcome.Unreadable -> {
                        pending = null
                        failedSinceShown += photo
                        if (failedSinceShown.size >= photoCount) {
                            stopWith(folder, FrameStop.AllUnreadable)
                            return@launch
                        }
                    }
                    is Outcome.Broken -> {
                        stopWith(folder, FrameStop.Library(outcome.failure))
                        return@launch
                    }
                }
            }
        }
    }

    /** A cycle in the new order that begins after the photo on screen. */
    private fun reordered(shuffle: Boolean): ShuffleCycle {
        val last = lastPhoto
        if (shuffle) return ShuffleCycle(photos, random, shuffle = true).also { c -> last?.let(c::markDisplayed) }
        val at = photos.indexOf(last)
        return ShuffleCycle(photos.drop(at + 1) + photos.take(at + 1), random, shuffle = false)
    }

    private fun stopWith(folder: FolderRef, reason: FrameStop) {
        _state.value = FrameState.Stopped(folder, reason, lastImage, beforeFirstPhoto = lastImage == null)
    }

    private sealed interface Outcome<out T> {
        data class Shown<T>(val image: T) : Outcome<T>
        data object Unreadable : Outcome<Nothing>
        data class Broken(val failure: LibraryFailure) : Outcome<Nothing>
    }

    companion object {
        /** Failures that concern one file; the slideshow moves on. Others stop it (connection, sign-in). */
        private val SKIPPABLE = setOf(LibraryFailure.MISSING, LibraryFailure.DENIED, LibraryFailure.TOO_LARGE)
    }
}
