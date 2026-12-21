package io.github.thejohnd0e.fotolan.library

import java.io.OutputStream

/** Read-only access to a photo library. All failures are [LibraryException]; cancellation propagates. */
interface PhotoLibrary {
    /** Subfolders and supported photos (JPEG, PNG, WebP) of [folder], in server order. */
    suspend fun list(folder: FolderRef): FolderContents

    /**
     * Copies [photo] into [destination], which the caller owns and closes. Fails with
     * [LibraryFailure.TOO_LARGE] before more than [maxBytes] bytes are written. Remote handles are
     * closed on every outcome.
     */
    suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long)

    /** The first [maxBytes] bytes of [photo], or the whole file when it is shorter. Transfers no more than that. */
    suspend fun readStart(photo: PhotoRef, maxBytes: Int): ByteArray
}
