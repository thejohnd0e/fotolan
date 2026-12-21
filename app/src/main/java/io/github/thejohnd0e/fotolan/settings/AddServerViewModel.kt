package io.github.thejohnd0e.fotolan.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.thejohnd0e.fotolan.discovery.FinderState
import io.github.thejohnd0e.fotolan.discovery.FoundServer
import io.github.thejohnd0e.fotolan.discovery.ServerFinder
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.smb.FolderLister
import io.github.thejohnd0e.fotolan.smb.ServerLogin
import io.github.thejohnd0e.fotolan.smb.ShareLister
import io.github.thejohnd0e.fotolan.smb.SmbErrorMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AddStep { FIND, HOW, PASSWORD, SHARES, FOLDER }

data class AddServerState(
    val step: AddStep = AddStep.FIND,
    val finder: FinderState = FinderState(),
    val server: FoundServer? = null,
    val guest: Boolean = false,
    val username: String = "",
    /** Only in memory, like the server form. */
    val password: String = "",
    val connecting: Boolean = false,
    /** Why signing in failed; shown on the step that asked for it. */
    val failure: LibraryFailure? = null,
    /** The user name or password field is empty. */
    val incomplete: Boolean = false,
    /** Folders the server shows; null when it would not list them, so the name is typed instead. */
    val shares: List<String>? = null,
    /** What to add: a share's name, or "share/folder/..." for a folder inside it. */
    val chosen: Set<String> = emptySet(),
    /** On [AddStep.FOLDER]: the share and the folders gone into, the share first. */
    val browsing: List<String> = emptyList(),
    /** The folders inside [browsing]; null while they are read. */
    val folders: List<String>? = null,
    /** Why the folders inside [browsing] could not be read. */
    val browseFailure: LibraryFailure? = null,
    /** A folder the server does not show (hidden share), typed by hand. */
    val otherShare: String = "",
    /** The typed name has a part that cannot be a folder name. */
    val otherInvalid: Boolean = false,
    /** The servers stored, once done. */
    val saved: List<ShareId>? = null,
)

/**
 * Adding a server step by step: pick one found on the home network, choose how to sign in (name and
 * password, or explicitly as a guest), then the folders to show. Signing in is checked by asking the
 * server for its folders; a wrong password never turns into guest access. Each chosen folder is saved
 * as its own server entry.
 */
