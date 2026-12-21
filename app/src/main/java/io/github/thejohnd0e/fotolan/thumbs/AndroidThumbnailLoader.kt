package io.github.thejohnd0e.fotolan.thumbs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.viewer.AndroidPhotoLoader
import io.github.thejohnd0e.fotolan.viewer.PhotoDecodeException
import io.github.thejohnd0e.fotolan.viewer.PhotoDecoder
import io.github.thejohnd0e.fotolan.viewer.shortEdge
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Looks in memory, then on the device, then on the server. There it first reads only the beginning of the
 * file: cameras store a small preview in it, which is shown right away and, when it is good enough, saves
 * downloading the photo. Otherwise the photo is downloaded to private scratch space, reduced and deleted.
 * A few files are handled at a time, previews ahead of downloads. Use one instance per process.
 */
class AndroidThumbnailLoader(
    private val library: PhotoLibrary,
    private val store: ThumbnailStore,
    private val scratchDir: File,
    memoryBytes: Int = defaultMemoryBytes(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ThumbnailLoader {
    private val memory = object : LruCache<PhotoRef, Bitmap>(memoryBytes) {
        override fun sizeOf(key: PhotoRef, value: Bitmap) = value.allocationByteCount
    }
    private val loading = ConcurrentHashMap<PhotoRef, Mutex>()
    private val starts = Semaphore(PARALLEL_STARTS)
    private val downloads = Semaphore(PARALLEL_DOWNLOADS)

    override fun peek(photo: PhotoRef): Bitmap? = memory.get(photo)

    override fun load(photo: PhotoRef): Flow<Bitmap> = flow {
        // The same photo can be wanted twice at once, e.g. as the cover of a folder shown in two rows.
        val mutex = loading.computeIfAbsent(photo) { Mutex() }
        try {
            mutex.withLock { find(photo) }
        } finally {
            loading.remove(photo, mutex)
        }
    }.flowOn(io)

    override suspend fun forget(share: ShareId) {
        memory.snapshot().keys.filter { it.folder.shareId == share }.forEach(memory::remove)
        withContext(io) { store.forget(share) }
    }

    private suspend fun FlowCollector<Bitmap>.find(photo: PhotoRef) {
        val known = peek(photo) ?: store.read(photo)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        if (known != null) {
            memory.put(photo, known)
            emit(known)
            return
        }
        delay(SETTLE_MILLIS) // a cell that only scrolls past is gone by now and never bothers the server

        val start = starts.withPermit { library.readStart(photo, START_BYTES) }
        if (start.size < START_BYTES) { // that was the whole file
            emit(keep(photo, PhotoDecoder.small(start, SHORT_EDGE)))
            return
        }
        val preview = PhotoDecoder.embedded(start)
        if (preview != null) {
            if (preview.sameShape && preview.bitmap.shortEdge >= GOOD_EDGE) {
                emit(keep(photo, preview.bitmap))
                return
            }
            emit(preview.bitmap)
        }
        val reduced = try {
            downloads.withPermit { download(photo) }
        } catch (e: LibraryException) {
            if (preview == null) throw e else return // the rough one stays
        } catch (e: PhotoDecodeException) {
            if (preview == null) throw e else return
        }
        emit(keep(photo, reduced))
    }

    private suspend fun download(photo: PhotoRef): Bitmap {
        scratchDir.mkdirs()
        val file = File.createTempFile("thumb-", ".tmp", scratchDir)
        try {
            file.outputStream().use { library.readTo(photo, it, AndroidPhotoLoader.MAX_PHOTO_BYTES) }
            currentCoroutineContext().ensureActive()
            return PhotoDecoder.small(file, SHORT_EDGE)
        } finally {
            file.delete()
        }
    }

    private fun keep(photo: PhotoRef, thumbnail: Bitmap): Bitmap {
        memory.put(photo, thumbnail)
        val bytes = ByteArrayOutputStream().also { thumbnail.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        store.write(photo, bytes.toByteArray())
        return thumbnail
    }

    companion object {
        /** Enough for a cell a third of a phone or a fifth of a TV wide. */
        const val SHORT_EDGE = 360

        /** A camera preview at least this large replaces the download. */
        const val GOOD_EDGE = 270

        /** EXIF, and the preview in it, is at most 64 KB and comes first; the rest allows for other headers. */
        const val START_BYTES = 128 * 1024
        private const val SETTLE_MILLIS = 80L
        private const val PARALLEL_STARTS = 4
        private const val PARALLEL_DOWNLOADS = 2
        private const val JPEG_QUALITY = 85

        private fun defaultMemoryBytes(): Int =
            (Runtime.getRuntime().maxMemory() / 8).coerceIn(8L * 1024 * 1024, 64L * 1024 * 1024).toInt()

        fun create(context: Context, library: PhotoLibrary): AndroidThumbnailLoader {
            val cache = context.applicationContext.cacheDir
            val scratch = File(cache, "thumbnail-scratch")
            scratch.listFiles()?.forEach { it.delete() } // left behind only if the process died mid-load
            return AndroidThumbnailLoader(library, ThumbnailStore(File(cache, "thumbnails")), scratch)
        }
    }
}
