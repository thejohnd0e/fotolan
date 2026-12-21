package io.github.thejohnd0e.fotolan.viewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class AndroidPhotoLoaderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val photo = PhotoRef(FolderRef.root(ShareId("s")), "photo.jpg")
    private lateinit var scratch: File

    @Before
    fun setUp() {
        scratch = File(context.cacheDir, "loader-test-${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        scratch.deleteRecursively()
    }

    private fun loader(library: PhotoLibrary) = AndroidPhotoLoader(library, scratch)

    @Test
    fun largeImageDecodesWithSamplingAndOrientation() = runBlocking {
        // 4000x2000: left half red, right half blue, tagged "rotate 90° clockwise".
        val jpeg = jpegWithOrientation(4000, 2000, ExifInterface.ORIENTATION_ROTATE_90)
        val library = BytesLibrary(jpeg)

        val bitmap = loader(library).load(photo, 1000, 1000)

        assertEquals(500, bitmap.width)
        assertEquals(1000, bitmap.height)
        // After a clockwise turn the left (red) half is on top and the right (blue) half at the bottom.
        assertColor(Color.RED, bitmap.getPixel(250, 100))
        assertColor(Color.BLUE, bitmap.getPixel(250, 900))
        assertEquals(AndroidPhotoLoader.MAX_PHOTO_BYTES, library.requestedMaxBytes)
        assertScratchEmpty()
    }

    @Test
    fun outputIsCappedAt4096Pixels() = runBlocking {
        val bitmap = loader(BytesLibrary(jpegWithOrientation(4500, 1000, ExifInterface.ORIENTATION_NORMAL)))
            .load(photo, 10_000, 10_000)
        assertEquals(4096, bitmap.width)
        assertTrue(abs(bitmap.height - 910) <= 1)
    }

    @Test
    fun pngAndWebpDecode() = runBlocking {
        for (format in listOf(Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.WEBP)) {
            val bytes = ByteArrayOutputStream().also { twoColor(64, 32).compress(format, 90, it) }.toByteArray()
            val bitmap = loader(BytesLibrary(bytes)).load(photo, 1000, 1000)
            assertEquals(format.name, 64, bitmap.width)
            assertEquals(format.name, 32, bitmap.height)
        }
    }

    @Test
    fun corruptImageFailsAndDeletesTemp() = runBlocking {
        try {
            loader(BytesLibrary("this is not an image".toByteArray())).load(photo, 100, 100)
            fail("expected PhotoDecodeException")
        } catch (_: PhotoDecodeException) {
        }
        assertScratchEmpty()
    }

    @Test
    fun transportFailureKeepsItsTypeAndDeletesTemp() = runBlocking {
        val failure = LibraryException(LibraryFailure.UNREACHABLE)
        try {
            loader(FailingLibrary(failure)).load(photo, 100, 100)
            fail("expected LibraryException")
        } catch (e: LibraryException) {
            assertSame(failure, e)
        }
        assertScratchEmpty()
    }

    @Test
    fun cancellationClosesReadAndDeletesTemp() = runBlocking {
        val library = HangingLibrary()
        var thrown: Throwable? = null
        val job = launch(Dispatchers.Default) {
            try {
                loader(library).load(photo, 100, 100)
            } catch (e: Throwable) {
                thrown = e
                throw e
            }
        }
        library.started.await()
        assertTrue("scratch file exists while reading", scratch.listFiles()!!.isNotEmpty())

        job.cancel()
        job.join()

        assertTrue("got $thrown", thrown is CancellationException)
        assertTrue("remote read was cancelled", library.cancelled)
        assertScratchEmpty()
    }

    private fun assertScratchEmpty() {
        assertEquals(emptyList<String>(), scratch.listFiles()!!.map { it.name })
    }

    private fun assertColor(expected: Int, actual: Int) {
        val close = abs(Color.red(expected) - Color.red(actual)) < 60 &&
            abs(Color.green(expected) - Color.green(actual)) < 60 &&
            abs(Color.blue(expected) - Color.blue(actual)) < 60
        assertTrue("expected #%06X, got #%06X".format(expected and 0xFFFFFF, actual and 0xFFFFFF), close)
    }

    private fun twoColor(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            val canvas = Canvas(this)
            canvas.drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = Color.RED })
            canvas.drawRect(width / 2f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = Color.BLUE })
        }

    private fun jpegWithOrientation(width: Int, height: Int, orientation: Int): ByteArray {
        val file = File(scratch.parentFile, "fixture-${System.nanoTime()}.jpg")
        try {
            val bitmap = twoColor(width, height)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bitmap.recycle()
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
            return file.readBytes()
        } finally {
            file.delete()
        }
    }

    private abstract class FakeLibrary : PhotoLibrary {
        override suspend fun list(folder: FolderRef): FolderContents = error("not used")
        override suspend fun readStart(photo: PhotoRef, maxBytes: Int): ByteArray = error("not used")
    }

    private class BytesLibrary(private val bytes: ByteArray) : FakeLibrary() {
        var requestedMaxBytes = -1L
        override suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long) {
            requestedMaxBytes = maxBytes
            destination.write(bytes)
        }
    }

    private class FailingLibrary(private val failure: Exception) : FakeLibrary() {
        override suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long) {
            destination.write(ByteArray(10))
            throw failure
        }
    }

    private class HangingLibrary : FakeLibrary() {
        val started = CompletableDeferred<Unit>()
        @Volatile var cancelled = false
        override suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long) {
            destination.write(ByteArray(1000))
            destination.flush()
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled = true
            }
        }
    }
}
