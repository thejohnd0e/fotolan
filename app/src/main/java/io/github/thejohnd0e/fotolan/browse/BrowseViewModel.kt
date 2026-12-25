package io.github.thejohnd0e.fotolan.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface FolderState {
    data object Idle : FolderState
    data class Loading(val folder: FolderRef) : FolderState

    /** The photos of [contents] are in [order]. */
    data class Loaded(val folder: FolderRef, val contents: FolderContents, val order: PhotoOrder = PhotoOrder.DEFAULT) : FolderState
    data class Failed(val folder: FolderRef, val failure: LibraryFailure) : FolderState
}

private val FolderState.folder: FolderRef?
    get() = when (this) {
        FolderState.Idle -> null
        is FolderState.Loading -> folder
        is FolderState.Loaded -> folder
        is FolderState.Failed -> folder
    }

/**
 * Shows one folder at a time. A folder that was listed before appears at once, exactly as it was; if
 * that was a while ago, changes on the server are then picked up quietly. [retry] and [refresh] always
 * ask the server. Photos are in the chosen [order]; a new choice reorders the folder on screen at once.
 * Also remembers, per folder, which entry should get focus when it is shown again.
 */
class BrowseViewModel(
    private val listings: FolderListings,
    order: Flow<PhotoOrder> = flowOf(PhotoOrder.DEFAULT),
) : ViewModel() {
    private val _state = MutableStateFlow<FolderState>(FolderState.Idle)
    val state: StateFlow<FolderState> = _state.asStateFlow()

    private val _refreshing = MutableStateFlow(false)

    /** A [refresh] is running; the folder stays on screen meanwhile. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _refreshes = MutableStateFlow(0)

    /** Counts finished refreshes: thumbnails that failed before are then tried again. */
    val refreshes: StateFlow<Int> = _refreshes.asStateFlow()

    private val _unanswered = MutableStateFlow(false)

    /** The server could not list the folder on screen the last time it was asked. */
    val unanswered: StateFlow<Boolean> = _unanswered.asStateFlow()

    /** Counts calls of [edit]: a listing that was on its way meanwhile may be from before the change. */
    private var edits = 0

    private val focusKeys = mutableMapOf<FolderRef, String>()
    private var job: Job? = null
    private var order = PhotoOrder.DEFAULT

    init {
        viewModelScope.launch {
            order.collect { chosen ->
                this@BrowseViewModel.order = chosen
                val current = _state.value
                if (current is FolderState.Loaded && current.order != chosen) _state.value = loaded(current.folder, current.contents)
            }
        }
    }

    fun openFolder(folder: FolderRef) {
        val current = _state.value
        val known = if (current.folder == folder && current !is FolderState.Failed) {
            if (current is FolderState.Loading) return
            (current as FolderState.Loaded).contents
        } else {
            listings.cached(folder)
        }
        if (known == null) {
            load(folder)
        } else {
            stop()
            _unanswered.value = false
            _state.value = loaded(folder, known)
            if (!listings.isFresh(folder)) updateQuietly(folder)
        }
    }

    fun retry() {
        _state.value.folder?.let(::load)
    }

    /** Lists the folder again while it stays on screen. A failure replaces it: its photos cannot be opened either. */
    fun refresh() {
        val folder = _state.value.folder ?: return
        stop()
        _refreshing.value = true
        job = viewModelScope.launch {
            _state.value = list(folder)
            _refreshes.update { it + 1 }
            _refreshing.value = false // a cancelled refresh was already cleared by stop()
        }
    }

    /**
     * Lists [folder] again quietly whenever what is shown is [everyMillis] old, until cancelled. The time counts
     * from the end of a listing, so a slow server is never asked twice at once; while it does not answer, the
     * folder stays on screen and it is asked again after the same time.
     */
    suspend fun keepUpdated(folder: FolderRef, everyMillis: Long) {
        delay(listings.millisUntilAge(folder, everyMillis))
        while (true) {
            val listed = update(folder)
            delay(if (listed) listings.millisUntilAge(folder, everyMillis).coerceAtLeast(MIN_PAUSE_MILLIS) else everyMillis)
        }
    }

    /** Waits for the listing that is running, or lists [folder] quietly; false if that failed or [folder] is not on screen. */
    private suspend fun update(folder: FolderRef): Boolean {
        if (_state.value.folder != folder) return false
        val running = job?.takeIf { it.isActive }
        if (running != null) {
            running.join()
        } else {
            val mine = updateQuietly(folder)
            try {
                mine.join()
            } finally {
                mine.cancel() // nobody waits for it any more: the list is to hold still
            }
        }
        return !_unanswered.value
    }

    /** [folder] changed on the server, e.g. a photo was deleted: show it changed if it is on screen. */
    fun edit(folder: FolderRef, change: (FolderContents) -> FolderContents) {
        edits++
        val current = _state.value
        if (current is FolderState.Loaded && current.folder == folder) _state.value = loaded(folder, change(current.contents))
    }

    /** The share was edited or deleted: what was listed with the old settings is no longer true. */
    fun shareChanged(id: ShareId) {
        if (_state.value.folder?.shareId != id) return
        stop()
        _state.value = FolderState.Idle
    }

    fun rememberFocus(folder: FolderRef, key: String) {
        focusKeys[folder] = key
    }

    fun focusKey(folder: FolderRef): String? = focusKeys[folder]

    private fun stop() {
        job?.cancel()
        job = null
        _refreshing.value = false
    }

    private fun load(folder: FolderRef) {
        stop()
        _state.value = FolderState.Loading(folder)
        job = viewModelScope.launch { _state.value = list(folder) }
    }

    private fun updateQuietly(folder: FolderRef): Job {
        val editsBefore = edits
        val back = _unanswered.value
        return viewModelScope.launch {
            val result = list(folder)
            // Offline now? The folder as it was is still of use.
            if (result !is FolderState.Loaded || edits != editsBefore) return@launch
            if (back || result != _state.value) _refreshes.update { it + 1 }
            _state.value = result
        }.also { job = it }
    }

    private fun loaded(folder: FolderRef, contents: FolderContents) =
        FolderState.Loaded(folder, contents.copy(photos = order.sort(contents.photos)), order)

    private suspend fun list(folder: FolderRef): FolderState {
        val result = try {
            loaded(folder, listings.reload(folder))
        } catch (e: CancellationException) {
            throw e
        } catch (e: LibraryException) {
            FolderState.Failed(folder, e.failure)
        } catch (e: Exception) {
            FolderState.Failed(folder, LibraryFailure.IO)
        }
        currentCoroutineContext().ensureActive() // a superseded listing never replaces the current one
        _unanswered.value = result is FolderState.Failed
        return result
    }

    private companion object {
        /** Between two quiet listings in any case, whatever the clock says. */
        const val MIN_PAUSE_MILLIS = 1_000L
    }
}
