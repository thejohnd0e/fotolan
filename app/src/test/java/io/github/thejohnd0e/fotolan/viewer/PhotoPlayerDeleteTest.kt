@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.viewer

import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.library.TrashReceipt
import io.github.thejohnd0e.fotolan.settings.SlideshowSettings
import io.github.thejohnd0e.fotolan.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PhotoPlayerDeleteTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val folder = FolderRef.root(ShareId("s"))
    private val photos = listOf("a.jpg", "b.jpg", "c.jpg").map(folder::photo)
    private val viewport = Viewport(1080, 1920)
    private val trashed = mutableListOf<PhotoRef>()
    private val restored = mutableListOf<TrashReceipt>()
    private var deleteFailure: LibraryException? = null
    private var gate: CompletableDeferred<Unit>? = null

    private fun viewModel(canDelete: Boolean = true) = PhotoPlayerViewModel(
        { photo, _ -> "image:${photo.name}" },
        settings = { SlideshowSettings(shuffle = false, seconds = 5) },
        delete = if (!canDelete) null else { photo ->
            gate?.await()
            deleteFailure?.let { throw it }
            trashed += photo
            TrashReceipt(photo.folder, listOf(photo.name), "batch-${photo.name}")
        },
        restore = { restored += it },
    )

    @Test
    fun deletingShowsTheNextPhotoAndOffersUndo() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[1], viewport)
        advanceUntilIdle()
        vm.delete()
        advanceUntilIdle()

        assertEquals(listOf(photos[1]), trashed)
        val s = vm.state.value!!
        assertEquals(listOf(photos[0], photos[2]), s.photos)
        assertEquals(photos[2], s.photo)
        assertEquals(ImageState.Ready("image:c.jpg"), s.image)
        assertEquals(Deletion.Done(photos[1], 1, TrashReceipt(folder, listOf("b.jpg"), "batch-b.jpg")), vm.deletion.value)
    }

    @Test
    fun deletingTheLastPhotoOfTheListShowsThePreviousOne() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[2], viewport)
        advanceUntilIdle()
        vm.delete()
        advanceUntilIdle()
        assertEquals(photos[1], vm.state.value!!.photo)
    }

    @Test
    fun undoPutsThePhotoBackInItsPlaceAndShowsIt() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[1], viewport)
        advanceUntilIdle()
        vm.delete()
        advanceUntilIdle()
        vm.undo()
        advanceUntilIdle()

        assertEquals(listOf(TrashReceipt(folder, listOf("b.jpg"), "batch-b.jpg")), restored)
        assertEquals(photos, vm.state.value!!.photos)
        assertEquals(photos[1], vm.state.value!!.photo)
        assertNull(vm.deletion.value)
    }

    @Test
    fun deletingEveryPhotoLeavesNoneAndUndoBringsOneBack() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(listOf(photos[0]), photos[0], viewport)
        advanceUntilIdle()
        vm.delete()
        advanceUntilIdle()
        assertNull(vm.state.value)
        assertTrue(vm.deletion.value is Deletion.Done)

        vm.undo()
        advanceUntilIdle()
        assertEquals(listOf(photos[0]), vm.state.value!!.photos)
        assertEquals(ImageState.Ready("image:a.jpg"), vm.state.value!!.image)
    }

    @Test
    fun deletingPausesASlideshow() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        advanceUntilIdle()
        vm.play()
        runCurrent()
        vm.delete()
        advanceUntilIdle()
        assertFalse(vm.state.value!!.playing)
    }

    @Test
    fun aRefusedDeleteKeepsThePhotoAndSaysWhy() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        deleteFailure = LibraryException(LibraryFailure.DENIED)
        vm.open(photos, photos[1], viewport)
        advanceUntilIdle()
        vm.delete()
        advanceUntilIdle()

        assertEquals(photos, vm.state.value!!.photos)
        assertEquals(photos[1], vm.state.value!!.photo)
        assertEquals(Deletion.Failed(photos[1], LibraryFailure.DENIED), vm.deletion.value)
        vm.dismissDeletion()
        assertNull(vm.deletion.value)
    }

    @Test
    fun oneDeletionAtATimeEvenWhenPagedMeanwhile() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        gate = CompletableDeferred()
        vm.open(photos, photos[0], viewport)
        advanceUntilIdle()
        vm.delete()
        vm.delete() // ignored while the first is on its way
        vm.next()
        gate!!.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(photos[0]), trashed)
        assertEquals(listOf(photos[1], photos[2]), vm.state.value!!.photos)
        assertEquals("the photo paged to stays on screen", photos[1], vm.state.value!!.photo)
    }

    @Test
    fun aDeletionThatEndsAfterTheViewerClosedChangesNothing() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        gate = CompletableDeferred()
        vm.open(photos, photos[0], viewport)
        advanceUntilIdle()
        vm.delete()
        vm.close()
        gate!!.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.state.value)
        assertNull(vm.deletion.value)
    }

    @Test
    fun withoutATrashNothingIsDeleted() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel(canDelete = false)
        vm.open(photos, photos[0], viewport)
        advanceUntilIdle()
        vm.delete()
        advanceUntilIdle()
        assertFalse(vm.canDelete)
        assertEquals(photos, vm.state.value!!.photos)
        assertNull(vm.deletion.value)
    }

    @Test
    fun undoAfterAnotherOrderPutsThePhotoInItsNewPlace() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        advanceUntilIdle()
        vm.delete()
        advanceUntilIdle()
        vm.reorder(PhotoOrder.NAME_REVERSED)
        vm.undo()
        advanceUntilIdle()
        assertEquals(photos.reversed(), vm.state.value!!.photos)
        assertEquals(photos[0], vm.state.value!!.photo)
    }
}
