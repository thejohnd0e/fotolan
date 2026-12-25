package io.github.thejohnd0e.fotolan.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.frame.FrameStop
import io.github.thejohnd0e.fotolan.frame.ShuffleCycle
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.TrashReceipt
import io.github.thejohnd0e.fotolan.settings.SlideshowSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Size of the area a photo is shown in, in pixels. Shared by the viewer and the frame. */
data class Viewport(val widthPx: Int, val heightPx: Int) {
    init {
        require(widthPx > 0 && heightPx > 0) { "Empty viewport" }
    }
}

sealed interface PhotoError {
    data class Library(val failure: LibraryFailure) : PhotoError
    data object Undecodable : PhotoError
}

sealed interface ImageState<out T> {
    data object Loading : ImageState<Nothing>
    data class Ready<T>(val image: T) : ImageState<T>
    data class Failed(val error: PhotoError) : ImageState<Nothing>
}

/**
 * One photo of [photos] on screen. [playing]: photos change by themselves. [stop]: why they stopped
 * changing by themselves; cleared by the next action of the user.
 */
data class ViewerState<out T>(
    val photos: List<PhotoRef>,
    val index: Int,
    val image: ImageState<T>,
    val playing: Boolean = false,
    val stop: FrameStop? = null,
) {
    val photo: PhotoRef get() = photos[index]
    val hasPrevious: Boolean get() = index > 0
    val hasNext: Boolean get() = index < photos.lastIndex
}

/** Deleting the photo on screen: on its way, done (and can be undone for a while), or failed. */
sealed interface Deletion {
    val photo: PhotoRef

    data class Working(override val photo: PhotoRef) : Deletion

    /** [photo] is in the trash; it was at [index] of the list. */
    data class Done(override val photo: PhotoRef, val index: Int, val receipt: TrashReceipt) : Deletion

    data class Undoing(override val photo: PhotoRef) : Deletion

    /** Deleting, or with [undo] putting back, failed; the photo is where it was. */
    data class Failed(override val photo: PhotoRef, val failure: LibraryFailure, val undo: Boolean = false) : Deletion
}

/**
 * Photos of one folder, like a video player. Opening a photo shows exactly that photo and never starts
 * playing; paging by hand stops at both ends. [play] makes the photos change by themselves from the one
 * on screen: each stays the chosen time after it is shown while the next one loads, unreadable files are
 * skipped, and a connection failure stops playing on the photo shown. Order and time come from
 * [settings]; call [settingsChanged] after they change. Only the photo on screen and the next one are
 * loaded; the few most recent results are kept so paging back is instant.
 */
