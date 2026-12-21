@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.browse

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoTrash
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.library.TrashItem
import io.github.thejohnd0e.fotolan.library.TrashReceipt
import io.github.thejohnd0e.fotolan.testing.MainDispatcherRule
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class CullingViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val folder = FolderRef.root(ShareId("s"))
    private val calls = mutableListOf<String>()
    private var failure: LibraryFailure? = null
    private var companions = true

    private val trash = object : PhotoTrash {
        override suspend fun trash(folder: FolderRef, names: List<String>, withCompanions: Boolean): TrashReceipt {
            failure?.let { throw LibraryException(it) }
            calls += "trash $names $withCompanions"
            return TrashReceipt(folder, names, "b")
        }
        override suspend fun restore(share: ShareId, batch: String) {
            calls += "restore $batch"
        }
        override suspend fun list(share: ShareId): List<TrashItem> = emptyList()
        override suspend fun empty(share: ShareId) = Unit
    }

    private fun viewModel() = CullingViewModel(
        trash,
        companions = { companions },
        removed = { f, names -> calls += "removed ${f == folder} ${names.sorted()}" },
        restored = { calls += "relisted ${it == folder}" },
    )

    @Test
    fun deletesSeveralAsOneAndUndoes() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.delete(folder, listOf("a.jpg", "b.jpg"))
        advanceUntilIdle()
        val done = vm.state.value as Culling.Done
        assertEquals(2, done.count)
        assertEquals("a.jpg", done.first)

        vm.undo()
        advanceUntilIdle()
        assertNull(vm.state.value)
        assertEquals(listOf("trash [a.jpg, b.jpg] true", "removed true [a.jpg, b.jpg]", "restore b", "relisted true"), calls)
    }

    @Test
    fun theCompanionSettingIsPassedOn() = runTest(main.dispatcher.scheduler) {
        companions = false
        val vm = viewModel()
        vm.delete(folder, listOf("a.jpg"))
        advanceUntilIdle()
        assertEquals("trash [a.jpg] false", calls.first())
    }

    @Test
    fun aRefusalIsShownAndNothingIsRemoved() = runTest(main.dispatcher.scheduler) {
        failure = LibraryFailure.DENIED
        val vm = viewModel()
        vm.delete(folder, listOf("a.jpg"))
        advanceUntilIdle()
        assertEquals(Culling.Failed(folder, LibraryFailure.DENIED), vm.state.value)
        assertEquals(emptyList<String>(), calls)
        vm.dismiss()
        assertNull(vm.state.value)
    }

    @Test
    fun nothingPickedDeletesNothing() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.delete(folder, emptyList())
        advanceUntilIdle()
        assertNull(vm.state.value)
        assertEquals(emptyList<String>(), calls)
    }
}
