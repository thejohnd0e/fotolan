package io.github.thejohnd0e.fotolan.browse

import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Ordered folder listings, shared by the home screen, the folder covers and browsing. The most recently
 * used ones are kept in memory, so a folder whose cover is already shown opens at once.
 */
class FolderListings(
    private val library: PhotoLibrary,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Kept(val contents: FolderContents, val at: Long) {
        val size = contents.folders.size + contents.photos.size
    }

    private val kept = LinkedHashMap<FolderRef, Kept>(16, 0.75f, true)
    private var keptEntries = 0
    private var epoch = 0
    private val loading = ConcurrentHashMap<FolderRef, Mutex>()

    /** The kept listing, however old, or null. */
    fun cached(folder: FolderRef): FolderContents? = synchronized(kept) { kept[folder]?.contents }

    /** True when the kept listing is at most [maxAgeMillis] old. */
    fun isFresh(folder: FolderRef, maxAgeMillis: Long = FRESH_MILLIS): Boolean = freshOrNull(folder, maxAgeMillis) != null

    /** How long until the kept listing is [ageMillis] old; 0 if it already is, or there is none. */
    fun millisUntilAge(folder: FolderRef, ageMillis: Long): Long = synchronized(kept) {
        val age = kept[folder]?.let { now() - it.at } ?: return 0
        if (age in 0..ageMillis) ageMillis - age else 0
    }

    /** The kept listing if it is at most [maxAgeMillis] old, otherwise a new one. Simultaneous requests share one listing. */
    suspend fun get(folder: FolderRef, maxAgeMillis: Long = Long.MAX_VALUE): FolderContents {
        freshOrNull(folder, maxAgeMillis)?.let { return it }
        val mutex = loading.computeIfAbsent(folder) { Mutex() }
        try {
            return mutex.withLock { freshOrNull(folder, maxAgeMillis) ?: reload(folder) }
        } finally {
            loading.remove(folder, mutex)
        }
    }

    /** Always asks the server. */
    suspend fun reload(folder: FolderRef): FolderContents {
        val started = synchronized(kept) { epoch }
        val contents = orderFolder(library.list(folder))
        synchronized(kept) { if (epoch == started) keep(folder, contents) }
        return contents
    }

    /** Changes the kept listing of [folder], if there is one, e.g. after a photo was deleted. */
    fun edit(folder: FolderRef, change: (FolderContents) -> FolderContents) = synchronized(kept) {
        epoch++ // a listing still on its way may be from before the change
        kept[folder]?.let { keep(folder, change(it.contents)) }
    }

    /** Drops everything known about [share], e.g. because its address or password changed. */
    fun forget(share: ShareId) = synchronized(kept) {
        epoch++ // a listing still on its way belongs to the old settings
        kept.keys.filter { it.shareId == share }.forEach(::drop)
    }

    private fun freshOrNull(folder: FolderRef, maxAgeMillis: Long): FolderContents? = synchronized(kept) {
        kept[folder]?.takeIf { maxAgeMillis == Long.MAX_VALUE || now() - it.at in 0..maxAgeMillis }?.contents
    }

    private fun keep(folder: FolderRef, contents: FolderContents) {
        drop(folder)
        val added = Kept(contents, now())
        kept[folder] = added
        keptEntries += added.size
        while (kept.size > 1 && (kept.size > MAX_FOLDERS || keptEntries > MAX_ENTRIES)) drop(kept.keys.first())
    }

    private fun drop(folder: FolderRef) {
        kept.remove(folder)?.let { keptEntries -= it.size }
    }

    companion object {
        /** After this long, showing a folder again also asks the server for changes. */
        const val FRESH_MILLIS = 60_000L
        private const val MAX_FOLDERS = 128
        private const val MAX_ENTRIES = 30_000
    }
}
