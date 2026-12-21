package io.github.thejohnd0e.fotolan.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoTrash
import io.github.thejohnd0e.fotolan.library.TrashReceipt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Deleting from a folder screen; [folder] is the folder the deleted photos or folders were in. */
sealed interface Culling {
    val folder: FolderRef

    data class Working(override val folder: FolderRef, val count: Int) : Culling

    /** [receipt] can be undone; [first] names one of what went. */
    data class Done(override val folder: FolderRef, val receipt: TrashReceipt) : Culling {
        val first: String get() = receipt.names.first()
        val count: Int get() = receipt.names.size
    }

    data class Undoing(override val folder: FolderRef) : Culling

    data class Failed(override val folder: FolderRef, val failure: LibraryFailure, val undo: Boolean = false) : Culling
}

/**
 * Deletes photos or folders of a folder into the trash of its share and undoes that. One at a time.
 * [removed] takes deleted names out of what is shown; [restored] lists a folder again after an undo.
 */
class CullingViewModel(
    private val trash: PhotoTrash,
    private val companions: suspend () -> Boolean,
    private val removed: (FolderRef, Set<String>) -> Unit,
    private val restored: suspend (FolderRef) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow<Culling?>(null)
    val state: StateFlow<Culling?> = _state.asStateFlow()

    private val busy: Boolean get() = _state.value.let { it is Culling.Working || it is Culling.Undoing }

    /** Moves [names] (photos or folders) of [folder] into the trash. */
    fun delete(folder: FolderRef, names: List<String>) {
        if (names.isEmpty() || busy) return
        _state.value = Culling.Working(folder, names.size)
        viewModelScope.launch {
            _state.value = try {
                val receipt = trash.trash(folder, names, companions())
                removed(folder, receipt.names.toSet())
                Culling.Done(folder, receipt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LibraryException) {
                Culling.Failed(folder, e.failure)
            } catch (e: Exception) {
                Culling.Failed(folder, LibraryFailure.IO)
            }
        }
    }

    fun undo() {
        val done = _state.value as? Culling.Done ?: return
        _state.value = Culling.Undoing(done.folder)
        viewModelScope.launch {
            _state.value = try {
                trash.restore(done.receipt)
                restored(done.folder)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: LibraryException) {
                Culling.Failed(done.folder, e.failure, undo = true)
            } catch (e: Exception) {
                Culling.Failed(done.folder, LibraryFailure.IO, undo = true)
            }
        }
    }

    /** The offer to undo, or the failure, has been seen long enough. */
    fun dismiss() {
        if (!busy) _state.value = null
    }
}
