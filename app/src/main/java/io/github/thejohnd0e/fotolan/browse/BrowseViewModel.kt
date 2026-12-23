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

    /** [folder] changed on the server, e.g. a photo was deleted: show it changed if it is on screen. */
    fun edit(folder: FolderRef, change: (FolderContents) -> FolderContents) {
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

    private fun updateQuietly(folder: FolderRef) {
        job = viewModelScope.launch {
            val result = list(folder)
            if (result is FolderState.Loaded) _state.value = result // offline now? the folder as it was is still of use
        }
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
        return result
    }
}
