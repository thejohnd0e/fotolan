package io.github.thejohnd0e.fotolan.smb

import io.github.thejohnd0e.fotolan.library.LibraryFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Share lists from a real Samba server, see [LiveSmbSettings]. */
class LiveShareListTest {
    private val transport = SmbjTransport(connectTimeoutMs = 3_000, ioTimeoutSeconds = 15)

    @Test
    fun anAccountSeesItsSharesAndNoHiddenOnes() {
        val shares = transport.listShares(
            ServerLogin(LiveSmbSettings["host"], LiveSmbSettings["username"], LiveSmbSettings["password"].toCharArray()),
        )
        // The test shares themselves may be hidden from browsing (Samba "browseable = no").
        assertTrue("$shares", shares.any { it.visible && it.type == 0 })
        assertTrue("IPC$ is listed but not shown: $shares", shares.any { it.name == "IPC$" && !it.visible })
    }

    @Test
    fun aGuestSeesTheSharesToo() {
        val shares = transport.listShares(ServerLogin(LiveSmbSettings["host"], null, null))
        assertTrue("$shares", shares.any { it.visible })
    }

    @Test
    fun aWrongPasswordIsAnAuthFailure() {
        // Read outside the try: without the settings the test is skipped, and that must not be caught.
        val login = ServerLogin(LiveSmbSettings["host"], LiveSmbSettings["username"], "wrong-${System.nanoTime()}".toCharArray())
        try {
            transport.listShares(login)
            fail("signed in with a wrong password")
        } catch (e: Exception) {
            assertEquals(LibraryFailure.AUTH, SmbErrorMapper.map(e))
        }
    }

    @Test
    fun theFoldersInsideAShareAreListedWithoutDotsAndAMissingOneIsSaid() {
        val guest = ServerLogin(LiveSmbSettings["host"], null, null)
        val share = LiveSmbSettings["guestShare"]
        val folders = transport.listFolders(guest, share, emptyList())
        assertTrue("$folders", folders.none { it.startsWith(".") })
        assertEquals(folders.sortedWith(String.CASE_INSENSITIVE_ORDER), folders)
        folders.firstOrNull()?.let { transport.listFolders(guest, share, listOf(it)) }
        try {
            transport.listFolders(guest, share, listOf("no-such-folder-${System.nanoTime()}"))
            fail("listed a folder that is not there")
        } catch (e: Exception) {
            assertEquals(LibraryFailure.MISSING, SmbErrorMapper.map(e))
        }
    }
}
