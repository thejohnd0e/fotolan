@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.viewer

import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.library.FileStamp
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import io.github.thejohnd0e.fotolan.frame.FrameStop
import io.github.thejohnd0e.fotolan.settings.SlideshowSettings
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PhotoPlayerViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val folder = FolderRef.root(ShareId("s"))
    private val photos = listOf("a.jpg", "b.jpg", "c.jpg").map(folder::photo)
    private val viewport = Viewport(1080, 1920)
    private val loads = mutableListOf<PhotoRef>()
    private val gates = mutableMapOf<PhotoRef, CompletableDeferred<Unit>>()
    private val failures = mutableMapOf<PhotoRef, Exception>()

    private var slideshow = SlideshowSettings(shuffle = false, seconds = 5)

    private fun viewModel() = PhotoPlayerViewModel(
        { photo, _ ->
            loads += photo
            gates[photo]?.let { withContext(NonCancellable) { it.await() } } // late result despite cancellation
            failures[photo]?.let { throw it }
            "image:${photo.name}"
        },
        settings = { slideshow },
        random = Random(3),
    )

    @Test
    fun opensSelectedPhotoAndLoadsOnlyIt() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[1], viewport)
        assertEquals(ImageState.Loading, vm.state.value!!.image)
        advanceUntilIdle()

        assertEquals(ViewerState(photos, 1, ImageState.Ready("image:b.jpg")), vm.state.value)
        assertEquals(listOf(photos[1]), loads)
    }

    @Test
    fun openingAPhotoNeverAutoAdvances() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        advanceTimeBy(10 * 60 * 1000L)
        advanceUntilIdle()
        assertEquals(0, vm.state.value!!.index)
        assertEquals(1, loads.size)
    }

    @Test
    fun manualViewerStopsAtEnds() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        vm.previous()
        assertEquals(0, vm.state.value!!.index)

        vm.next(); vm.next(); vm.next(); vm.next()
        advanceUntilIdle()
        assertEquals(2, vm.state.value!!.index)
        assertEquals(ImageState.Ready("image:c.jpg"), vm.state.value!!.image)

        vm.select(7)
        vm.select(-1)
        assertEquals(2, vm.state.value!!.index)
    }

    @Test
    fun newPhotoDoesNotReceiveOldResult() = runTest(main.dispatcher.scheduler) {
        val slowA = CompletableDeferred<Unit>()
        val slowB = CompletableDeferred<Unit>()
        gates[photos[0]] = slowA
        gates[photos[1]] = slowB
        val vm = viewModel()

        vm.open(photos, photos[0], viewport)
        advanceUntilIdle()
        vm.next()
        advanceUntilIdle()
        slowA.complete(Unit)
        advanceUntilIdle()
        assertEquals(ViewerState(photos, 1, ImageState.Loading), vm.state.value)

        slowB.complete(Unit)
        advanceUntilIdle()
        assertEquals(ViewerState(photos, 1, ImageState.Ready("image:b.jpg")), vm.state.value)
    }

    @Test
    fun recentlyShownPhotosAreReusedWithoutReloading() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        advanceUntilIdle()
        vm.next()
        advanceUntilIdle()
        vm.previous()

        assertEquals(ImageState.Ready("image:a.jpg"), vm.state.value!!.image)
        assertEquals(listOf(photos[0], photos[1]), loads)
    }

    @Test
    fun failuresAreTypedAndRetryable() = runTest(main.dispatcher.scheduler) {
        failures[photos[0]] = PhotoDecodeException("bad")
        failures[photos[1]] = LibraryException(LibraryFailure.UNREACHABLE)
        val vm = viewModel()

        vm.open(photos, photos[0], viewport)
        advanceUntilIdle()
        assertEquals(ImageState.Failed(PhotoError.Undecodable), vm.state.value!!.image)

        vm.next()
        advanceUntilIdle()
        assertEquals(ImageState.Failed(PhotoError.Library(LibraryFailure.UNREACHABLE)), vm.state.value!!.image)

        failures.remove(photos[1])
        vm.retry()
        advanceUntilIdle()
        assertEquals(ImageState.Ready("image:b.jpg"), vm.state.value!!.image)
    }

    @Test
    fun closeCancelsAndClears() = runTest(main.dispatcher.scheduler) {
        val slow = CompletableDeferred<Unit>()
        gates[photos[0]] = slow
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        advanceUntilIdle()
        vm.close()
        slow.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.state.value)
    }

    @Test
    fun playGoesOnFromThePhotoOnScreenInOrderAndWrapsAround() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[1], viewport)
        runCurrent()
        vm.play()
        runCurrent()
        assertTrue(vm.state.value!!.playing)
        assertEquals("the next photo loads meanwhile", listOf(photos[1], photos[2]), loads)

        advanceTimeBy(4_999)
        runCurrent()
        assertEquals(1, vm.state.value!!.index)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(ViewerState(photos, 2, ImageState.Ready("image:c.jpg"), playing = true), vm.state.value)

        advanceTimeBy(5_000)
        runCurrent()
        assertEquals("after the last photo comes the first", 0, vm.state.value!!.index)
        vm.close()
    }

    @Test
    fun pauseHoldsThePhotoAndPlayGivesItItsFullTimeAgain() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        vm.play()
        advanceTimeBy(4_000)
        vm.toggle()
        assertFalse(vm.state.value!!.playing)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(0, vm.state.value!!.index)

        vm.toggle()
        advanceTimeBy(4_999)
        runCurrent()
        assertEquals(0, vm.state.value!!.index)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, vm.state.value!!.index)
        vm.close()
    }

    @Test
    fun pagingWhilePlayingGoesOnFromTheNewPhoto() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        vm.play()
        advanceTimeBy(2_000)
        vm.next()
        runCurrent()
        assertEquals(ViewerState(photos, 1, ImageState.Ready("image:b.jpg"), playing = true), vm.state.value)
        advanceTimeBy(4_999)
        runCurrent()
        assertEquals("the new photo gets its full time", 1, vm.state.value!!.index)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, vm.state.value!!.index)
        vm.close()
    }

    @Test
    fun unreadablePhotosAreSkippedWhilePlaying() = runTest(main.dispatcher.scheduler) {
        failures[photos[1]] = PhotoDecodeException("bad")
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        vm.play()
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(2, vm.state.value!!.index)
        assertTrue(vm.state.value!!.playing)
        vm.close()
    }

    @Test
    fun aConnectionFailureStopsPlayingOnThePhotoShownUntilRetry() = runTest(main.dispatcher.scheduler) {
        failures[photos[1]] = LibraryException(LibraryFailure.UNREACHABLE)
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        vm.play()
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(
            ViewerState(photos, 0, ImageState.Ready("image:a.jpg"), stop = FrameStop.Library(LibraryFailure.UNREACHABLE)),
            vm.state.value,
        )
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("nothing is retried by itself", 0, vm.state.value!!.index)

        failures.remove(photos[1])
        vm.retry()
        assertTrue(vm.state.value!!.playing)
        assertNull(vm.state.value!!.stop)
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(1, vm.state.value!!.index)
        vm.close()
    }

    @Test
    fun nothingShowableStopsPlaying() = runTest(main.dispatcher.scheduler) {
        photos.forEach { failures[it] = PhotoDecodeException("bad") }
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        vm.play()
        advanceUntilIdle()
        assertFalse(vm.state.value!!.playing)
        assertEquals(FrameStop.AllUnreadable, vm.state.value!!.stop)
    }

    @Test
    fun aNewTimeAppliesToThePhotoOnScreen() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        vm.play()
        advanceTimeBy(2_000)
        slideshow = slideshow.copy(seconds = 10)
        vm.settingsChanged()
        advanceTimeBy(9_999)
        runCurrent()
        assertEquals(0, vm.state.value!!.index)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, vm.state.value!!.index)
        vm.close()
    }

    @Test
    fun randomOrderShowsEveryOtherPhotoBeforeRepeating() = runTest(main.dispatcher.scheduler) {
        val many = (1..6).map { folder.photo("$it.jpg") }
        slideshow = slideshow.copy(shuffle = true)
        val vm = viewModel()
        vm.open(many, many[0], viewport)
        vm.play()
        runCurrent()
        val seen = (1..5).map {
            advanceTimeBy(5_000)
            runCurrent()
            vm.state.value!!.index
        }
        assertEquals(setOf(1, 2, 3, 4, 5), seen.toSet())
        vm.close()
    }

    @Test
    fun aSinglePhotoStaysWhilePlaying() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(photos.take(1), photos[0], viewport)
        vm.play()
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(0, vm.state.value!!.index)
        assertEquals(1, loads.size)
    }

    @Test
    fun anotherOrderKeepsThePhotoOnScreen() = runTest(main.dispatcher.scheduler) {
        val slow = CompletableDeferred<Unit>()
        gates[photos[0]] = slow
        val vm = viewModel()
        vm.open(photos, photos[0], viewport)
        runCurrent()

        vm.reorder(PhotoOrder.NAME_REVERSED) // while the photo still loads
        assertEquals(photos[0], vm.state.value!!.photo)
        assertEquals(2, vm.state.value!!.index)
        slow.complete(Unit)
        advanceUntilIdle()
        assertEquals(ViewerState(photos.reversed(), 2, ImageState.Ready("image:a.jpg")), vm.state.value)
        assertEquals("not loaded again", 1, loads.size)

        vm.previous()
        advanceUntilIdle()
        assertEquals(photos[1], vm.state.value!!.photo)

        // Playing goes on in the new order: after b comes c.
        vm.play()
        runCurrent()
        vm.reorder(PhotoOrder.NAME)
        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(photos[2], vm.state.value!!.photo)
        vm.pause()
    }

    private fun at(name: String, created: Long, size: Long = 1) = folder.photo(name, FileStamp(size, 0, created))
    private val old = listOf(at("b.jpg", 2), at("a.jpg", 1))

    private fun PhotoPlayerViewModel<String>.update(photos: List<PhotoRef>) = update(PhotoOrder.NEWEST.sort(photos), PhotoOrder.NEWEST)
    private val PhotoPlayerViewModel<String>.shown get() = state.value!!.let { "${it.photo.name} ${it.index + 1}/${it.photos.size}" }

    @Test
    fun aNewerPhotoReplacesTheNewestOnScreenOnceItIsLoaded() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(old, old[0], viewport)
        advanceUntilIdle()
        val new = at("c.jpg", 3)
        val slow = CompletableDeferred<Unit>()
        gates[new] = slow
        vm.update(old + new)
        advanceUntilIdle()
        assertEquals("no spinner instead of the photo", ImageState.Ready("image:b.jpg"), vm.state.value!!.image)
        assertEquals("b.jpg 1/2", vm.shown)

        slow.complete(Unit)
        advanceUntilIdle()
        assertEquals("c.jpg 1/3", vm.shown)
        assertEquals(ImageState.Ready("image:c.jpg"), vm.state.value!!.image)

        // Several at once: the newest of them. In any order of the folder.
        val more = old + new + at("d.jpg", 4) + at("e.jpg", 5)
        vm.update(PhotoOrder.OLDEST.sort(more), PhotoOrder.OLDEST)
        advanceUntilIdle()
        assertEquals("e.jpg 5/5", vm.shown)
    }

    @Test
    fun anOlderPhotoStaysOnScreenWhileTheListGrows() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(old, old[1], viewport)
        advanceUntilIdle()
        vm.update(old + at("c.jpg", 3))
        advanceUntilIdle()
        assertEquals("a.jpg 3/3", vm.shown)
        assertEquals("nothing else is loaded", listOf(old[1]), loads)

        // Gone from the folder: it stays until the user moves on.
        vm.update(listOf(old[0], at("c.jpg", 3)))
        advanceUntilIdle()
        assertEquals("a.jpg 3/3", vm.shown)

        // Back at the newest, it follows again.
        vm.select(0)
        vm.update(listOf(old[0], at("c.jpg", 3), at("d.jpg", 4)))
        advanceUntilIdle()
        assertEquals("d.jpg 1/3", vm.shown)
    }

    @Test
    fun pagingAwayWhileTheNewPhotoLoadsWins() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(old, old[0], viewport)
        advanceUntilIdle()
        val new = at("c.jpg", 3)
        val slow = CompletableDeferred<Unit>()
        gates[new] = slow
        vm.update(old + new)
        advanceUntilIdle()
        vm.next()
        slow.complete(Unit)
        advanceUntilIdle()
        assertEquals("a.jpg 3/3", vm.shown)
    }

    @Test
    fun photosThatArriveFasterThanTheyLoadAreStillShown() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(old, old[0], viewport)
        advanceUntilIdle()
        val new = (3L..5L).map { at("n$it.jpg", it) }
        new.forEach { gates[it] = CompletableDeferred() }
        new.indices.forEach { vm.update(old + new.take(it + 1)); runCurrent() }
        assertEquals("b.jpg 1/2", vm.shown)
        gates.getValue(new[0]).complete(Unit)
        runCurrent()
        assertEquals("n3.jpg 1/3", vm.shown)
        gates.getValue(new[2]).complete(Unit)
        advanceUntilIdle()
        assertEquals("the one between is passed by", "n5.jpg 1/5", vm.shown)
    }

    @Test
    fun aPhotoStillBeingCopiedIsShownWhenItIsWhole() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(old, old[0], viewport)
        advanceUntilIdle()
        val part = at("c.jpg", 3, size = 1)
        failures[part] = PhotoDecodeException("cut short")
        vm.update(old + part)
        advanceTimeBy(3_000)
        assertEquals("b.jpg 1/2", vm.shown)
        failures.clear()
        advanceUntilIdle()
        assertEquals("c.jpg 1/3", vm.shown)

        // One that never can be read does not end following; when the file changes it gets its chance.
        val broken = at("d.jpg", 4, size = 1)
        failures[broken] = PhotoDecodeException("bad")
        vm.update(old + part + broken)
        advanceUntilIdle()
        assertEquals("c.jpg 2/4", vm.shown)
        val whole = at("d.jpg", 4, size = 2)
        vm.update(old + part + whole)
        advanceUntilIdle()
        assertEquals("d.jpg 1/4", vm.shown)
        assertEquals(whole, vm.state.value!!.photo)
    }

    @Test
    fun aSlideshowAndAClosedViewerAreLeftAlone() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.open(old, old[0], viewport)
        runCurrent()
        vm.play()
        vm.update(old + at("c.jpg", 3))
        runCurrent()
        assertEquals("b.jpg 1/2", vm.shown)
        vm.pause()
        vm.update(old + at("c.jpg", 3))
        advanceUntilIdle()
        assertEquals("c.jpg 1/3", vm.shown)

        vm.close()
        vm.update(old + at("d.jpg", 4))
        advanceUntilIdle()
        assertNull(vm.state.value)
    }
}
