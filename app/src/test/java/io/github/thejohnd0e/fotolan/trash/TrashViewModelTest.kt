@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.trash

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.PhotoTrash
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.library.TrashItem
import io.github.thejohnd0e.fotolan.library.TrashReceipt
import io.github.thejohnd0e.fotolan.testing.MainDispatcherRule
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TrashViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val share = ShareId("s")
    private val items = mutableListOf(
        TrashItem("b2", listOf("2024"), listOf("IMG_2.jpg"), 300, null),
        TrashItem("b1", emptyList(), listOf("IMG_1.jpg", "IMG_1.CR3"), 700, null),
    )
    private var emptied = 0
    private var changes = 0
    private var failure: LibraryFailure? = null

    private val trash = object : PhotoTrash {
        override suspend fun trash(folder: FolderRef, names: List<String>, withCompanions: Boolean): TrashReceipt = error("unused")
        override suspend fun restore(share: ShareId, batch: String) {
            failure?.let { throw LibraryException(it) }
            items.removeAll { it.batch == batch }
        }
        override suspend fun list(share: ShareId): List<TrashItem> = items.toList()
        override suspend fun empty(share: ShareId) {
            emptied++
            items.clear()
        }
    }

    @Test
    fun listsTheTrashWithItsCountAndSize() = runTest(main.dispatcher.scheduler) {
        val vm = TrashViewModel(trash, share)
        advanceUntilIdle()
        assertEquals(listOf("b2", "b1"), vm.state.value.items!!.map { it.batch })
        assertEquals(3, vm.state.value.count)
        assertEquals(1000L, vm.state.value.bytes)
    }

    @Test
    fun restoreTakesAnItemOutAndTellsTheFolders() = runTest(main.dispatcher.scheduler) {
        val vm = TrashViewModel(trash, share, changed = { changes++ })
        advanceUntilIdle()
        vm.restore(vm.state.value.items!!.first())
        advanceUntilIdle()
        assertEquals(listOf("b1"), vm.state.value.items!!.map { it.batch })
        assertEquals(1, changes)
    }

    @Test
    fun emptyingNeedsTheConfirmation() = runTest(main.dispatcher.scheduler) {
        val vm = TrashViewModel(trash, share)
        advanceUntilIdle()
        vm.empty()
        advanceUntilIdle()
        assertEquals("not without asking", 0, emptied)

        vm.askEmpty()
        assertTrue(vm.state.value.confirming)
        vm.cancelEmpty()
        assertFalse(vm.state.value.confirming)
        vm.empty()
        assertEquals(0, emptied)

        vm.askEmpty()
        vm.empty()
        advanceUntilIdle()
        assertEquals(1, emptied)
        assertTrue(vm.state.value.items!!.isEmpty())
    }

    @Test
    fun aFailureIsShownAndTheListStays() = runTest(main.dispatcher.scheduler) {
        val vm = TrashViewModel(trash, share, changed = { changes++ })
        advanceUntilIdle()
        failure = LibraryFailure.DENIED
        vm.restore(vm.state.value.items!!.first())
        advanceUntilIdle()
        assertEquals(LibraryFailure.DENIED, vm.state.value.failure)
        assertEquals(2, vm.state.value.items!!.size)
        assertEquals(0, changes)
    }
}
