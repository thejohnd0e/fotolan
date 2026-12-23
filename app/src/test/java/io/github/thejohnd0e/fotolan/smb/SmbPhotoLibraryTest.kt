package io.github.thejohnd0e.fotolan.smb

import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.transport.TransportException
import io.github.thejohnd0e.fotolan.library.FileStamp
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.CredentialsUnavailableException
import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class SmbPhotoLibraryTest {
    private val shareId = ShareId("share-1")
    private val root = FolderRef.root(shareId)
    private val userProfile = ShareProfile(shareId, "nas.local", "photos", "anna", null)
    private val fake = FakeSmbTransport()

    private fun TestScope.library(
        credentials: suspend (ShareId) -> ShareCredentials = { ShareCredentials(userProfile, "wrong".toCharArray()) },
    ) = SmbPhotoLibrary(credentials, fake, UnconfinedTestDispatcher(testScheduler))

    private suspend fun failureOf(block: suspend () -> Unit): LibraryFailure {
        try {
            block()
        } catch (e: LibraryException) {
            return e.failure
        }
        fail("expected LibraryException")
        error("unreachable")
    }

    @Test
    fun wrongPasswordDoesNotFallBackToGuest() = runTest {
        fake.connectFailure = SMBApiException(0xC000006DL, SMB2MessageCommandCode.SMB2_SESSION_SETUP, null)

        assertEquals(LibraryFailure.AUTH, failureOf { library().list(root) })
        assertEquals("exactly one attempt, no guest retry", 1, fake.attempts.size)
        assertEquals("anna", fake.attempts.single().profile.username)
        assertEquals("wrong", String(fake.attempts.single().password!!))
    }

    @Test
    fun unreadableSavedPasswordIsAuthAndNeverConnectsAsGuest() = runTest {
        val lib = library { throw CredentialsUnavailableException(it, "key gone") }

        assertEquals(LibraryFailure.AUTH, failureOf { lib.list(root) })
        assertTrue(fake.attempts.isEmpty())
    }

    @Test
    fun networkFailureIsNotAuthFailure() = runTest {
        val networkErrors = listOf(
            ConnectException("refused"),
            UnknownHostException("nas.local"),
            SocketTimeoutException("connect timed out"),
            TransportException(EOFException("closed")),
            SMBApiException(0xC00000C9L, SMB2MessageCommandCode.SMB2_READ, null), // NETWORK_NAME_DELETED
        )
        for (error in networkErrors) {
            fake.connectFailure = error
            assertEquals(error.toString(), LibraryFailure.UNREACHABLE, failureOf { library().list(root) })
        }
    }

    @Test
    fun serverStatusesMapToDistinctFailures() = runTest {
        val cases = mapOf(
            SMBApiException(0xC00000CCL, SMB2MessageCommandCode.SMB2_TREE_CONNECT, null) to LibraryFailure.MISSING,
            SMBApiException(0xC000003AL, SMB2MessageCommandCode.SMB2_CREATE, null) to LibraryFailure.MISSING,
            SMBApiException(0xC0000022L, SMB2MessageCommandCode.SMB2_CREATE, null) to LibraryFailure.DENIED,
            SMBApiException(0xC0000022L, SMB2MessageCommandCode.SMB2_SESSION_SETUP, null) to LibraryFailure.AUTH,
            SMBApiException(0xC0000234L, SMB2MessageCommandCode.SMB2_SESSION_SETUP, null) to LibraryFailure.AUTH,
            IllegalStateException("unexpected") to LibraryFailure.IO,
        )
        for ((error, expected) in cases) {
            fake.connectFailure = error
            assertEquals(error.toString(), expected, failureOf { library().list(root) })
        }
    }

    @Test
    fun unicodeSegmentsPreserveExactNames() = runTest {
        val nfd = "Cafe\u0301.jpg"
        val nfc = "Caf\u00e9.jpg"
        fake.directories[listOf("Фото 2024")] = listOf(
            RemoteEntry(".", isDirectory = true),
            RemoteEntry("..", isDirectory = true),
            RemoteEntry("Летом", isDirectory = true),
            RemoteEntry(nfd, isDirectory = false),
            RemoteEntry(nfc, isDirectory = false),
            RemoteEntry("A.jpg", isDirectory = false),
            RemoteEntry("a.JPG", isDirectory = false),
            RemoteEntry("scan.PNG", isDirectory = false),
            RemoteEntry("pic.webp", isDirectory = false),
            RemoteEntry("notes.txt", isDirectory = false),
            RemoteEntry("._A.jpg", isDirectory = false),
            RemoteEntry("Thumbs.jpg", isDirectory = false, hidden = true),
        )
        val folder = root.child("Фото 2024")

        val contents = library().list(folder)

        assertEquals(listOf(listOf("Фото 2024")), fake.listedPaths)
        assertEquals(listOf(folder.child("Летом")), contents.folders)
        assertEquals(
            listOf(nfd, nfc, "A.jpg", "a.JPG", "scan.PNG", "pic.webp"),
            contents.photos.map { it.name },
        )
        assertTrue(contents.photos.all { it.folder == folder })

        fake.files[listOf("Фото 2024", nfd)] = byteArrayOf(1, 2, 3)
        library().readTo(folder.photo(nfd), ByteArrayOutputStream(), 10)
        assertEquals(listOf("Фото 2024", nfd), fake.openedFiles.single().path)
    }

    @Test
    fun photosCarryTheirVersionWhenTheServerTellsIt() = runTest {
        fake.directories[emptyList()] = listOf(
            RemoteEntry("a.jpg", isDirectory = false, size = 123, modifiedMillis = 456, createdMillis = 789),
            RemoteEntry("b.jpg", isDirectory = false),
        )
        val photos = library().list(root).photos
        assertEquals(listOf(FileStamp(123, 456, 789), null), photos.map { it.stamp })
    }

    @Test
    fun readingTheStartTransfersOnlyTheStart() = runTest {
        val bytes = ByteArray(10_000) { (it % 251).toByte() }
        fake.files[listOf("a.jpg")] = bytes
        for (reportSize in listOf(true, false)) {
            fake.reportSize = reportSize
            assertArrayEquals("put together from several reads", bytes.copyOf(4_500), library().readStart(root.photo("a.jpg"), 4_500))
            assertEquals(4_500, fake.openedFiles.last().bytesRead)
            assertArrayEquals("a shorter file is read whole", bytes, library().readStart(root.photo("a.jpg"), 128 * 1024))
            assertTrue(fake.openedFiles.all { it.closed })
        }

        fake.files[listOf("empty.jpg")] = ByteArray(0)
        assertEquals(0, library().readStart(root.photo("empty.jpg"), 4_500).size)

        fake.readFailure = SocketException("Connection reset")
        assertEquals(LibraryFailure.UNREACHABLE, failureOf { library().readStart(root.photo("a.jpg"), 4_500) })
        assertTrue(fake.openedFiles.last().closed)
    }

    @Test
    fun rootCannotNavigateAboveShare() {
        assertEquals(null, root.parent())
        assertEquals(root, root.child("a").parent())
        for (bad in listOf("..", ".", "", "a/b", "a\\b", "a:stream", "nul\u0000")) {
            assertThrowsIae(bad) { FolderRef(shareId, listOf(bad)) }
            assertThrowsIae(bad) { root.child(bad) }
            assertThrowsIae(bad) { root.photo(bad) }
        }
    }

    private fun assertThrowsIae(label: String, block: () -> Unit) {
        try {
            block()
            fail("expected IllegalArgumentException for \"$label\"")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun boundedReadStopsAtLimitAndClosesRemoteHandle() = runTest {
        val path = listOf("big.jpg")
        fake.files[path] = ByteArray(100) { it.toByte() }
        val photo = root.photo("big.jpg")

        // Size unknown up front: the stream is cut off at the cap.
        fake.reportSize = false
        val partial = ByteArrayOutputStream()
        assertEquals(LibraryFailure.TOO_LARGE, failureOf { library().readTo(photo, partial, 10) })
        assertTrue("wrote ${partial.size()} bytes", partial.size() <= 10)
        assertTrue(fake.openedFiles.last().closed)

        // Size reported: nothing is copied at all.
        fake.reportSize = true
        val none = ByteArrayOutputStream()
        assertEquals(LibraryFailure.TOO_LARGE, failureOf { library().readTo(photo, none, 99) })
        assertEquals(0, none.size())
        assertTrue(fake.openedFiles.last().closed)

        // Exactly at the cap succeeds.
        val full = ByteArrayOutputStream()
        library().readTo(photo, full, 100)
        assertArrayEquals(fake.files[path], full.toByteArray())
        assertTrue(fake.openedFiles.last().closed)
    }

    @Test
    fun droppedConnectionDuringReadIsUnreachableAndClosesHandle() = runTest {
        fake.files[listOf("a.jpg")] = ByteArray(10)
        fake.readFailure = SocketException("Connection reset")

        assertEquals(
            LibraryFailure.UNREACHABLE,
            failureOf { library().readTo(root.photo("a.jpg"), ByteArrayOutputStream(), 100) },
        )
        assertTrue(fake.openedFiles.single().closed)
    }

    @Test
    fun cancellationPropagatesAndClosesHandle() = runTest {
        fake.files[listOf("a.jpg")] = ByteArray(1_000_000)
        val lib = library()
        var job: Job? = null
        var thrown: Throwable? = null
        fake.onRead = { job!!.cancel() }

        job = launch {
            try {
                lib.readTo(root.photo("a.jpg"), ByteArrayOutputStream(), 2_000_000)
            } catch (e: Throwable) {
                thrown = e
                throw e
            }
        }
        job.join()

        assertTrue("got $thrown", thrown is CancellationException)
        assertTrue(fake.openedFiles.single().closed)
    }

    @Test
    fun anEntryForAFolderInsideAShareStartsThereAndCannotLeaveIt() = runTest {
        val summer = userProfile.copy(folder = listOf("2024", "Лето"))
        fake.directories[listOf("2024", "Лето")] = listOf(RemoteEntry("beach.jpg", false), RemoteEntry("Day 1", true))
        fake.directories[listOf("2024", "Лето", "Day 1")] = emptyList()
        fake.files[listOf("2024", "Лето", "beach.jpg")] = byteArrayOf(1, 2, 3)
        val library = library { ShareCredentials(summer, "pw".toCharArray()) }

        val contents = library.list(root)
        assertEquals(listOf(root.child("Day 1")), contents.folders)
        assertEquals(listOf("beach.jpg"), contents.photos.map { it.name })
        library.list(root.child("Day 1"))
        val out = ByteArrayOutputStream()
        library.readTo(contents.photos.single(), out, 100)
        assertArrayEquals(byteArrayOf(1, 2, 3), out.toByteArray())
        assertEquals(listOf(listOf("2024", "Лето"), listOf("2024", "Лето", "Day 1")), fake.listedPaths)
        assertEquals("the share's root is out of reach: it is never listed", null, root.parent())
    }
}
