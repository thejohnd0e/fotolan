@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.ui

import io.github.thejohnd0e.fotolan.browse.BrowseViewModel
import io.github.thejohnd0e.fotolan.browse.FolderEntry
import io.github.thejohnd0e.fotolan.browse.FolderListings
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.frame.FrameState
import io.github.thejohnd0e.fotolan.frame.FrameStop
import io.github.thejohnd0e.fotolan.frame.FrameViewModel
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.FrameSettingsStore
import io.github.thejohnd0e.fotolan.settings.InMemoryPreferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.random.Random
import io.github.thejohnd0e.fotolan.testing.MainDispatcherRule
import io.github.thejohnd0e.fotolan.viewer.PhotoPlayerViewModel
import io.github.thejohnd0e.fotolan.viewer.Viewport
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.OutputStream

class FotoLanNavigatorTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val share = ShareId("s")
    private val root = FolderRef.root(share)
    private val contents = FolderContents(listOf(root.child("Sub")), listOf("a.jpg", "b.jpg", "c.jpg").map(root::photo))
    private val listed = mutableListOf<FolderRef>()
    private val frameLoads = mutableListOf<PhotoRef>()
    private val library = object : PhotoLibrary {
        override suspend fun list(folder: FolderRef): FolderContents {
            listed += folder
            if (folder.segments.lastOrNull() == "gone") throw LibraryException(LibraryFailure.MISSING)
            return contents
        }
        override suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long) = error("unused")
        override suspend fun readStart(photo: PhotoRef, maxBytes: Int) = error("unused")
    }
    private val navigation = NavigationViewModel()
    private val browse = BrowseViewModel(FolderListings(library))
    private val viewer = PhotoPlayerViewModel<String>({ photo, _ -> photo.name })
    private val frame = FrameViewModel<String>(library, { photo, _ -> frameLoads += photo; photo.name }, Random(1))
    private val settings = FrameSettingsStore(InMemoryPreferencesDataStore())
    private val navigator = FotoLanNavigator(navigation, browse, viewer, frame)
    private val viewport = Viewport(100, 100)

    @Test
    fun backFromViewerFocusesTheLastViewedPhotoAndClosesTheViewer() = runTest(main.dispatcher.scheduler) {
        navigator.openFromHome(root, "d:s")
        navigator.open(root, FolderEntry.Photo(contents.photos[0]), contents, viewport)
        assertEquals(listOf(Screen.Home, Screen.Folder(root), Screen.Viewer(root)), navigation.stack.value)
        assertEquals("p:a.jpg", browse.focusKey(root))

        viewer.next()
        advanceUntilIdle()
        assertTrue(navigator.back())

        assertEquals(listOf(Screen.Home, Screen.Folder(root)), navigation.stack.value)
        assertEquals("p:b.jpg", browse.focusKey(root))
        assertNull(viewer.state.value)
    }

    @Test
    fun openingASubfolderRemembersItAsTheFocusOnReturn() {
        navigator.openFromHome(root, "d:s")
        navigator.open(root, FolderEntry.Folder(root.child("Sub")), contents, viewport)
        assertEquals(Screen.Folder(root.child("Sub")), navigation.stack.value.last())
        assertTrue(navigator.back())
        assertEquals(Screen.Folder(root), navigation.stack.value.last())
        assertEquals("d:Sub", browse.focusKey(root))
    }

    @Test
    fun backOnTheHomeScreenLeavesTheApp() {
        assertFalse(navigator.back())
        navigator.addShare()
        assertTrue("adding a server opens its steps", navigation.stack.value.last() is Screen.AddServer)
        assertTrue(navigator.back())
        navigator.editShare(share)
        assertEquals(Screen.EditShare(share), navigation.stack.value.last())
        assertEquals(HomeKeys.settings(share), navigation.homeFocusKey)
    }

    @Test
    fun theHomeScreenRemembersWhichCardWasOpened() {
        // The same folder can be opened from the favourites and from its server.
        navigator.openFromHome(root, HomeKeys.favorite(root))
        assertTrue(navigator.back())
        assertEquals(HomeKeys.favorite(root), navigation.homeFocusKey)
        navigator.openFromHome(root, HomeKeys.folder(root))
        assertTrue(navigator.back())
        assertEquals(HomeKeys.folder(root), navigation.homeFocusKey)
        assertFalse(HomeKeys.favorite(root) == HomeKeys.folder(root))
    }

    @Test
    fun backStopsPlaybackAndRestoresOrigin() = runTest(main.dispatcher.scheduler) {
        navigator.openFromHome(root, "d:s")
        navigator.startFrame(root, viewport, FrameOrigin.Folder(root, "a:frame"))
        assertEquals(Screen.Frame(root, startup = false), navigation.stack.value.last())
        advanceTimeBy(12_000)
        runCurrent()
        val loadsBefore = frameLoads.size
        assertTrue(loadsBefore >= 2)

        assertTrue(navigator.back())
        assertEquals(listOf(Screen.Home, Screen.Folder(root)), navigation.stack.value)
        assertEquals(FrameState.Idle, frame.state.value)
        assertEquals("a:frame", browse.focusKey(root))
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals("playback stopped", loadsBefore, frameLoads.size)

        // From a saved folder on the home screen, focus returns to that saved folder.
        assertTrue(navigator.back())
        navigator.startFrame(root, viewport, FrameOrigin.Home("f:s"))
        assertTrue(navigator.back())
        assertEquals(listOf(Screen.Home), navigation.stack.value)
        assertEquals("f:s", navigation.homeFocusKey)
    }

    @Test
    fun startupDefaultOffAndMissingFolderReturnsHome() = runTest(main.dispatcher.scheduler) {
        navigator.launchStartup(settings.startupFolder.first(), viewport)
        assertEquals("startup is off by default", listOf(Screen.Home), navigation.stack.value)
        assertEquals(FrameState.Idle, frame.state.value)

        // A fresh launch with a startup folder that no longer exists.
        val gone = root.child("gone")
        settings.setStartup(gone)
        val freshNavigation = NavigationViewModel()
        val fresh = FotoLanNavigator(freshNavigation, browse, viewer, frame)
        fresh.launchStartup(settings.startupFolder.first(), viewport)
        assertEquals(Screen.Frame(gone, startup = true), freshNavigation.stack.value.last())
        advanceUntilIdle()

        val stopped = frame.state.value as FrameState.Stopped
        fresh.frameStopped(stopped)
        assertEquals(listOf(Screen.Home), freshNavigation.stack.value)
        assertEquals(StartupNotice(gone, FrameStop.Library(LibraryFailure.MISSING)), freshNavigation.notice.value)
        assertEquals(FrameState.Idle, frame.state.value)

        // No retry loop: a second launch request in the same session is ignored.
        fresh.launchStartup(settings.startupFolder.first(), viewport)
        advanceTimeBy(60_000)
        advanceUntilIdle()
        assertEquals(listOf(Screen.Home), freshNavigation.stack.value)
        assertEquals(1, listed.count { it == gone })
    }

    @Test
    fun aStopDuringAManualSlideshowStaysOnTheFrame() = runTest(main.dispatcher.scheduler) {
        navigator.openFromHome(root, "d:s")
        navigator.startFrame(root.child("gone"), viewport, FrameOrigin.Folder(root, "a:frame"))
        advanceUntilIdle()
        navigator.frameStopped(frame.state.value as FrameState.Stopped)
        assertEquals("the user decides: retry or Back", Screen.Frame(root.child("gone"), false), navigation.stack.value.last())
        assertEquals(null, navigation.notice.value)
    }
}
