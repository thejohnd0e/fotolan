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

/** Folders first, then photos, in the order of [contents]. */
fun FolderContents.entries(): List<FolderEntry> =
    folders.map { FolderEntry.Folder(it) } + photos.map { FolderEntry.Photo(it) }
