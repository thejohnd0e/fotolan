@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.frame

import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.SlideshowSettings
import io.github.thejohnd0e.fotolan.testing.MainDispatcherRule
import io.github.thejohnd0e.fotolan.viewer.PhotoDecodeException
import io.github.thejohnd0e.fotolan.viewer.Viewport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.OutputStream
import kotlin.random.Random

class FrameViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val root = FolderRef.root(ShareId("s"))
    private val a = root.child("A")
    private val viewport = Viewport(1920, 1080)

    private val listed = mutableListOf<FolderRef>()
    private val folders = mutableMapOf<FolderRef, FolderContents>()
    private var listFailure: LibraryFailure? = null
    private val loads = mutableListOf<PhotoRef>()
    private val failures = mutableMapOf<PhotoRef, Exception>()
    private val gates = mutableMapOf<PhotoRef, CompletableDeferred<Unit>>()

    private val library = object : PhotoLibrary {
        override suspend fun list(folder: FolderRef): FolderContents {
            listed += folder
            listFailure?.let { throw LibraryException(it) }
            return folders[folder] ?: FolderContents(emptyList(), emptyList())
        }

        override suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long) = error("unused")
        override suspend fun readStart(photo: PhotoRef, maxBytes: Int) = error("unused")
    }

    private fun viewModel() = FrameViewModel(library, { photo, _ ->
        loads += photo
        gates[photo]?.await()
        failures[photo]?.let { throw it }
        photo.name
    }, Random(7))

    private fun photosIn(folder: FolderRef, vararg names: String) {
        folders[folder] = FolderContents(listOf(folder.child("child")), names.map(folder::photo))
    }

    @Test
    fun fiveSecondsStartsAfterDecode() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "1.jpg", "2.jpg", "3.jpg")
        val vm = viewModel()
        vm.start(a, viewport)
        runCurrent()
        assertTrue(vm.state.value is FrameState.Showing)
        assertEquals(1, loads.size)

        advanceTimeBy(4_999)
        runCurrent()
        assertEquals(1, loads.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, loads.size)
        vm.stop()
    }

    @Test
    fun slowDecodeDelaysTheTimer() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "1.jpg", "2.jpg")
        val vm = viewModel()
        // Both photos load slowly; the five seconds count from when each one is shown.
        val first = CompletableDeferred<Unit>()
        folders[a]!!.photos.forEach { gates[it] = first }
        vm.start(a, viewport)
        runCurrent()
        advanceTimeBy(20_000)
        runCurrent()
        assertTrue(vm.state.value is FrameState.Starting)
        first.complete(Unit)
        runCurrent()
        assertTrue(vm.state.value is FrameState.Showing)
        advanceTimeBy(4_999)
        runCurrent()
        assertEquals(1, loads.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, loads.size)
        vm.stop()
    }

    @Test
    fun onlySelectedFolderIsListed() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "a1.jpg", "a2.jpg", "a3.jpg")
        photosIn(a.child("child"), "nested.jpg")
        photosIn(root.child("B"), "sibling.jpg")
        val vm = viewModel()
        vm.start(a, viewport)
        repeat(12) { advanceTimeBy(5_000); runCurrent() }
        vm.stop()

        assertEquals(listOf(a), listed)
        assertTrue(loads.size >= 10)
        assertTrue(loads.all { it.folder == a })
        // Each cycle of three shows every photo once.
        loads.take(9).chunked(3).forEach { assertEquals(3, it.toSet().size) }
    }

    @Test
    fun corruptPhotosAreSkippedOncePerCycle() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "1.jpg", "2.jpg", "3.jpg", "bad.jpg")
        failures[a.photo("bad.jpg")] = PhotoDecodeException("corrupt")
        val vm = viewModel()
        vm.start(a, viewport)
        repeat(9) { advanceTimeBy(5_000); runCurrent() }
        vm.stop()
        // Two full cycles of four: bad.jpg tried once per cycle, never shown.
        val firstEight = loads.take(8)
        assertEquals(2, firstEight.count { it.name == "bad.jpg" })
    }

    @Test
    fun allUnreadableStops() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "1.jpg", "2.jpg", "3.jpg")
        folders[a]!!.photos.forEach { failures[it] = PhotoDecodeException("corrupt") }
        val vm = viewModel()
        vm.start(a, viewport)
        advanceUntilIdle()

        assertEquals(FrameState.Stopped<String>(a, FrameStop.AllUnreadable, null, beforeFirstPhoto = true), vm.state.value)
        assertEquals(3, loads.size)
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals("no retry loop", 3, loads.size)
    }

    @Test
    fun emptyFolderStops() = runTest(main.dispatcher.scheduler) {
        photosIn(a)
        val vm = viewModel()
        vm.start(a, viewport)
        advanceUntilIdle()
        assertEquals(FrameState.Stopped<String>(a, FrameStop.NoPhotos, null, beforeFirstPhoto = true), vm.state.value)
    }

    @Test
    fun transportFailurePausesUntilRetry() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "1.jpg", "2.jpg", "3.jpg")
        val vm = viewModel()
        vm.start(a, viewport)
        runCurrent()
        val shown = (vm.state.value as FrameState.Showing).photo
        folders[a]!!.photos.forEach { failures[it] = LibraryException(LibraryFailure.UNREACHABLE) }

        advanceTimeBy(5_000)
        runCurrent()
        val stopped = vm.state.value as FrameState.Stopped
        assertEquals(FrameStop.Library(LibraryFailure.UNREACHABLE), stopped.reason)
        assertEquals("the last photo stays on screen", shown.name, stopped.lastImage)
        assertTrue(!stopped.beforeFirstPhoto)
        val failedPhoto = loads.last()

        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals("paused: no automatic retry", 2, loads.size)

        failures.clear()
        vm.retry()
        runCurrent()
        assertEquals("retry resumes with the photo that failed", failedPhoto, loads.last())
        assertEquals(FrameState.Showing(a, failedPhoto, failedPhoto.name), vm.state.value)
        vm.stop()
    }

    @Test
    fun listingFailureStopsBeforeTheFirstPhoto() = runTest(main.dispatcher.scheduler) {
        listFailure = LibraryFailure.MISSING
        val vm = viewModel()
        vm.start(a, viewport)
        advanceUntilIdle()
        assertEquals(FrameState.Stopped<String>(a, FrameStop.Library(LibraryFailure.MISSING), null, true), vm.state.value)
        assertEquals(1, listed.size)
    }

    @Test
    fun onePhotoFolderStaysWithoutReloading() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "only.jpg")
        val vm = viewModel()
        vm.start(a, viewport)
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(1, loads.size)
        assertEquals(FrameState.Showing(a, a.photo("only.jpg"), "only.jpg"), vm.state.value)
    }

    @Test
    fun stopCancelsPlayback() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "1.jpg", "2.jpg")
        val vm = viewModel()
        vm.start(a, viewport)
        runCurrent()
        vm.stop()
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(FrameState.Idle, vm.state.value)
        assertEquals(1, loads.size)
    }

    @Test
    fun pauseHoldsThePhotoAndResumeGivesItItsFullTimeAgain() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "1.jpg", "2.jpg", "3.jpg")
        val vm = viewModel()
        vm.start(a, viewport)
        runCurrent()
        val shown = vm.state.value
        advanceTimeBy(4_000)

        vm.pause()
        assertTrue(vm.paused.value)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("held", shown, vm.state.value)
        assertEquals(1, loads.size)

        vm.resume()
        assertFalse(vm.paused.value)
        advanceTimeBy(4_999)
        runCurrent()
        assertEquals(1, loads.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, loads.size)
        vm.stop()
    }

    @Test
    fun aPhotoThatWasLoadingWhenPausedComesAfterResume() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "1.jpg", "2.jpg")
        val vm = viewModel()
        vm.start(a, viewport)
        runCurrent()
        val next = a.photo(if (loads.single().name == "1.jpg") "2.jpg" else "1.jpg")
        gates[next] = CompletableDeferred()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(next, loads.last()) // loading

        vm.pause()
        gates.getValue(next).complete(Unit)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("the first one stays", 2, loads.size)
        vm.resume()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(next, (vm.state.value as FrameState.Showing).photo)
        vm.stop()
    }

    @Test
    fun onlyAShownSlideshowPausesAndStopForgetsThePause() = runTest(main.dispatcher.scheduler) {
        photosIn(a)
        val vm = viewModel()
        vm.start(a, viewport)
        runCurrent()
        vm.pause()
        assertFalse("stopped: there is nothing to pause", vm.paused.value)

        photosIn(a, "1.jpg", "2.jpg")
        vm.start(a, viewport)
        runCurrent()
        vm.pause()
        vm.stop()
        assertFalse(vm.paused.value)
    }

    @Test
    fun onePhotoStaysAfterResume() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "only.jpg")
        val vm = viewModel()
        vm.start(a, viewport)
        runCurrent()
        vm.pause()
        vm.resume()
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(1, loads.size)
    }

    @Test
    fun inOrderPlaysByNameWithTheChosenTimeAndStartsOver() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "c.jpg", "a.jpg", "b.jpg")
        val vm = FrameViewModel(library, { photo, _ -> loads += photo; photo.name }, Random(7), { SlideshowSettings(shuffle = false, seconds = 10) })
        vm.start(a, viewport)
        runCurrent()
        advanceTimeBy(9_999)
        assertEquals(listOf("a.jpg"), loads.map { it.name })
        advanceTimeBy(30_002)
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg", "a.jpg", "b.jpg"), loads.map { it.name })
        vm.stop()
    }

    @Test
    fun timeAndOrderChangedDuringAPauseApplyAfterResume() = runTest(main.dispatcher.scheduler) {
        photosIn(a, "a.jpg", "b.jpg", "c.jpg", "d.jpg")
        var chosen = SlideshowSettings(shuffle = true, seconds = 5)
        val vm = FrameViewModel(library, { photo, _ -> loads += photo; photo.name }, Random(7), { chosen })
        vm.start(a, viewport)
        runCurrent()
        val first = loads.single()
        vm.pause()
        chosen = SlideshowSettings(shuffle = false, seconds = 20)
        vm.resume()
        advanceTimeBy(19_999)
        runCurrent()
        assertEquals("the new time", 1, loads.size)
        advanceTimeBy(1)
        runCurrent()
        val names = listOf("a.jpg", "b.jpg", "c.jpg", "d.jpg")
        assertEquals("in order after the photo on screen", names[(names.indexOf(first.name) + 1) % 4], loads.last().name)
        vm.stop()
    }
}
