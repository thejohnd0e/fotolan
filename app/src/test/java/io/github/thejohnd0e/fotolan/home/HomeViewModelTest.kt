@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.home

import io.github.thejohnd0e.fotolan.browse.FolderListings
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ShareProfile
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

class HomeViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val nas = ShareProfile(ShareId("nas"), "192.168.1.10", "photos", null, null)
    private val laptop = ShareProfile(ShareId("laptop"), "192.168.1.24", "pictures", "anna", null)
    private val nasRoot = FolderRef.root(nas.id)
    private val laptopRoot = FolderRef.root(laptop.id)
    private val shares = MutableStateFlow(listOf(nas, laptop))
    private val library = FakePhotoLibrary()
    private var now = 1_000_000L
    private val listings = FolderListings(library) { now }

    private fun HomeViewModel.state(profile: ShareProfile) = servers.value!!.first { it.profile == profile }.state
    private fun loaded(folder: FolderRef) = ServerState.Loaded(library.contents.getValue(folder))

    @Test
    fun everyServerLoadsOnItsOwn() = runTest(main.dispatcher.scheduler) {
        val slow = CompletableDeferred<Unit>()
        library.gates[laptopRoot] = slow
        library.failures[laptopRoot] = LibraryFailure.UNREACHABLE
        library.add(nasRoot, folders = listOf("Дача"))
        val vm = HomeViewModel(shares, listings)
        assertNull("not read yet", vm.servers.value)
        advanceUntilIdle()

        assertEquals(listOf(nas, laptop), vm.servers.value!!.map { it.profile })
        assertEquals(loaded(nasRoot), vm.state(nas))
        assertEquals("does not hold up the other one", ServerState.Loading, vm.state(laptop))

        slow.complete(Unit)
        advanceUntilIdle()
        assertEquals(ServerState.Failed(LibraryFailure.UNREACHABLE), vm.state(laptop))

        library.failures.clear()
        library.add(laptopRoot, photos = listOf("a.jpg"))
        val again = CompletableDeferred<Unit>()
        library.gates[laptopRoot] = again
        vm.load(laptop.id)
        advanceUntilIdle()
        assertEquals(ServerState.Loading, vm.state(laptop))
        again.complete(Unit)
        advanceUntilIdle()
        assertEquals(loaded(laptopRoot), vm.state(laptop))
    }

    @Test
    fun serversComeAndGoWithTheSavedOnes() = runTest(main.dispatcher.scheduler) {
        shares.value = listOf(nas)
        val vm = HomeViewModel(shares, listings)
        advanceUntilIdle()
        assertEquals(listOf(nasRoot), library.listed)

        shares.value = listOf(nas, laptop)
        advanceUntilIdle()
        assertEquals("only the new one is listed", listOf(nasRoot, laptopRoot), library.listed)

        shares.value = listOf(laptop)
        advanceUntilIdle()
        assertEquals(listOf(laptop), vm.servers.value!!.map { it.profile })
        assertEquals(2, library.listed.size)
    }

    @Test
    fun comingBackPicksUpChangesQuietly() = runTest(main.dispatcher.scheduler) {
        library.add(nasRoot, folders = listOf("A"))
        library.failures[laptopRoot] = LibraryFailure.UNREACHABLE
        val vm = HomeViewModel(shares, listings)
        advanceUntilIdle()

        // Soon after: only the server that did not answer is asked again.
        library.listed.clear()
        val answer = CompletableDeferred<Unit>()
        library.gates[laptopRoot] = answer
        vm.shown()
        advanceUntilIdle()
        assertEquals("nothing disappears meanwhile", ServerState.Failed(LibraryFailure.UNREACHABLE), vm.state(laptop))
        vm.shown() // already being asked
        answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(laptopRoot), library.listed)
        assertEquals(1, vm.refreshes.value)

        // Later: everything is asked.
        now += 5 * 60_000
        library.add(nasRoot, folders = listOf("A", "B"))
        library.failures.clear()
        vm.shown()
        assertEquals(1, (vm.state(nas) as ServerState.Loaded).contents.folders.size)
        advanceUntilIdle()
        assertEquals(loaded(nasRoot), vm.state(nas))
        assertTrue(vm.state(laptop) is ServerState.Loaded)
        assertEquals(2, vm.refreshes.value)

        // Nothing is old enough: nothing happens.
        library.listed.clear()
        vm.shown()
        advanceUntilIdle()
        assertEquals(emptyList<FolderRef>(), library.listed)
        assertEquals(2, vm.refreshes.value)
    }

    @Test
    fun aMomentWithoutNetworkDoesNotClearTheScreen() = runTest(main.dispatcher.scheduler) {
        library.add(nasRoot, folders = listOf("A"))
        val vm = HomeViewModel(shares, listings)
        advanceUntilIdle()

        now += 5 * 60_000
        library.failures[nasRoot] = LibraryFailure.UNREACHABLE
        vm.shown()
        advanceUntilIdle()
        assertEquals(loaded(nasRoot), vm.state(nas))
    }

    @Test
    fun refreshingAsksForEverythingAndTellsTheTruth() = runTest(main.dispatcher.scheduler) {
        val sub = nasRoot.child("A")
        library.add(nasRoot, folders = listOf("A"))
        val vm = HomeViewModel(shares, listings)
        advanceUntilIdle()
        listings.get(sub) // known from its cover

        library.failures[nasRoot] = LibraryFailure.UNREACHABLE
        library.listed.clear()
        val answer = CompletableDeferred<Unit>()
        library.gates[nasRoot] = answer
        vm.refresh()
        vm.refresh() // impatient
        advanceUntilIdle()
        assertTrue(vm.refreshing.value)
        assertTrue("stays on screen meanwhile", vm.state(nas) is ServerState.Loaded)
        answer.complete(Unit)
        advanceUntilIdle()

        assertFalse(vm.refreshing.value)
        assertEquals(1, vm.refreshes.value)
        assertEquals(setOf(nasRoot, laptopRoot), library.listed.toSet())
        assertEquals(2, library.listed.size)
        assertEquals(ServerState.Failed(LibraryFailure.UNREACHABLE), vm.state(nas))
        assertNull("covers are looked up again", listings.cached(sub))
    }

    @Test
    fun theShelfShowsTheShareItselfOnlyForItsOwnPhotos() {
        val folders = List(3) { nasRoot.child("f$it") }
        assertEquals(HomeShelf(null, folders, 0), homeShelf(nasRoot, FolderContents(folders, emptyList())))
        assertEquals(HomeShelf(nasRoot, folders, 0), homeShelf(nasRoot, FolderContents(folders, listOf(nasRoot.photo("a.jpg")))))
    }

    @Test
    fun aLongShelfIsCut() {
        val folders = List(40) { nasRoot.child("f$it") }
        assertEquals(HomeShelf(null, folders.take(12), 40), homeShelf(nasRoot, FolderContents(folders, emptyList())))
        assertEquals("one more folder takes the place of the card", 13, homeShelf(nasRoot, FolderContents(folders.take(13), emptyList())).folders.size)
    }
}
