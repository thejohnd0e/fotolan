package io.github.thejohnd0e.fotolan.viewer

import android.content.Context
import android.graphics.Bitmap
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Downloads only the requested photo into app-private scratch space (at most [maxBytes]), decodes a
 * subsampled, EXIF-oriented bitmap that fits the viewport (at most [PhotoDecoder.MAX_EDGE] px per edge), and
 * deletes the scratch file on every outcome. Decodes are serialized so fast paging cannot pile up
 * bitmaps. Use one instance per process.
 */
class AndroidPhotoLoader(
    private val library: PhotoLibrary,
    private val scratchDir: File,
    private val maxBytes: Long = MAX_PHOTO_BYTES,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : PhotoLoader {
    private val decodeLock = Mutex()

    override suspend fun load(photo: PhotoRef, targetWidth: Int, targetHeight: Int): Bitmap {
        require(targetWidth > 0 && targetHeight > 0) { "Empty viewport" }
        val file = withContext(io) {
            scratchDir.mkdirs()
            File.createTempFile("photo-", ".tmp", scratchDir)
        }
        try {
            withContext(io) {
                file.outputStream().use { library.readTo(photo, it, maxBytes) }
            }
            val bitmap = decodeLock.withLock { withContext(io) { PhotoDecoder.fit(file, targetWidth, targetHeight) } }
            try {
                currentCoroutineContext().ensureActive()
            } catch (e: CancellationException) {
                bitmap.recycle() // the caller left during the decode: never hand out a late result
                throw e
            }
            return bitmap
        } finally {
            withContext(NonCancellable + io) { file.delete() }
        }
    }

    companion object {
        const val MAX_PHOTO_BYTES = 64L * 1024 * 1024

        /** The app's loader: scratch files live in `cacheDir/photo-scratch`, cleared of leftovers here. */
        fun create(context: Context, library: PhotoLibrary): AndroidPhotoLoader {
            val dir = File(context.applicationContext.cacheDir, "photo-scratch")
            dir.listFiles()?.forEach { it.delete() } // left behind only if the process died mid-load
            return AndroidPhotoLoader(library, dir)
        }
    }
}