class PhotoPlayerViewModel<T : Any>(
    private val load: suspend (PhotoRef, Viewport) -> T,
    private val settings: suspend () -> SlideshowSettings = { SlideshowSettings() },
    private val random: Random = Random.Default,
    /** Moves a photo into the trash of its share; null where photos cannot be deleted. */
    private val delete: (suspend (PhotoRef) -> TrashReceipt)? = null,
    private val restore: suspend (TrashReceipt) -> Unit = {},
) : ViewModel() {
    private val _state = MutableStateFlow<ViewerState<T>?>(null)

    /** The photo on screen; null before [open], after [close], and when the last photo was deleted. */
    val state: StateFlow<ViewerState<T>?> = _state.asStateFlow()

    private val _deletion = MutableStateFlow<Deletion?>(null)
    val deletion: StateFlow<Deletion?> = _deletion.asStateFlow()

    val canDelete: Boolean get() = delete != null

    /** Changes with every [open] and [close]: a deletion that ends later belongs to a folder no longer shown. */
    private var generation = 0

    private var viewport = Viewport(1, 1)
    private var loadJob: Job? = null
    private var playJob: Job? = null
    private var cycle: ShuffleCycle? = null
    private var cycleShuffled = false

    /** Chosen while the viewer is open; null: the photos are as [open] got them. */
    private var order: PhotoOrder? = null

    /** False after [close]: then there is nothing to [update]. */
    private var isOpen = false
    private var updateJob: Job? = null

    /** What the folder has by its last listing, in that order. */
    private class Listing(val photos: List<PhotoRef>, val order: PhotoOrder)
    private var latest: Listing? = null

    /** New photos that could not be shown, e.g. broken ones. A changed file is another [PhotoRef] and gets its chance. */
    private val passedOver = mutableSetOf<PhotoRef>()
    private val failedSinceShown = mutableSetOf<PhotoRef>()
    private val recent = object : LinkedHashMap<PhotoRef, T>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PhotoRef, T>) = size > RECENT_SIZE
    }

    fun open(photos: List<PhotoRef>, selected: PhotoRef, viewport: Viewport) {
        val index = photos.indexOf(selected)
        require(index >= 0) { "Selected photo is not in the list" }
        reset()
        isOpen = true
        order = null
        this.viewport = viewport
        show(ViewerState(photos, index, ImageState.Loading))
    }

    /** Photos change by themselves from the one on screen, which first stays its full time. */
    fun play() {
        val s = _state.value ?: return
        if (s.playing) return
        failedSinceShown.clear()
        cycle = null
        _state.value = s.copy(playing = true, stop = null)
        restartTimer()
    }

    /** Holds the photo on screen. */
    fun pause() {
        val s = _state.value ?: return
        playJob?.cancel()
        if (s.playing || s.stop != null) _state.value = s.copy(playing = false, stop = null)
    }

    fun toggle() {
        val s = _state.value ?: return
        if (s.playing) pause() else play()
    }

    fun next() {
        val s = _state.value ?: return
        if (s.hasNext) step(s, s.index + 1)
    }

    fun previous() {
        val s = _state.value ?: return
        if (s.hasPrevious) step(s, s.index - 1)
    }

    /** Jumps to [index] (used by swipe paging); ignored outside the list. */
    fun select(index: Int) {
        val s = _state.value ?: return
        if (index in s.photos.indices && index != s.index) step(s, index)
    }

    /** Paging by hand: while playing, it goes on from the new photo, which gets its full time. */
    private fun step(s: ViewerState<T>, index: Int) {
        cycle = null
        failedSinceShown.clear()
        show(s.copy(index = index, stop = null))
    }

    /**
     * Moves the photo on screen into the trash and shows the next one (the previous one at the end).
     * Pauses playing. One deletion at a time.
     */
    fun delete() {
        val deleteOp = delete ?: return
        val s = _state.value ?: return
        val d = _deletion.value
        if (d is Deletion.Working || d is Deletion.Undoing) return
        pause()
        val photo = s.photo
        val started = generation
        _deletion.value = Deletion.Working(photo)
        viewModelScope.launch {
            val result = runCatching { deleteOp(photo) }
            if (generation != started) return@launch
            result.fold(
                onSuccess = { receipt -> _deletion.value = Deletion.Done(photo, removePhoto(photo), receipt) },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    _deletion.value = Deletion.Failed(photo, (e as? LibraryException)?.failure ?: LibraryFailure.IO)
                },
            )
        }
    }

    /** Puts the deleted photo back where it was and shows it. */
    fun undo() {
        val done = _deletion.value as? Deletion.Done ?: return
        val started = generation
        _deletion.value = Deletion.Undoing(done.photo)
        viewModelScope.launch {
            val result = runCatching { restore(done.receipt) }
            if (generation != started) return@launch
            result.fold(
                onSuccess = {
                    _deletion.value = null
                    val s = _state.value
                    if (s == null) {
                        show(ViewerState(listOf(done.photo), 0, ImageState.Loading))
                    } else {
                        val list = s.photos.toMutableList().apply { add(minOf(done.index, size), done.photo) }
                        val photos = order?.sort(list) ?: list // its old place was in the old order
                        cycle = null
                        show(s.copy(photos = photos, index = photos.indexOf(done.photo), playing = false, stop = null))
                    }
                },
                onFailure = { e ->
                    if (e is CancellationException) throw e
                    _deletion.value = Deletion.Failed(done.photo, (e as? LibraryException)?.failure ?: LibraryFailure.IO, undo = true)
                },
            )
        }
    }

    /** The offer to undo, or the failure, has been seen long enough. */
    fun dismissDeletion() {
        val d = _deletion.value
        if (d is Deletion.Done || d is Deletion.Failed) _deletion.value = null
    }

    /** Takes [photo] out of the list and returns where it was; the list may become empty. */
    private fun removePhoto(photo: PhotoRef): Int {
        val s = _state.value ?: return 0
        val at = s.photos.indexOf(photo)
        if (at < 0) return 0
        recent.remove(photo)
        failedSinceShown.remove(photo)
        cycle = null
        val photos = s.photos - photo
        if (photos.isEmpty()) {
            loadJob?.cancel()
            playJob?.cancel()
            _state.value = null
            return at
        }
        val index = if (s.photo == photo) minOf(at, photos.lastIndex) else photos.indexOf(s.photo)
        show(s.copy(photos = photos, index = index, playing = false, stop = null))
        return at
    }

    /** Loads a failed photo again, or goes on playing after a stop. */
    fun retry() {
        val s = _state.value ?: return
        when {
            s.image is ImageState.Failed -> show(s.copy(stop = null))
            s.stop != null -> play()
        }
    }

    /** Order or time changed: the photo on screen gets the new time, the new order begins after it. */
    fun settingsChanged() {
        cycle = null
        if (_state.value?.playing == true) restartTimer()
    }

    /** Puts the photos in [order]. The photo on screen stays, and goes on from its new place. */
    fun reorder(order: PhotoOrder) {
        this.order = order
        val s = _state.value ?: return
        val photos = order.sort(s.photos)
        cycle = null
        _state.value = s.copy(photos = photos, index = photos.indexOf(s.photo))
        if (s.playing) restartTimer()
    }

    /**
     * The folder was listed again and has [photos], in [order]. When the newest photo is on screen, a newer one takes
     * its place, once it is loaded: a file still being copied is tried a few times. Any other photo stays on screen.
     * A photo on its way is shown before the next listing counts, or listings in quick succession would let none through.
     * Does nothing while playing or while a deletion can be undone; call it again afterwards.
     */
    fun update(photos: List<PhotoRef>, order: PhotoOrder) {
        if (!isOpen) return
        latest = Listing(photos, order)
        if (updateJob?.isActive == true) return // it goes on with this one
        updateJob = viewModelScope.launch {
            do {
                val listing = latest ?: return@launch
                takeOver(listing)
            } while (latest !== listing)
        }
    }

    private suspend fun takeOver(listing: Listing) {
        var tries = 0
        while (true) {
            val s = _state.value
            if (s?.playing == true || _deletion.value != null) return
            val target = targetIn(listing.photos, s) ?: return
            if (target == s?.photo || recent[target] != null) return showIn(listing.photos, listing.order, s, target)
            if (loadImage(target) is ImageState.Ready) continue // the user may have paged meanwhile: decide again
            if (latest !== listing) return // the file may be whole by now
            if (++tries < NEW_PHOTO_TRIES) {
                delay(NEW_PHOTO_RETRY_MILLIS)
            } else {
                passedOver += target
                tries = 0
            }
        }
    }

    /** What is to be on screen when the folder has [photos] and [s] is shown now; null: nothing. */
    private fun targetIn(photos: List<PhotoRef>, s: ViewerState<T>?): PhotoRef? {
        val newest = PhotoOrder.newest(photos - passedOver)
        if (s == null) return newest
        val follows = PhotoOrder.newest(s.photos - passedOver)?.name == s.photo.name
        return (if (follows) newest else photos.firstOrNull { it.name == s.photo.name && it !in passedOver }) ?: s.photo
    }

    /** Takes over the new list with [target] on screen, which stays in it even if it is gone from the folder. */
    private fun showIn(photos: List<PhotoRef>, order: PhotoOrder, s: ViewerState<T>?, target: PhotoRef) {
        this.order = order
        val list = if (target in photos) photos else order.sort(photos.filterNot { it.name == target.name } + target)
        val index = list.indexOf(target)
        cycle = null
        when {
            s == null -> show(ViewerState(list, index, ImageState.Loading))
            target == s.photo -> _state.value = s.copy(photos = list, index = index)
            else -> show(s.copy(photos = list, index = index, stop = null))
        }
    }

    fun close() {
        reset()
        isOpen = false
        _state.value = null
    }

    override fun onCleared() {
        reset()
    }

    private fun reset() {
        generation++
        _deletion.value = null
        loadJob?.cancel()
        playJob?.cancel()
        updateJob?.cancel()
        latest = null
        cycle = null
        failedSinceShown.clear()
        passedOver.clear()
        recent.clear()
    }

    /** Puts [target] on screen, loading its photo unless it was shown a moment ago. */
    private fun show(target: ViewerState<T>) {
        loadJob?.cancel()
        val photo = target.photo
        val cached = recent[photo]
        _state.value = target.copy(image = cached?.let { ImageState.Ready(it) } ?: ImageState.Loading)
        if (cached == null) {
            loadJob = viewModelScope.launch {
                val image = loadImage(photo)
                ensureActive()
                _state.update { s -> if (s != null && s.photo == photo) s.copy(image = image) else s }
            }
        }
        if (target.playing) restartTimer() else playJob?.cancel()
    }

    private suspend fun loadImage(photo: PhotoRef): ImageState<T> {
        val image: ImageState<T> = try {
            ImageState.Ready(load(photo, viewport))
        } catch (e: CancellationException) {
            throw e
        } catch (e: LibraryException) {
            ImageState.Failed(PhotoError.Library(e.failure))
        } catch (e: PhotoDecodeException) {
            ImageState.Failed(PhotoError.Undecodable)
        } catch (e: Exception) {
            ImageState.Failed(PhotoError.Library(LibraryFailure.IO))
        }
        if (image is ImageState.Ready) recent[photo] = image.image
        return image
    }

    private fun restartTimer() {
        playJob?.cancel()
        playJob = viewModelScope.launch { playOne() }
    }

    /** Waits for the photo on screen, keeps it its time while the next one loads, then shows that one. */
    private suspend fun playOne() {
        val shown = _state.first { it == null || it.image !is ImageState.Loading } ?: return
        if (shown.photos.size == 1) return // nothing to change to
        val chosen = settings()
        val cycle = cycleFor(shown, chosen)
        when (val image = shown.image) {
            is ImageState.Ready -> {
                cycle.markDisplayed(shown.photo)
                failedSinceShown.clear()
            }
            is ImageState.Failed -> {
                if (!image.error.skippable) return stopWith(null) // its own message says what happened
                failedSinceShown += shown.photo
                return when (val next = findNext(shown, cycle)) {
                    is Next.Photo -> show(shown.copy(index = next.index))
                    is Next.Stop -> stopWith(next.reason)
                }
            }
            ImageState.Loading -> return
        }
        val next = viewModelScope.async { findNext(shown, cycle) }
        try {
            delay(chosen.seconds * 1_000L)
            when (val found = next.await()) {
                is Next.Photo -> if (found.index == shown.index) restartTimer() else show(shown.copy(index = found.index))
                is Next.Stop -> stopWith(found.reason)
            }
        } finally {
            next.cancel()
        }
    }

    /** The next photo of the cycle that can be shown, already loaded. The one on screen may come round again. */
    private suspend fun findNext(shown: ViewerState<T>, cycle: ShuffleCycle): Next {
        while (true) {
            if (failedSinceShown.size >= shown.photos.size) return Next.Stop(FrameStop.AllUnreadable)
            val candidate = cycle.next() ?: return Next.Stop(FrameStop.NoPhotos)
            if (candidate == shown.photo && shown.image is ImageState.Ready) return Next.Photo(shown.index)
            if (candidate in failedSinceShown) continue
            if (recent[candidate] == null) {
                val image = loadImage(candidate)
                if (image is ImageState.Failed) {
                    if (!image.error.skippable) return Next.Stop(FrameStop.Library((image.error as PhotoError.Library).failure))
                    failedSinceShown += candidate
                    continue
                }
            }
            return Next.Photo(shown.photos.indexOf(candidate))
        }
    }

    private fun stopWith(reason: FrameStop?) {
        _state.update { s -> s?.copy(playing = false, stop = reason) }
    }

    /** The cycle for the chosen order; a new one begins after the photo on screen. */
    private fun cycleFor(shown: ViewerState<T>, chosen: SlideshowSettings): ShuffleCycle {
        cycle?.takeIf { cycleShuffled == chosen.shuffle }?.let { return it }
        val photos = shown.photos
        val created = if (chosen.shuffle) {
            ShuffleCycle(photos, random, shuffle = true)
        } else {
            ShuffleCycle(photos.drop(shown.index + 1) + photos.take(shown.index + 1), random, shuffle = false)
        }
        cycle = created
        cycleShuffled = chosen.shuffle
        return created
    }

    private sealed interface Next {
        data class Photo(val index: Int) : Next
        data class Stop(val reason: FrameStop) : Next
    }

    private companion object {
        const val RECENT_SIZE = 3
        const val NEW_PHOTO_TRIES = 5
        const val NEW_PHOTO_RETRY_MILLIS = 2_000L
    }
}

/** Failures that concern one file; playing moves on. Others (connection, sign-in) stop it. */
private val PhotoError.skippable: Boolean
    get() = this is PhotoError.Undecodable || (this is PhotoError.Library && failure in SKIPPABLE)

private val SKIPPABLE = setOf(LibraryFailure.MISSING, LibraryFailure.DENIED, LibraryFailure.TOO_LARGE)
