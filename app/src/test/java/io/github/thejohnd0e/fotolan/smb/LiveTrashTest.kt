package io.github.thejohnd0e.fotolan.smb

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.library.TrashReceipt
import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Deleting into the trash on the real server, see [LiveSmbSettings]. */
class LiveTrashTest {
    private val transport = SmbjTransport(connectTimeoutMs = 3_000, ioTimeoutSeconds = 15)

    private fun profile(share: String) =
        ShareProfile(ShareId("live-trash"), LiveSmbSettings["host"], share, LiveSmbSettings["username"], null)

    private fun library(profile: ShareProfile) =
        SmbPhotoLibrary({ ShareCredentials(profile, LiveSmbSettings["password"].toCharArray()) }, transport)

    /** The read-only test share refuses, and nothing on it changes: no trash folder, the photo stays. */
    @Test
    fun aReadOnlyShareRefusesAndKeepsThePhoto() = runBlocking {
        val profile = profile(LiveSmbSettings["authShare"])
        val library = library(profile)
        val root = FolderRef.root(profile.id)
        val before = library.list(root).photos
        try {
            library.trash(before.first(), withCompanions = true)
            fail("the test share is expected to be read-only")
        } catch (e: LibraryException) {
            assertEquals(LibraryFailure.DENIED, e.failure)
        }
        assertEquals(before, library.list(root).photos)
        assertTrue(library.list(profile.id).isEmpty())
        val trashFolder = transport.withShare(ShareCredentials(profile, LiveSmbSettings["password"].toCharArray())) {
            it.exists(listOf(SmbPhotoLibrary.TRASH))
        }
        assertFalse(trashFolder)
    }

    /**
     * A photo of the root of a writable share (setting `writableShare`, skipped without it) goes into
     * `.fotolan-trash` and comes back; it is put back even when a check fails.
     */
    @Test
    fun aPhotoGoesIntoTheTrashAndComesBack() = runBlocking {
        val share = runCatching { LiveSmbSettings["writableShare"] }.getOrNull()
        assumeTrue("no writable test share", share != null)
        val profile = profile(share!!)
        val library = library(profile)
        val root = FolderRef.root(profile.id)
        val before = library.list(root).photos
        val photo = before.first()
        val untouched = library.list(profile.id).map { it.batch }.toSet()
        var receipt: TrashReceipt? = null
        try {
            receipt = library.trash(photo, withCompanions = true)
            assertFalse(library.list(root).photos.any { it.name == photo.name })
            val item = library.list(profile.id).single { it.batch == receipt.batch }
            assertEquals(emptyList<String>(), item.place)
            assertTrue(photo.name in item.names)
            assertTrue(item.bytes > 0)

            library.restore(receipt)
            receipt = null
            assertEquals(before.map { it.name }.toSet(), library.list(root).photos.map { it.name }.toSet())
            assertEquals(untouched, library.list(profile.id).map { it.batch }.toSet())
        } finally {
            receipt?.let { library.restore(it) }
        }
    }
}
