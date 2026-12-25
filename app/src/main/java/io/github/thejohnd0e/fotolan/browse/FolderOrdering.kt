package io.github.thejohnd0e.fotolan.browse

import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.PhotoRef

/** Case-insensitive name order; names equal ignoring case are ordered by their exact characters. */
val NameOrder: Comparator<String> = String.CASE_INSENSITIVE_ORDER.thenComparing(naturalOrder())

/** Folders and photos each sorted by [NameOrder]; the result does not depend on server order. */
fun orderFolder(contents: FolderContents): FolderContents = FolderContents(
    folders = contents.folders.sortedWith(compareBy(NameOrder) { it.segments.last() }),
    photos = contents.photos.sortedWith(compareBy(NameOrder) { it.name }),
)

/** How the photos of a folder are ordered; folders always come first, by name. */
enum class PhotoOrder {
    NEWEST,
    OLDEST,
    NAME,
    NAME_REVERSED;

    /** The next one, wrapping around: on TV one button goes through them. */
    fun next(): PhotoOrder = entries[(ordinal + 1) % entries.size]

    /**
     * [photos] in this order, whatever order they come in. By time means when a file appeared in the folder,
     * else when it was changed; files without either come last, and equal ones are ordered by name.
     */
    fun sort(photos: List<PhotoRef>): List<PhotoRef> = photos.sortedWith(comparator)

    private val comparator: Comparator<PhotoRef>
        get() {
            val byName = compareBy<PhotoRef, String>(NameOrder) { it.name }
            return when (this) {
                NEWEST -> compareByDescending<PhotoRef> { it.time ?: Long.MIN_VALUE }.then(byName)
                OLDEST -> compareBy<PhotoRef> { it.time ?: Long.MAX_VALUE }.then(byName)
                NAME -> byName
                NAME_REVERSED -> byName.reversed()
            }
        }

    companion object {
        val DEFAULT = NEWEST

        /** The photo that comes first by [NEWEST], in whatever order [photos] are. */
        fun newest(photos: List<PhotoRef>): PhotoRef? = photos.minWithOrNull(NEWEST.comparator)

        private val PhotoRef.time: Long? get() = stamp?.run { createdMillis ?: modifiedMillis }
    }
}

/** One row of a folder listing. [key] is stable and exact: "A.jpg" and "a.jpg" get different keys. */
sealed interface FolderEntry {
    val key: String
    val name: String

    data class Folder(val ref: FolderRef) : FolderEntry {
        override val name: String get() = ref.segments.last()
        override val key: String get() = "d:$name"
    }

    data class Photo(val ref: PhotoRef) : FolderEntry {
        override val name: String get() = ref.name
        override val key: String get() = photoKey(ref)
    }

    companion object {
        fun photoKey(photo: PhotoRef): String = "p:${photo.name}"
    }
}

/** Whether there is a choice to hide the folders: only beside photos, or there would be no way into them. */
val FolderContents.canHideFolders: Boolean get() = folders.isNotEmpty() && photos.isNotEmpty()

/** What of the folder is on screen when its folders are to be shown or not. */
fun FolderContents.visible(showFolders: Boolean): FolderContents =
    if (showFolders || !canHideFolders) this else copy(folders = emptyList())

/** Folders first, then photos, in the order of [contents]. */
fun FolderContents.entries(): List<FolderEntry> =
    folders.map { FolderEntry.Folder(it) } + photos.map { FolderEntry.Photo(it) }
