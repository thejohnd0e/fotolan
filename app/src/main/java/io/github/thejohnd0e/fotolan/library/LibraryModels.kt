package io.github.thejohnd0e.fotolan.library

import java.util.Locale
import java.util.UUID

/** Identifies a saved share profile. */
data class ShareId(val value: String) {
    init {
        require(value.isNotBlank()) { "ShareId must not be blank" }
    }

    companion object {
        fun random(): ShareId = ShareId(UUID.randomUUID().toString())
    }
}

/** A folder inside a share, as exact remote name segments; the empty list is the share root. */
data class FolderRef(val shareId: ShareId, val segments: List<String>) {
    init {
        segments.forEach(PathSegments::require)
    }

    val isRoot: Boolean get() = segments.isEmpty()

    fun child(name: String): FolderRef = FolderRef(shareId, segments + name)

    /** The containing folder, or null at the share root: navigation never leaves the share. */
    fun parent(): FolderRef? = if (isRoot) null else FolderRef(shareId, segments.dropLast(1))

    fun photo(name: String, stamp: FileStamp? = null): PhotoRef = PhotoRef(this, name, stamp)

    companion object {
        fun root(shareId: ShareId): FolderRef = FolderRef(shareId, emptyList())
    }
}

/**
 * Size and times from the folder listing. A changed file gets a different stamp. [createdMillis]: when the
 * file appeared on the server, which for a copy is later than its modification; null when the server gave none.
 */
data class FileStamp(val size: Long, val modifiedMillis: Long, val createdMillis: Long? = null)

/**
 * A photo file identified by its folder and exact remote file name. [stamp] tells versions of the same
 * file apart, so a thumbnail of an older version is never shown; null when the server gave none.
 */
data class PhotoRef(val folder: FolderRef, val name: String, val stamp: FileStamp? = null) {
    init {
        PathSegments.require(name)
    }
}

/** Rules for one remote name segment: no traversal, separators, alternate data streams or NUL. */
object PathSegments {
    fun isValid(segment: String): Boolean =
        segment.isNotEmpty() && segment != "." && segment != ".." &&
            segment.none { it == '/' || it == '\\' || it == ':' || it == '\u0000' }

    fun require(segment: String) {
        require(isValid(segment)) { "Invalid path segment: \"$segment\"" }
    }
}

/** Still-image formats the viewer decodes, by file extension. */
object SupportedPhotos {
    private val extensions = setOf("jpg", "jpeg", "png", "webp")

    fun isSupported(fileName: String): Boolean =
        fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.ROOT) in extensions
}

data class FolderContents(val folders: List<FolderRef>, val photos: List<PhotoRef>) {
    val isEmpty: Boolean get() = folders.isEmpty() && photos.isEmpty()
}

enum class LibraryFailure { AUTH, UNREACHABLE, MISSING, DENIED, TOO_LARGE, IO }

/** A typed library failure. Coroutine cancellation is never wrapped in this. */
class LibraryException(val failure: LibraryFailure, cause: Throwable? = null) :
    Exception(failure.name, cause)
