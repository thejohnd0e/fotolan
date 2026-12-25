package io.github.thejohnd0e.fotolan.settings

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameSettingsStoreTest {
    private val dataStore = InMemoryPreferencesDataStore()
    private val store = FrameSettingsStore(dataStore)
    private val one = FolderRef.root(ShareId("one"))
    private val two = FolderRef.root(ShareId("two"))

    @Test
    fun startupIsOffByDefault() = runTest {
        assertNull(store.startupFolder.first())
        assertEquals(emptyList<FolderRef>(), store.savedFolders.first())
    }

    @Test
    fun foldersAreShownUntilHidden() = runTest {
        assertEquals(true, store.showFolders.first())
        store.setShowFolders(false)
        assertEquals(false, FrameSettingsStore(dataStore).showFolders.first())
    }

    @Test
    fun autoRefreshIsKeptPerFolderAndForgottenWithItsShare() = runTest {
        val nested = one.child("Фото 2024").child("Лето")
        assertEquals(emptyMap<FolderRef, Int>(), store.autoRefresh.first())
        store.setAutoRefresh(nested, 30)
        store.setAutoRefresh(two, 60)
        store.setAutoRefresh(nested, 45)
        assertEquals(mapOf(nested to 45, two to 60), FrameSettingsStore(dataStore).autoRefresh.first())
        store.setAutoRefresh(two, null)
        assertEquals(mapOf(nested to 45), store.autoRefresh.first())
        store.setAutoRefresh(two, 10)
        store.forgetShare(one.shareId)
        assertEquals(mapOf(two to 10), store.autoRefresh.first())
    }

    @Test
    fun savedFoldersKeepExactSegments() = runTest {
        val nested = one.child("Фото 2024").child("Лето #1")
        store.setSaved(nested, true)
        store.setSaved(one, true)
        store.setSaved(two.child("b"), true)
        store.setSaved(nested, true)

        assertEquals(listOf(one, nested, two.child("b")), store.savedFolders.first())
        store.setSaved(one, false)
        assertEquals(listOf(nested, two.child("b")), store.savedFolders.first())
    }

    @Test
    fun startupFolderIsAlsoSaved() = runTest {
        store.setStartup(one.child("A"))
        assertEquals(one.child("A"), store.startupFolder.first())
        assertEquals(listOf(one.child("A")), store.savedFolders.first())
        store.setStartup(null)
        assertNull(store.startupFolder.first())
        assertEquals("turning startup off keeps the folder saved", listOf(one.child("A")), store.savedFolders.first())
    }

    @Test
    fun removingTheStartupFolderClearsStartupAtomically() = runTest {
        store.setStartup(one.child("A"))
        store.setSaved(one.child("A"), false)
        val prefs = dataStore.data.first()
        assertEquals(emptyList<FolderRef>(), store.savedFolders.first())
        assertNull(store.startupFolder.first())
        assertEquals("one edit, no leftovers", 0, prefs.asMap().values.count { it is String })
    }

    @Test
    fun forgettingAShareDropsItsFoldersAndStartup() = runTest {
        store.setSaved(two, true)
        store.setStartup(one.child("A"))
        store.setSaved(one, true)
        store.forgetShare(one.shareId)
        assertEquals(listOf(two), store.savedFolders.first())
        assertNull(store.startupFolder.first())
    }

    @Test
    fun slideshowDefaultsToShuffleAndFiveSecondsAndKeepsChanges() = runTest {
        assertEquals(SlideshowSettings(shuffle = true, seconds = 5), store.slideshow.first())
        store.setShuffle(false)
        store.setSlideSeconds(30)
        assertEquals(SlideshowSettings(shuffle = false, seconds = 30), FrameSettingsStore(dataStore).slideshow.first())
    }
}
