package io.github.thejohnd0e.fotolan.smb

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Properties

/**
 * Settings for checks against a real Samba server, which are skipped unless a local file exists
 * (`FOTOLAN_SMB_TEST` or `~/.fotolan/smb-test.properties`; never commit it) with keys
 * host, authShare, guestShare, username, password. Both shares must be read-only and hold photos.
 */
internal object LiveSmbSettings {
    private val settings: Properties? = run {
        val path = System.getenv("FOTOLAN_SMB_TEST") ?: File(System.getProperty("user.home"), ".fotolan/smb-test.properties").path
        File(path).takeIf { it.isFile }?.let { file -> Properties().apply { file.inputStream().use(::load) } }
    }

    operator fun get(key: String): String {
        assumeTrue("live SMB settings not present", settings != null)
        return settings!!.getProperty(key) ?: error("missing setting $key")
    }
}

/** Acceptance check against a real Samba server, see [LiveSmbSettings]. */
class LiveSmbTest {
    private val transport = SmbjTransport(connectTimeoutMs = 3_000, ioTimeoutSeconds = 15)

    private fun setting(key: String) = LiveSmbSettings[key]

    private fun library(profile: ShareProfile, password: String?) =
        SmbPhotoLibrary({ ShareCredentials(profile, password?.toCharArray()) }, transport)

    private fun authProfile(share: String = setting("authShare")) =
        ShareProfile(ShareId("live-auth"), setting("host"), share, setting("username"), null)

    private fun guestProfile(share: String = setting("guestShare")) =
        ShareProfile(ShareId("live-guest"), setting("host"), share, null, null)

    private fun failureOf(block: suspend () -> Unit): LibraryFailure = runBlocking {
        try {
            block()
        } catch (e: LibraryException) {
            return@runBlocking e.failure
        }
        fail("expected LibraryException")
        error("unreachable")
    }

    private fun listAndReadFirstPhoto(library: SmbPhotoLibrary, root: FolderRef) = runBlocking {
        val contents = library.list(root)
        assertTrue("expected photos in the test share", contents.photos.isNotEmpty())
        val out = ByteArrayOutputStream()
        library.readTo(contents.photos.first(), out, 64L * 1024 * 1024)
        val bytes = out.toByteArray()
        assertTrue("read ${bytes.size} bytes", bytes.size > 1024)
        println("listed ${contents.folders.size} folders / ${contents.photos.size} photos, read ${bytes.size} bytes")
        bytes
    }

    @Test
    fun authenticatedListsAndReadsOnePhoto() {
        val profile = authProfile()
        val bytes = listAndReadFirstPhoto(library(profile, setting("password")), FolderRef.root(profile.id))
        assertTrue("JPEG magic", bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte())
    }

    @Test
    fun guestListsAndReadsOnePhoto() {
        val profile = guestProfile()
        listAndReadFirstPhoto(library(profile, null), FolderRef.root(profile.id))
    }

    @Test
    fun wrongPasswordIsAuth() {
        val profile = authProfile()
        assertEquals(LibraryFailure.AUTH, failureOf { library(profile, "definitely-wrong").list(FolderRef.root(profile.id)) })
    }

    @Test
    fun guestOnAuthenticatedOnlyShareIsNotAllowed() {
        val profile = guestProfile(share = setting("authShare"))
        val failure = failureOf { library(profile, null).list(FolderRef.root(profile.id)) }
        assertTrue("got $failure", failure == LibraryFailure.DENIED || failure == LibraryFailure.AUTH)
    }

    @Test
    fun missingShareAndFolderAreMissing() {
        val profile = authProfile(share = "no-such-share-fotolan")
        assertEquals(LibraryFailure.MISSING, failureOf { library(profile, setting("password")).list(FolderRef.root(profile.id)) })
        val real = authProfile()
        assertEquals(
            LibraryFailure.MISSING,
            failureOf { library(real, setting("password")).list(FolderRef.root(real.id).child("no-such-folder")) },
        )
    }

    /** What a screen full of thumbnails asks for: many beginnings of files at once, and nothing more. */
    @Test
    fun manyThumbnailsAtOnce() {
        val profile = authProfile()
        val library = library(profile, setting("password"))
        runBlocking {
            val root = FolderRef.root(profile.id)
            val photos = library.list(root).photos.take(20)
            assertTrue("the server tells size and time", photos.isNotEmpty() && photos.all { it.stamp != null })
            assertTrue("and when a file appeared", photos.all { it.stamp!!.createdMillis != null })
            val slots = Semaphore(4)
            val starts = photos.map { photo -> async(Dispatchers.IO) { slots.withPermit { library.readStart(photo, 128 * 1024) } } }.awaitAll()
            photos.zip(starts).forEach { (photo, start) ->
                assertEquals(photo.name, minOf(photo.stamp!!.size, 128L * 1024).toInt(), start.size)
            }
            val whole = ByteArrayOutputStream()
            library.readTo(photos.first(), whole, 64L * 1024 * 1024)
            assertEquals(photos.first().stamp!!.size, whole.size().toLong())
            assertArrayEquals(whole.toByteArray().copyOf(starts.first().size), starts.first())
        }
    }

    /** Regression: when the connection dies during a call, the next call opens a new one. */
    @Test
    fun retryAfterTheConnectionDiedReconnects() {
        val profile = guestProfile()
        val sockets = java.util.concurrent.CopyOnWriteArrayList<java.net.Socket>()
        val transport = SmbjTransport(connectTimeoutMs = 3_000, ioTimeoutSeconds = 5, onSocket = { sockets += it })
        val credentials = ShareCredentials(profile, null)
        runCatching {
            transport.withShare(credentials) { share ->
                sockets.last().shutdownInput()
                share.list(emptyList())
            }
        }
        val entries = transport.withShare(credentials) { it.list(emptyList()) }
        assertTrue(entries.isNotEmpty())
        assertTrue("reconnected", sockets.size >= 2)
    }

    @Test
    fun offlineHostIsUnreachableWithinTimeout() {
        setting("host")
        val profile = ShareProfile(ShareId("offline"), "192.0.2.1", "photos", "anna", null) // TEST-NET-1
        val started = System.nanoTime()
        assertEquals(LibraryFailure.UNREACHABLE, failureOf { library(profile, "pw").list(FolderRef.root(profile.id)) })
        val seconds = (System.nanoTime() - started) / 1e9
        assertTrue("took $seconds s", seconds < 10)
    }
}
