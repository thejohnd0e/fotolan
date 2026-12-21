package io.github.thejohnd0e.fotolan.thumbs

import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.ShareId
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Thumbnails kept on this device, at most [maxBytes] together: the ones not used for longest go first.
 * Originals are never stored. Each share has its own directory, so nothing is left of a removed one.
 * The system may empty the directory at any time; that only means loading again.
 */
class ThumbnailStore(
    private val directory: File,
    private val maxBytes: Long = MAX_BYTES,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Bytes stored; unknown until the first write counts them. */
    private var total = -1L

    /** The stored thumbnail of exactly this version of [photo], or null. */
    fun read(photo: PhotoRef): ByteArray? {
        val file = file(photo) ?: return null
        return try {
            if (!file.isFile) return null
            val bytes = file.readBytes()
            if (now() - file.lastModified() > TOUCH_MILLIS) file.setLastModified(now()) // marks it as used
            bytes
        } catch (_: IOException) {
            null
        }
    }

    /** Stores [bytes]; does nothing when that is impossible (no space) or the photo's version is unknown. */
    @Synchronized
    fun write(photo: PhotoRef, bytes: ByteArray) {
        val file = file(photo) ?: return
        val temporary = File(file.path + TEMPORARY)
        try {
            if (total < 0) total = files().sumOf { it.length() }
            file.parentFile?.mkdirs()
            val replaced = file.length()
            temporary.writeBytes(bytes)
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            file.setLastModified(now())
            total += bytes.size - replaced
        } catch (_: IOException) {
            temporary.delete()
        }
        if (total > maxBytes) trim()
    }

    @Synchronized
    fun forget(share: ShareId) {
        directory(share).deleteRecursively()
        total = -1
    }

    private fun trim() {
        val files = files().sortedBy { it.lastModified() }
        var left = files.sumOf { it.length() }
        for (file in files) {
            if (left <= maxBytes * 4 / 5) break // some room, so that not every write trims
            val size = file.length()
            if (file.delete()) left -= size
        }
        total = left
    }

    private fun files(): List<File> = directory.walkTopDown().filter { it.isFile }.toList()

    private fun directory(share: ShareId) = File(directory, hash(share.value))

    private fun file(photo: PhotoRef): File? {
        val stamp = photo.stamp ?: return null
        // '/' cannot occur inside a name, so different paths never give the same text.
        val version = (photo.folder.segments + photo.name).joinToString("/") + "/${stamp.size}/${stamp.modifiedMillis}/$FORMAT"
        return File(directory(photo.folder.shareId), hash(version))
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(HASH_CHARS)

    companion object {
        const val MAX_BYTES = 100L * 1024 * 1024

        /** Change it when thumbnails are made differently: old ones are then never read and get trimmed. */
        private const val FORMAT = 1
        private const val HASH_CHARS = 40
        private const val TEMPORARY = ".tmp"
        private const val TOUCH_MILLIS = 60 * 60_000L
    }
}
