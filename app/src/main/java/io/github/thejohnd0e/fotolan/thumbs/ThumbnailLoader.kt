package io.github.thejohnd0e.fotolan.thumbs

import android.graphics.Bitmap
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.flow.Flow

/** Small pictures for grids and folder covers. */
interface ThumbnailLoader {
    /** The thumbnail if it is in memory: shown at once, without a flash of an empty cell. */
    fun peek(photo: PhotoRef): Bitmap?

    /**
     * Emits the thumbnail of [photo], and before it a rougher one when that is available much sooner.
     * Fails like [io.github.thejohnd0e.fotolan.viewer.PhotoLoader] only if nothing at all can be shown.
     * Stops working as soon as it is no longer collected.
     */
    fun load(photo: PhotoRef): Flow<Bitmap>

    /** Deletes the stored thumbnails of a server that was removed from the app. */
    suspend fun forget(share: ShareId)
}
