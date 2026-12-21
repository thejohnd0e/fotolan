package io.github.thejohnd0e.fotolan.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the user typed. The password lives only in memory (ViewModel), never in saved UI state. */
data class ShareForm(
    val host: String = "",
    val shareName: String = "",
    val guest: Boolean = false,
    val username: String = "",
    val password: String = "",
    val domain: String = "",
)

enum class FormError { HOST, SHARE, USERNAME, PASSWORD }

data class ShareFormState(
    val loaded: Boolean = false,
    val editing: Boolean = false,
    val form: ShareForm = ShareForm(),
    /** An authenticated profile already has a stored password; an empty field keeps it. */
    val hasSavedPassword: Boolean = false,
    val errors: Set<FormError> = emptySet(),
    val deleteArmed: Boolean = false,
    val done: Boolean = false,
    /** With [done]: the share that was stored, or null when it was deleted. */
    val saved: ShareId? = null,
)

/** Add or edit one share profile. Validation mirrors [ShareProfile]'s rules with user-facing errors. */
class ShareFormViewModel(
    private val store: ConnectionStore,
    /** Cleans up data that refers to a deleted share (favourites, thumbnails). */
    private val onRemoved: suspend (ShareId) -> Unit = {},
) : ViewModel() {
    private val _state = MutableStateFlow(ShareFormState())
    val state: StateFlow<ShareFormState> = _state.asStateFlow()

    private var id: ShareId = ShareId.random()
    private var started = false

    /** Loads [existing] (or starts a new profile). Later calls are ignored, e.g. after rotation. */
    fun start(existing: ShareId?) {
        if (started) return
        started = true
        if (existing == null) {
            _state.value = ShareFormState(loaded = true)
            return
        }
        id = existing
        viewModelScope.launch {
            val profile = store.shares.first().firstOrNull { it.id == existing }
            _state.value = if (profile == null) {
                ShareFormState(loaded = true) // deleted meanwhile: save as a new profile with this id
            } else {
                ShareFormState(
                    loaded = true,
                    editing = true,
                    form = ShareForm(
                        host = profile.host,
                        shareName = profile.path,
                        guest = profile.isGuest,
                        username = profile.username.orEmpty(),
                        domain = profile.domain.orEmpty(),
                    ),
                    hasSavedPassword = !profile.isGuest,
                )
            }
        }
    }

    fun update(transform: (ShareForm) -> ShareForm) {
        _state.update { it.copy(form = transform(it.form), deleteArmed = false) }
    }

    fun save() {
        val current = _state.value
        val form = current.form
        val errors = validate(form, current.hasSavedPassword)
        _state.value = current.copy(errors = errors, deleteArmed = false)
        if (errors.isNotEmpty()) return
        val path = ShareProfile.splitPath(form.shareName)!!
        val profile = ShareProfile(
            id = id,
            host = form.host.trim(),
            shareName = path.first(),
            username = if (form.guest) null else form.username.trim(),
            domain = if (form.guest) null else form.domain.trim().ifEmpty { null },
            folder = path.drop(1),
        )
        val password = if (form.guest || form.password.isEmpty()) null else form.password.toCharArray()
        viewModelScope.launch {
            try {
                store.save(profile, password)
            } finally {
                password?.fill('\u0000')
            }
            _state.update { it.copy(form = it.form.copy(password = ""), done = true, saved = profile.id) }
        }
    }

    /** The first call arms deletion; the second deletes. Any edit disarms it. */
    fun delete() {
        val current = _state.value
        if (!current.editing) return
        if (!current.deleteArmed) {
            _state.value = current.copy(deleteArmed = true)
            return
        }
        viewModelScope.launch {
            store.remove(id)
            onRemoved(id)
            _state.update { it.copy(done = true) }
        }
    }

    companion object {
        fun validate(form: ShareForm, hasSavedPassword: Boolean): Set<FormError> = buildSet {
            val host = form.host.trim()
            if (host.isEmpty() || host.any { it.isWhitespace() || it == '/' || it == '\\' }) add(FormError.HOST)
            // "Photos" or a folder inside it, "Photos/2024".
            if (ShareProfile.splitPath(form.shareName) == null) add(FormError.SHARE)
            if (!form.guest) {
                if (form.username.isBlank()) add(FormError.USERNAME)
                if (form.password.isEmpty() && !hasSavedPassword) add(FormError.PASSWORD)
            }
        }
    }
}
