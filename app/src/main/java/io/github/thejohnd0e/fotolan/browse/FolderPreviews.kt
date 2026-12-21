package io.github.thejohnd0e.fotolan.browse

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.PhotoRef
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** What a folder card shows: how much is directly inside, and a photo for the cover (null: none found). */
data class FolderPreview(val photos: Int, val folders: Int, val cover: PhotoRef?)

/** Finds covers and counts for folder cards. Runs a few listings at a time, whatever the number of cards. */
class FolderPreviews(private val listings: FolderListings) {
    private val slots = Semaphore(PARALLEL)
    private val recent = object : LinkedHashMap<FolderRef, FolderPreview>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<FolderRef, FolderPreview>) = size > RECENT
    }

    /** The last preview found, for showing a card at once; [load] then brings it up to date. */
    fun recent(folder: FolderRef): FolderPreview? = synchronized(recent) { recent[folder] }

    /** Fails with [LibraryException] when [folder] cannot be listed. */
    suspend fun load(folder: FolderRef): FolderPreview = slots.withPermit {
        val contents = listings.get(folder, MAX_AGE_MILLIS)
        val cover = contents.photos.firstOrNull() ?: coverBelow(contents.folders)
        FolderPreview(contents.photos.size, contents.folders.size, cover).also { found ->
            synchronized(recent) { recent[folder] = found }
        }
    }

    /** A folder of folders borrows a cover from below: depth first, giving up after a few listings. */
    private suspend fun coverBelow(folders: List<FolderRef>): PhotoRef? {
        val queue = ArrayDeque(folders)
        repeat(COVER_LISTINGS) {
            val next = queue.removeFirstOrNull() ?: return null
            val contents = try {
                listings.get(next, MAX_AGE_MILLIS)
            } catch (_: LibraryException) {
                return@repeat // e.g. no access to this one; a cover is not worth an error
            }
            contents.photos.firstOrNull()?.let { return it }
            queue.addAll(0, contents.folders)
        }
        return null
    }

    private companion object {
        const val PARALLEL = 4
        const val COVER_LISTINGS = 4
        const val RECENT = 512
        const val MAX_AGE_MILLIS = 10 * 60_000L
    }
}
