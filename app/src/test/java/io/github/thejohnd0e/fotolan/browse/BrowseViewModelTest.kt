@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.browse

import io.github.thejohnd0e.fotolan.library.FileStamp
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.testing.FakePhotoLibrary
import io.github.thejohnd0e.fotolan.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BrowseViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val root = FolderRef.root(ShareId("s"))
    private val sub = root.child("Sub")

    private val library = FakePhotoLibrary()
    private var now = 1_000_000L
    private val listings = FolderListings(library) { now }

    private fun photos(vm: BrowseViewModel) = (vm.state.value as FolderState.Loaded).contents.photos.map { it.name }

    @Test
    fun loadsAndOrdersFolder() = runTest(main.dispatcher.scheduler) {
        library.contents[root] = FolderContents(listOf(root.child("b"), root.child("A")), listOf(root.photo("z.jpg"), root.photo("x.jpg")))
        val vm = BrowseViewModel(listings)

        vm.openFolder(root)
        assertEquals(FolderState.Loading(root), vm.state.value)
        advanceUntilIdle()

        val loaded = vm.state.value as FolderState.Loaded
        assertEquals(listOf("A", "b"), loaded.contents.folders.map { it.segments.last() })
        assertEquals(listOf("x.jpg", "z.jpg"), loaded.contents.photos.map { it.name })
    }

    @Test
    fun failureIsShownAndRetryReloads() = runTest(main.dispatcher.scheduler) {
        val vm = BrowseViewModel(listings)
        library.failures[root] = LibraryFailure.UNREACHABLE
        vm.openFolder(root)
        advanceUntilIdle()
        assertEquals(FolderState.Failed(root, LibraryFailure.UNREACHABLE), vm.state.value)

        library.failures.clear()
        vm.retry()
        advanceUntilIdle()
        assertEquals(FolderState.Loaded(root, FolderContents(emptyList(), emptyList())), vm.state.value)
        assertEquals(2, library.listed.size)
    }

    @Test
    fun staleListingIsIgnored() = runTest(main.dispatcher.scheduler) {
        val slow = CompletableDeferred<Unit>()
        library.gates[root] = slow
        library.contents[sub] = FolderContents(emptyList(), listOf(sub.photo("s.jpg")))
        val vm = BrowseViewModel(listings)

        vm.openFolder(root)
        advanceUntilIdle()
        vm.openFolder(sub)
        advanceUntilIdle()
        slow.complete(Unit)
        advanceUntilIdle()

        assertEquals(sub, (vm.state.value as FolderState.Loaded).folder)
    }

    @Test
    fun returningToALoadedFolderUsesTheCachedListing() = runTest(main.dispatcher.scheduler) {
        val vm = BrowseViewModel(listings)
        vm.openFolder(root)
        advanceUntilIdle()
        vm.openFolder(sub)
        advanceUntilIdle()
        vm.openFolder(root)

        assertEquals(FolderState.Loaded(root, FolderContents(emptyList(), emptyList())), vm.state.value)
        assertEquals(listOf(root, sub), library.listed)
    }

    @Test
    fun reopeningTheCurrentFolderDoesNotReload() = runTest(main.dispatcher.scheduler) {
        val vm = BrowseViewModel(listings)
        vm.openFolder(root)
        vm.openFolder(root)
        advanceUntilIdle()
        vm.openFolder(root)
        advanceUntilIdle()
        assertEquals(1, library.listed.size)
    }

    @Test
    fun aFolderKnownForAWhileOpensAtOnceAndIsThenUpdated() = runTest(main.dispatcher.scheduler) {
        library.add(root, photos = listOf("a.jpg"))
        listings.get(root) // for its cover
        now += 5 * 60_000
        library.add(root, photos = listOf("a.jpg", "b.jpg"))
        val vm = BrowseViewModel(listings)

        vm.openFolder(root)
        assertEquals("no loading screen", listOf("a.jpg"), photos(vm))
        advanceUntilIdle()
        assertEquals(listOf("a.jpg", "b.jpg"), photos(vm))

        // The server is gone now: the folder stays as it was known.
        now += 5 * 60_000
        library.failures[root] = LibraryFailure.UNREACHABLE
        vm.openFolder(root)
        advanceUntilIdle()
        assertEquals(listOf("a.jpg", "b.jpg"), photos(vm))
        assertEquals(3, library.listed.size)
    }

    @Test
    fun refreshingKeepsTheFolderOnScreenAndReportsFailures() = runTest(main.dispatcher.scheduler) {
        library.add(root, photos = listOf("a.jpg"))
        val vm = BrowseViewModel(listings)
        vm.openFolder(root)
        advanceUntilIdle()

        library.add(root, photos = listOf("b.jpg"))
        vm.refresh()
        assertTrue(vm.refreshing.value)
        assertEquals(listOf("a.jpg"), photos(vm))
        advanceUntilIdle()
        assertEquals(listOf("b.jpg"), photos(vm))
        assertFalse(vm.refreshing.value)
        assertEquals(1, vm.refreshes.value)

        library.failures[root] = LibraryFailure.MISSING
        vm.refresh()
        advanceUntilIdle()
        assertEquals(FolderState.Failed(root, LibraryFailure.MISSING), vm.state.value)
        assertFalse(vm.refreshing.value)

        // Leaving during a refresh ends it.
        library.failures.clear()
        library.gates[root] = CompletableDeferred()
        vm.refresh()
        advanceUntilIdle()
        vm.openFolder(sub)
        assertFalse(vm.refreshing.value)
        library.gates.getValue(root).complete(Unit)
        advanceUntilIdle()
        assertEquals(FolderState.Loaded(sub, FolderContents(emptyList(), emptyList())), vm.state.value)
    }

    @Test
    fun editedShareIsListedAgain() = runTest(main.dispatcher.scheduler) {
        library.add(root, photos = listOf("old.jpg"))
        val vm = BrowseViewModel(listings)
        vm.openFolder(root)
        advanceUntilIdle()
        vm.shareChanged(ShareId("another"))
        assertEquals(listOf("old.jpg"), photos(vm))

        library.add(root, photos = listOf("new.jpg"))
        listings.forget(root.shareId)
        vm.shareChanged(root.shareId)
        vm.openFolder(root)
        assertEquals(FolderState.Loading(root), vm.state.value)
        advanceUntilIdle()
        assertEquals(listOf("new.jpg"), photos(vm))
    }

    @Test
    fun focusIsRememberedPerFolder() {
        val vm = BrowseViewModel(listings)
        assertNull(vm.focusKey(root))
        vm.rememberFocus(root, "p:a.jpg")
        vm.rememberFocus(sub, "d:x")
        assertEquals("p:a.jpg", vm.focusKey(root))
        assertEquals("d:x", vm.focusKey(sub))
    }

    @Test
    fun newPhotosComeFirstAfterARefreshAndAnotherOrderAppliesAtOnce() = runTest(main.dispatcher.scheduler) {
        fun photo(name: String, created: Long) = root.photo(name, FileStamp(1, 0, created))
        library.contents[root] = FolderContents(emptyList(), listOf(photo("a.jpg", 1), photo("b.jpg", 2)))
        val order = MutableStateFlow(PhotoOrder.NEWEST)
        val vm = BrowseViewModel(listings, order)
        vm.openFolder(root)
        advanceUntilIdle()
        assertEquals(listOf("b.jpg", "a.jpg"), photos(vm))

        library.contents[root] = FolderContents(emptyList(), listOf(photo("0.jpg", 3), photo("a.jpg", 1), photo("b.jpg", 2)))
        vm.refresh()
        advanceUntilIdle()
        assertEquals(listOf("0.jpg", "b.jpg", "a.jpg"), photos(vm))

        order.value = PhotoOrder.NAME_REVERSED
        advanceUntilIdle()
        assertEquals(listOf("b.jpg", "a.jpg", "0.jpg"), photos(vm))
        assertEquals("no new listing", 2, library.listed.size)

        // A photo put back finds its place in this order.
        vm.edit(root) { it.copy(photos = it.photos + photo("aa.jpg", 0)) }
        assertEquals(listOf("b.jpg", "aa.jpg", "a.jpg", "0.jpg"), photos(vm))
    }
}
