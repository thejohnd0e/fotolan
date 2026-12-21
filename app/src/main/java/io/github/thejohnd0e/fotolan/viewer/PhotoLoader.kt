package io.github.thejohnd0e.fotolan.viewer

import android.graphics.Bitmap
import io.github.thejohnd0e.fotolan.library.PhotoRef

/**
 * Loads one photo on demand, decoded to fit a viewport. Transport failures keep their
 * [io.github.thejohnd0e.fotolan.library.LibraryException] type; unreadable image content is a
 * [PhotoDecodeException]; cancellation propagates.
 */
interface PhotoLoader {
    suspend fun load(photo: PhotoRef, targetWidth: Int, targetHeight: Int): Bitmap
}

/** The file was read, but it is not a decodable image. */
class PhotoDecodeException(message: String, cause: Throwable? = null) : Exception(message, cause)
