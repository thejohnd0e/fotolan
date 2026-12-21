package io.github.thejohnd0e.fotolan.smb

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hierynomus.security.bc.BCSecurityProvider
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import android.graphics.Bitmap
import io.github.thejohnd0e.fotolan.frame.FrameState
import io.github.thejohnd0e.fotolan.frame.FrameViewModel
import io.github.thejohnd0e.fotolan.viewer.Viewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import io.github.thejohnd0e.fotolan.viewer.AndroidPhotoLoader
import java.io.ByteArrayOutputStream
import java.io.File

/** Evidence that SMBJ and its BouncyCastle crypto work on Android; no SMB server needed. */
@RunWith(AndroidJUnit4::class)
class SmbjOnAndroidTest {

    @Test
    fun ntlmAndSmb3CryptoPrimitivesWork() {
        val provider = BCSecurityProvider()
        val md4 = provider.getDigest("MD4").apply { update("abc".toByteArray()) }.digest()
        assertEquals("a448017aaf21d8525fc10ae87aa6729d", md4.toHex()) // RFC 1320 test vector
        for (mac in listOf("HMACMD5", "HMACSHA256", "AESCMAC")) {
            provider.getMac(mac).apply {
                init(ByteArray(16))
                update(byteArrayOf(1))
                assertTrue(mac, doFinal().isNotEmpty())
            }
        }
    }

    @Test
    fun closedPortIsUnreachableNotAuth() = runBlocking {
        val profile = ShareProfile(ShareId("t"), "127.0.0.1", "photos", "anna", null)
        val library = SmbPhotoLibrary(
            credentials = { ShareCredentials(profile, "pw".toCharArray()) },
            transport = SmbjTransport(connectTimeoutMs = 3_000, port = 1), // nothing listens on port 1
        )
        try {
            library.list(FolderRef.root(profile.id))
            fail("expected a failure")
        } catch (e: LibraryException) {
            assertEquals(LibraryFailure.UNREACHABLE, e.failure)
        }
    }

    /**
     * Real Samba guest share, read-only. Runs only when given instrumentation arguments
     * `fotolanSmbHost` and `fotolanSmbGuestShare` (no secrets involved).
     */
    @Test
    fun liveGuestShareListsAndReadsOnePhoto(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val host = args.getString("fotolanSmbHost")
        val share = args.getString("fotolanSmbGuestShare")
        assumeTrue("live SMB arguments not given", host != null && share != null)
        val profile = ShareProfile(ShareId("live-guest"), host!!, share!!, null, null)
        val library = SmbPhotoLibrary({ ShareCredentials(profile, null) }, SmbjTransport(connectTimeoutMs = 5_000))

        val contents = library.list(FolderRef.root(profile.id))
        assertTrue(contents.photos.isNotEmpty())
        val out = ByteArrayOutputStream()
        library.readTo(contents.photos.first(), out, 64L * 1024 * 1024)
        assertTrue(out.size() > 1024)
        Log.i("FotoLANLive", "listed ${contents.photos.size} photos, read ${out.size()} bytes")

        // End to end through the photo loader: download to scratch, decode for a phone viewport.
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scratch = File(context.cacheDir, "live-${System.nanoTime()}")
        try {
            val bitmap = AndroidPhotoLoader(library, scratch).load(contents.photos.first(), 1080, 2400)
            assertTrue(bitmap.width in 1..1080 && bitmap.height in 1..2400)
            assertTrue("scratch cleaned", scratch.listFiles().isNullOrEmpty())
            Log.i("FotoLANLive", "decoded ${bitmap.width}x${bitmap.height}")
        } finally {
            scratch.deleteRecursively()
        }
    }

    /** The TV frame over the real guest share: two different slides decode and show, then it stops. */
    @Test
    fun liveGuestShareFramePlaysSlides(): Unit = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val host = args.getString("fotolanSmbHost")
        val share = args.getString("fotolanSmbGuestShare")
        assumeTrue("live SMB arguments not given", host != null && share != null)
        val profile = ShareProfile(ShareId("live-frame"), host!!, share!!, null, null)
        val library = SmbPhotoLibrary({ ShareCredentials(profile, null) }, SmbjTransport(connectTimeoutMs = 5_000))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scratch = File(context.cacheDir, "live-frame-${System.nanoTime()}")
        val loader = AndroidPhotoLoader(library, scratch)
        val frame = FrameViewModel(library, { photo, viewport -> loader.load(photo, viewport.widthPx, viewport.heightPx) }, settings = { io.github.thejohnd0e.fotolan.settings.SlideshowSettings(seconds = 1) })
        val root = FolderRef.root(profile.id)
        try {
            frame.start(root, Viewport(1920, 1080))
            val shown = withTimeout(60_000) {
                frame.state.filterIsInstance<FrameState.Showing<Bitmap>>().map { it.photo }.distinctUntilChanged().take(2).toList()
            }
            assertEquals(2, shown.toSet().size)
            assertTrue(shown.all { it.folder == root })
            Log.i("FotoLANLive", "frame showed ${shown.map { it.name }}")
        } finally {
            withContext(Dispatchers.Main) { frame.stop() }
            scratch.deleteRecursively()
        }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
