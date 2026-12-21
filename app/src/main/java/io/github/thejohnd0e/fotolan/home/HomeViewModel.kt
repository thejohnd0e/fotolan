package io.github.thejohnd0e.fotolan.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.thejohnd0e.fotolan.browse.FolderListings
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

sealed interface ServerState {
    data object Loading : ServerState
    data class Loaded(val contents: FolderContents) : ServerState
    data class Failed(val failure: LibraryFailure) : ServerState
}

/** One saved server on the home screen, with the top folder of its share. */
data class HomeServer(val profile: ShareProfile, val state: ServerState) {
    val root: FolderRef get() = FolderRef.root(profile.id)
}

/**
 * The home screen: the top folders of every saved server, listed at the same time and independently, so
 * one that is switched off does not hold up the others.
 */
class HomeViewModel(shares: Flow<List<ShareProfile>>, private val listings: FolderListings) : ViewModel() {
    private val states = MutableStateFlow<Map<ShareId, ServerState>>(emptyMap())
    private val jobs = mutableMapOf<ShareId, Job>()

    /** Null until the saved servers are read. */
    val servers: StateFlow<List<HomeServer>?> =
        combine(shares, states) { profiles, states -> profiles.map { HomeServer(it, states[it.id] ?: ServerState.Loading) } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val _refreshes = MutableStateFlow(0)

    /** Changes when covers and counts should be looked up again. */
    val refreshes: StateFlow<Int> = _refreshes.asStateFlow()

    init {
        viewModelScope.launch {
            shares.collect { profiles ->
                val ids = profiles.map { it.id }.toSet()
                (states.value.keys - ids).forEach { gone ->
                    jobs.remove(gone)?.cancel()
                    states.update { it - gone }
                }
                ids.filter { it !in states.value }.forEach(::load)
            }
        }
    }

    /**
     * The home screen came to the front. Looks for changes on servers listed a while ago and tries the
     * unreachable ones again, without taking away what is shown.
     */
    fun shown() {
        val old = states.value.filter { (id, state) ->
            jobs[id]?.isActive != true && (state is ServerState.Failed || !listings.isFresh(FolderRef.root(id)))
        }
        if (old.isEmpty()) return
        val updates = old.map { (id, before) ->
            start(id) {
                val now = list(id)
                // A TV waking up has no network for a moment; keep the folders, opening one tells the truth.
                if (now is ServerState.Loaded || before is ServerState.Failed) set(id, now)
            }
        }
        viewModelScope.launch {
            updates.joinAll()
            _refreshes.update { it + 1 }
        }
    }

    /** Lists everything again because the user asked; the screen stays as it is meanwhile. */
    fun refresh() {
        if (_refreshing.value) return
        _refreshing.value = true
        val updates = states.value.keys.map { id ->
            listings.forget(id) // covers and counts too
            start(id) { set(id, list(id)) }
        }
        viewModelScope.launch {
            updates.joinAll()
            _refreshing.value = false
            _refreshes.update { it + 1 }
        }
    }

    /** Lists one server from scratch: after a failure, or because its settings changed. */
    fun load(id: ShareId) {
        set(id, ServerState.Loading)
        start(id) { set(id, list(id)) }
    }

    private fun start(id: ShareId, block: suspend () -> Unit): Job {
        jobs[id]?.cancel()
        return viewModelScope.launch { block() }.also { jobs[id] = it }
    }

    private fun set(id: ShareId, state: ServerState) = states.update { it + (id to state) }

    private suspend fun list(id: ShareId): ServerState {
        val result = try {
            ServerState.Loaded(listings.reload(FolderRef.root(id)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: LibraryException) {
            ServerState.Failed(e.failure)
        } catch (e: Exception) {
            ServerState.Failed(LibraryFailure.IO)
        }
        currentCoroutineContext().ensureActive()
        return result
    }
}

/** The cards of one server on the home screen. */
data class HomeShelf(
    /** The share itself, when there are photos right in its top folder. */
    val root: FolderRef?,
    val folders: List<FolderRef>,
    /** How many folders there are when [folders] is only the beginning, otherwise 0. */
    val total: Int,
)

fun homeShelf(root: FolderRef, contents: FolderContents): HomeShelf {
    // A card "All folders" in place of a single missing one would save nothing.
    val cut = contents.folders.size > SHELF_FOLDERS + 1
    return HomeShelf(
        root = root.takeIf { contents.photos.isNotEmpty() },
        folders = if (cut) contents.folders.take(SHELF_FOLDERS) else contents.folders,
        total = if (cut) contents.folders.size else 0,
    )
}

const val SHELF_FOLDERS = 12
