package io.github.thejohnd0e.fotolan.library

import java.util.Locale

/** What one deletion moved into the trash of its share: [names] of [folder], enough to put them back. */
data class TrashReceipt(val folder: FolderRef, val names: List<String>, val batch: String)

/**
 * One deletion in the trash of a share. [place] is the folder it came from, from the share root;
 * [names] are the files (or folders) it moved; [bytes] their size; [deletedAt] when, if known.
 */
data class TrashItem(
    val batch: String,
    val place: List<String>,
    val names: List<String>,
    val bytes: Long,
    val deletedAt: Long?,
)

/**
 * Deleting without erasing: a photo is moved into the hidden trash folder in the root of its share and
 * can be put back. The trash is erased only by [empty]. File contents are never changed. All failures are
 * [LibraryException]; [LibraryFailure.DENIED] means the server does not allow it.
 */
interface PhotoTrash {
    /**
     * Moves the photos or folders [names] of [folder] into the trash, as one deletion; photos with their
     * RAW and sidecar files when [withCompanions]. Fails only when none could be moved; [TrashReceipt.names]
     * says which were.
     */
    suspend fun trash(folder: FolderRef, names: List<String>, withCompanions: Boolean): TrashReceipt

    suspend fun trash(photo: PhotoRef, withCompanions: Boolean): TrashReceipt = trash(photo.folder, listOf(photo.name), withCompanions)

    /** Puts back what [receipt] moved; a name taken meanwhile gets a number. */
    suspend fun restore(receipt: TrashReceipt) = restore(receipt.folder.shareId, receipt.batch)

    suspend fun restore(share: ShareId, batch: String)

    /** Every deletion in the trash of [share], newest first. */
    suspend fun list(share: ShareId): List<TrashItem>

    /** Erases everything in the trash of [share]. */
    suspend fun empty(share: ShareId)
}

/** Files that belong to a photo: its RAW and the sidecars of editors, by name. */
object Companions {
    private val raw = setOf(
        "3fr", "ari", "arw", "bay", "cr2", "cr3", "crw", "dcr", "dng", "erf", "fff", "gpr", "iiq", "k25",
        "kdc", "mef", "mos", "mrw", "nef", "nrw", "orf", "pef", "raf", "raw", "rw2", "rwl", "sr2", "srf",
        "srw", "x3f",
    )
    private val sidecars = setOf("xmp", "dop", "pp3", "on1", "acr")
    private val all = raw + sidecars

    /**
     * True when [name] is a companion of [photo]: a RAW or sidecar extension after the photo's name with or
     * without its extension, as in IMG_1.CR3, IMG_1.xmp, IMG_1.CR3.xmp or IMG_1.jpg.xmp. Case is ignored.
     */
    fun isCompanion(photo: String, name: String): Boolean {
        if (name.equals(photo, ignoreCase = true)) return false
        val stem = photo.substringBeforeLast('.')
        var rest = name
        while (rest.contains('.') && rest.substringAfterLast('.').lowercase(Locale.ROOT) in all) {
            rest = rest.substringBeforeLast('.')
            if (rest.equals(photo, ignoreCase = true) || rest.equals(stem, ignoreCase = true)) return true
        }
        return false
    }
}
