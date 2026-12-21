package io.github.thejohnd0e.fotolan.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoTrash
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.library.TrashItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The trash of one share. [items] is null until listed. [working]: a restore or the emptying runs.
 * [confirming]: "Empty trash" was pressed and waits for the confirmation.
 */
data class TrashState(
    val items: List<TrashItem>? = null,
    val failure: LibraryFailure? = null,
    val working: Boolean = false,
    val confirming: Boolean = false,
) {
    val bytes: Long get() = items.orEmpty().sumOf { it.bytes }
    val count: Int get() = items.orEmpty().sumOf { it.names.size }
}

/** Lists, restores from and empties the trash of [share]; [changed] runs after anything came back or went. */
class TrashViewModel(
    private val trash: PhotoTrash,
    private val share: ShareId,
    private val changed: () -> Unit = {},
) : ViewModel() {
    private val _state = MutableStateFlow(TrashState())
    val state: StateFlow<TrashState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() = run(changes = false) { }

    fun restore(item: TrashItem) = run(changes = true) { trash.restore(share, item.batch) }

    fun askEmpty() {
        if (_state.value.items.orEmpty().isNotEmpty()) _state.update { it.copy(confirming = true) }
    }

    fun cancelEmpty() = _state.update { it.copy(confirming = false) }

    /** Erases the trash; only after [askEmpty]. */
    fun empty() {
        if (!_state.value.confirming) return
        run(changes = false) { trash.empty(share) }
    }

    /** Does [action] and lists the trash again; one at a time. */
    private fun run(changes: Boolean, action: suspend () -> Unit) {
        if (_state.value.working) return
        _state.update { it.copy(working = true, confirming = false, failure = null) }
        viewModelScope.launch {
            var failure: LibraryFailure? = null
            try {
                action()
                if (changes) changed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: LibraryException) {
                failure = e.failure
            }
            val items = try {
                trash.list(share)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LibraryException) {
                failure = failure ?: e.failure
                _state.value.items
            }
            _state.value = TrashState(items = items, failure = failure)
        }
    }
}