class AddServerViewModel(
    private val finder: ServerFinder,
    private val lister: ShareLister,
    private val folderLister: FolderLister,
    private val store: ConnectionStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _state = MutableStateFlow(AddServerState())
    val state: StateFlow<AddServerState> = _state.asStateFlow()

    private var search: Job? = null
    private var connect: Job? = null
    private var browse: Job? = null

    init {
        search()
    }

    /** Looks for servers again. */
    fun search() {
        search?.cancel()
        search = viewModelScope.launch { finder.find().collect { found -> _state.update { it.copy(finder = found) } } }
    }

    fun choose(server: FoundServer) {
        _state.update { it.copy(step = AddStep.HOW, server = server, failure = null) }
    }

    /** Guest goes straight to the folders; an account asks for its name and password first. */
    fun signIn(guest: Boolean) {
        _state.update { it.copy(guest = guest, failure = null, incomplete = false, step = if (guest) AddStep.HOW else AddStep.PASSWORD) }
        if (guest) connect()
    }

    fun update(username: String = _state.value.username, password: String = _state.value.password) {
        _state.update { it.copy(username = username, password = password, incomplete = false, failure = null) }
    }

    fun connect() {
        val s = _state.value
        val server = s.server ?: return
        if (s.connecting) return
        if (!s.guest && (s.username.isBlank() || s.password.isEmpty())) {
            _state.update { it.copy(incomplete = true) }
            return
        }
        _state.update { it.copy(connecting = true, failure = null) }
        connect = viewModelScope.launch {
            val password = if (s.guest) null else s.password.toCharArray()
            val login = ServerLogin(server.address, if (s.guest) null else s.username.trim(), password)
            try {
                val shares = withContext(io) { lister.listShares(login) }.filter { it.visible }.map { it.name }
                _state.update {
                    // A single folder is surely the one; of several, none is chosen for the user.
                    it.copy(connecting = false, step = AddStep.SHARES, shares = shares, chosen = shares.singleOrNull()?.let(::setOf).orEmpty())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when (val failure = SmbErrorMapper.map(e)) {
                    // Signed in, but the list was refused or not understood: the name is typed instead.
                    LibraryFailure.DENIED, LibraryFailure.IO, LibraryFailure.MISSING ->
                        _state.update { it.copy(connecting = false, step = AddStep.SHARES, shares = null, chosen = emptySet()) }
                    else -> _state.update { it.copy(connecting = false, failure = failure) }
                }
            } finally {
                password?.fill('\u0000')
            }
        }
    }

    /** Opens [share] to pick a folder inside it, as one goes through folders. */
    fun browse(share: String) = open(listOf(share))

    /** Into the folder [name] of the one on screen. */
    fun enter(name: String) = open(_state.value.browsing + name)

    /** The folder on screen is chosen; back to the list of folders to add. */
    fun pickHere() {
        val path = _state.value.browsing.joinToString("/")
        if (path.isEmpty()) return
        browse?.cancel()
        _state.update { it.copy(step = AddStep.SHARES, chosen = it.chosen + path, browsing = emptyList(), folders = null, browseFailure = null) }
    }

    private fun open(path: List<String>) {
        val s = _state.value
        val server = s.server ?: return
        browse?.cancel()
        _state.update { it.copy(step = AddStep.FOLDER, browsing = path, folders = null, browseFailure = null) }
        browse = viewModelScope.launch {
            val password = if (s.guest) null else s.password.toCharArray()
            val login = ServerLogin(server.address, if (s.guest) null else s.username.trim(), password)
            try {
                val folders = withContext(io) { folderLister.listFolders(login, path.first(), path.drop(1)) }
                _state.update { if (it.browsing == path) it.copy(folders = folders) else it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val failure = SmbErrorMapper.map(e)
                _state.update { if (it.browsing == path) it.copy(folders = emptyList(), browseFailure = failure) else it }
            } finally {
                password?.fill('\u0000')
            }
        }
    }

    fun toggle(share: String) {
        _state.update { it.copy(chosen = if (share in it.chosen) it.chosen - share else it.chosen + share) }
    }

    fun updateOther(name: String) {
        _state.update { it.copy(otherShare = name, otherInvalid = false) }
    }

    /** Saves one server entry for each chosen folder. Does nothing while no folder is chosen. */
    fun save() {
        val s = _state.value
        val server = s.server ?: return
        val other = s.otherShare.trim().takeIf { it.isNotEmpty() }?.let { typed ->
            ShareProfile.splitPath(typed) ?: run {
                _state.update { it.copy(otherInvalid = true) }
                return
            }
        }
        // The chosen in the order they are listed: each share, then folders picked inside it.
        val paths = (s.chosen.sortedWith(String.CASE_INSENSITIVE_ORDER).mapNotNull(ShareProfile::splitPath) + listOfNotNull(other))
            .distinct()
        if (paths.isEmpty() || s.saved != null) return
        viewModelScope.launch {
            val saved = paths.map { path ->
                val profile = ShareProfile(
                    id = ShareId.random(),
                    host = server.address,
                    shareName = path.first(),
                    username = if (s.guest) null else s.username.trim(),
                    domain = null,
                    folder = path.drop(1),
                )
                val password = if (s.guest) null else s.password.toCharArray()
                try {
                    store.save(profile, password)
                } finally {
                    password?.fill('\u0000')
                }
                profile.id
            }
            _state.update { it.copy(password = "", saved = saved) }
        }
    }

    /** One step back, or one folder up while picking a folder; false on the first step (leave the screen). */
    fun back(): Boolean {
        val s = _state.value
        if (s.step == AddStep.FOLDER) {
            if (s.browsing.size > 1) {
                open(s.browsing.dropLast(1))
            } else {
                browse?.cancel()
                _state.update { it.copy(step = AddStep.SHARES, browsing = emptyList(), folders = null, browseFailure = null) }
            }
            return true
        }
        connect?.cancel()
        val previous = when (s.step) {
            AddStep.FIND -> return false
            AddStep.HOW -> AddStep.FIND
            AddStep.PASSWORD -> AddStep.HOW
            AddStep.SHARES -> if (s.guest) AddStep.HOW else AddStep.PASSWORD
            AddStep.FOLDER -> AddStep.SHARES
        }
        _state.update { it.copy(step = previous, connecting = false, failure = null, incomplete = false) }
        return true
    }
}
