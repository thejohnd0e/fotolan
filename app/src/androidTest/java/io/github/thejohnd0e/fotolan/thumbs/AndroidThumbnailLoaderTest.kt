package io.github.thejohnd0e.fotolan.thumbs

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.thejohnd0e.fotolan.library.FileStamp
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.viewer.PhotoDecodeException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class AndroidThumbnailLoaderTest {
    private val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "thumbs-test-${System.nanoTime()}")
    private val scratch = File(directory, "scratch")
    private val share = ShareId("s")
    private val photo = PhotoRef(FolderRef.root(share), "photo.jpg", FileStamp(1, 2))
    private val library = OnePhoto()

    /** A new one has nothing in memory, like the app after a restart. */
    private fun loader() = AndroidThumbnailLoader(library, ThumbnailStore(File(directory, "store")), scratch)

    @Before
    fun setUp() {
        directory.mkdirs()
    }

    @After
    fun tearDown() {
        assertTrue("downloads are deleted", scratch.listFiles().isNullOrEmpty())
        directory.deleteRecursively()
    }

    @Test
    fun aSmallCameraPreviewComesFirstAndThenTheRealThing() = runBlocking {
        library.bytes = cameraFile(halves(2000, 1500, Color.RED, Color.BLUE), halves(160, 120, Color.GREEN, Color.BLACK))
        val loader = loader()

        val (rough, final) = loader.load(photo).toList()

        assertEquals(Size(160, 120), Size(rough))
        assertColor(Color.GREEN, rough.getPixel(40, 60))
        assertEquals(Size(480, 360), Size(final))
        assertColor(Color.RED, final.getPixel(100, 180))
        assertColor(Color.BLUE, final.getPixel(380, 180))
        assertEquals(listOf("start 131072", "whole"), library.requests)
        assertNotNull("shown at once next time", loader.peek(photo))
    }

    @Test
    fun aGoodCameraPreviewSavesTheDownload() = runBlocking {
        library.bytes = cameraFile(halves(2000, 1500, Color.RED, Color.BLUE), halves(400, 300, Color.GREEN, Color.BLACK))

        val only = loader().load(photo).toList().single()

        assertEquals(Size(400, 300), Size(only))
        assertEquals(listOf("start 131072"), library.requests)
    }

    @Test
    fun barsAreCutOffAPreviewOfAnotherShape() = runBlocking {
        val preview = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        Canvas(preview).apply {
            drawColor(Color.BLACK)
            drawRect(0f, 15f, 160f, 105f, Paint().apply { color = Color.GREEN })
        }
        library.bytes = cameraFile(halves(1920, 1080, Color.RED, Color.BLUE), preview)

        val rough = loader().load(photo).toList().first()

        assertEquals(Size(160, 90), Size(rough))
        assertColor(Color.GREEN, rough.getPixel(80, 4))
    }

    @Test
    fun previewAndPhotoAreBothTurnedUpright() = runBlocking {
        library.bytes = cameraFile(
            halves(2000, 1500, Color.RED, Color.BLUE),
            halves(160, 120, Color.GREEN, Color.BLACK),
            ExifInterface.ORIENTATION_ROTATE_90,
        )
        val (rough, final) = loader().load(photo).toList()

        // After a clockwise turn the left half is on top.
        assertEquals(Size(120, 160), Size(rough))
        assertColor(Color.GREEN, rough.getPixel(60, 20))
        assertColor(Color.BLACK, rough.getPixel(60, 140))
        assertEquals(Size(360, 480), Size(final))
        assertColor(Color.RED, final.getPixel(180, 60))
        assertColor(Color.BLUE, final.getPixel(180, 420))
    }

    @Test
    fun aSmallFileIsReadOnce() = runBlocking {
        library.bytes = jpeg(halves(800, 600, Color.RED, Color.BLUE))
        assertTrue(library.bytes!!.size < 128 * 1024)

        val only = loader().load(photo).toList().single()

        assertEquals(Size(480, 360), Size(only))
        assertEquals(listOf("start 131072"), library.requests)
    }

    @Test
    fun aStoredThumbnailNeedsNoServer() = runBlocking {
        library.bytes = cameraFile(halves(2000, 1500, Color.RED, Color.BLUE), null)
        loader().load(photo).toList()
        library.bytes = null // switched off
        library.requests.clear()

        val restarted = loader()
        assertNull(restarted.peek(photo))
        val stored = restarted.load(photo).toList().single()
        assertEquals(Size(480, 360), Size(stored))
        assertColor(Color.RED, stored.getPixel(100, 180))
        assertEquals(emptyList<String>(), library.requests)

        // The file changed, or its server was removed: what is stored does not count any more.
        assertFailure<LibraryException> { loader().load(photo.copy(stamp = FileStamp(1, 3))).toList() }
        restarted.forget(share)
        assertNull(restarted.peek(photo))
        assertFailure<LibraryException> { restarted.load(photo).toList() }
    }

    @Test
    fun unreadableFilesFailAndAreNotStored() = runBlocking {
        library.bytes = "this is not an image".toByteArray()
        assertFailure<PhotoDecodeException> { loader().load(photo).toList() }

        library.bytes = ByteArray(300_000) // large, and no image either
        assertFailure<PhotoDecodeException> { loader().load(photo).toList() }

        library.bytes = null
        assertFailure<LibraryException> { loader().load(photo).toList() }

        library.bytes = jpeg(halves(80, 60, Color.RED, Color.BLUE))
        assertEquals("repaired", Size(80, 60), Size(loader().load(photo).toList().single()))
    }

    @Test
    fun aPreviewIsBetterThanNothing() = runBlocking {
        val whole = cameraFile(halves(2000, 1500, Color.RED, Color.BLUE), halves(160, 120, Color.GREEN, Color.BLACK))
        library.bytes = whole
        library.failWhole = true // the connection drops during the download

        val loader = loader()
        assertEquals(Size(160, 120), Size(loader.load(photo).toList().single()))
        assertNull("tried again next time", loader.peek(photo))
    }

    @Test
    fun aCellThatOnlyScrollsPastDoesNotBotherTheServer() = runBlocking {
        library.bytes = jpeg(halves(80, 60, Color.RED, Color.BLUE))
        val loader = loader()
        val passing = launch { loader.load(photo).toList() }
        delay(20)
        passing.cancel()
        passing.join()
        delay(200)
        assertEquals(emptyList<String>(), library.requests)
    }

    @Test
    fun theSamePhotoInTwoPlacesIsLoadedOnce() = runBlocking {
        library.bytes = cameraFile(halves(2000, 1500, Color.RED, Color.BLUE), null)
        val loader = loader()
        List(2) { async { loader.load(photo).toList() } }.awaitAll()
        assertEquals(listOf("start 131072", "whole"), library.requests)
    }

    private inline fun <reified T : Throwable> assertFailure(block: () -> Unit) {
        val failure = runCatching(block).exceptionOrNull()
        assertTrue("expected ${T::class.simpleName}, got $failure", failure is T)
    }

    private data class Size(val width: Int, val height: Int) {
        constructor(bitmap: Bitmap) : this(bitmap.width, bitmap.height)
    }

    private fun assertColor(expected: Int, actual: Int) {
        val close = abs(Color.red(expected) - Color.red(actual)) < 60 &&
            abs(Color.green(expected) - Color.green(actual)) < 60 &&
            abs(Color.blue(expected) - Color.blue(actual)) < 60
        assertTrue("expected #%06X, got #%06X".format(expected and 0xFFFFFF, actual and 0xFFFFFF), close)
    }

    private fun halves(width: Int, height: Int, left: Int, right: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            val canvas = Canvas(this)
            canvas.drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = left })
            canvas.drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = right })
        }

    private fun jpeg(bitmap: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()

    /** A file as a camera writes it: EXIF with the orientation and a [preview] in front, and longer than its beginning. */
    private fun cameraFile(photo: Bitmap, preview: Bitmap?, orientation: Int = ExifInterface.ORIENTATION_NORMAL): ByteArray {
        val small = preview?.let(::jpeg) ?: ByteArray(0)
        val second = if (preview == null) 0 else 8 + 2 + 12 + 4 // where the directory of the preview starts
        val tiff = ByteBuffer.allocate(8 + (2 + 12 + 4) + (2 + 3 * 12 + 4) + small.size).order(ByteOrder.LITTLE_ENDIAN)
        fun entry(tag: Int, type: Int, value: Int) = tiff.putShort(tag.toShort()).putShort(type.toShort()).putInt(1).putInt(value)
        tiff.put('I'.code.toByte()).put('I'.code.toByte()).putShort(42).putInt(8)
        tiff.putShort(1)
        entry(0x0112, 3, orientation)
        tiff.putInt(second)
        if (preview != null) {
            tiff.putShort(3)
            entry(0x0103, 3, 6) // JPEG
            entry(0x0201, 4, tiff.capacity() - small.size)
            entry(0x0202, 4, small.size)
            tiff.putInt(0).put(small)
        }
        val exif = "Exif".toByteArray() + ByteArray(2) + tiff.array()
        val length = exif.size + 2
        assertTrue("fits a segment", length < 65_536)
        val head = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte())
        return head + exif + jpeg(photo).drop(2) + ByteArray(200_000)
    }

    private class OnePhoto : PhotoLibrary {
        /** Null: the server does not answer. */
        @Volatile var bytes: ByteArray? = null
        @Volatile var failWhole = false
        val requests = CopyOnWriteArrayList<String>()

        private fun answer() = bytes ?: throw LibraryException(LibraryFailure.UNREACHABLE)

        override suspend fun list(folder: FolderRef): FolderContents = error("not used")

        override suspend fun readStart(photo: PhotoRef, maxBytes: Int): ByteArray {
            requests += "start $maxBytes"
            return answer().let { it.copyOf(minOf(it.size, maxBytes)) }
        }

        override suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long) {
            requests += "whole"
            destination.write(answer(), 0, 1000)
            if (failWhole) throw LibraryException(LibraryFailure.UNREACHABLE)
            destination.write(answer(), 1000, answer().size - 1000)
        }
    }
}
