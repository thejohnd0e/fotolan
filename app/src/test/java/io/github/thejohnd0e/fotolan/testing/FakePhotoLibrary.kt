package io.github.thejohnd0e.fotolan.testing

import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoRef
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.OutputStream

/** Listings from memory; a folder that was not added is empty. Records every request. */
class FakePhotoLibrary : PhotoLibrary {
    val listed = mutableListOf<FolderRef>()
    val contents = mutableMapOf<FolderRef, FolderContents>()
    val failures = mutableMapOf<FolderRef, LibraryFailure>()

    /** Listings wait here. They ignore cancellation, like a blocking read that finishes late. */
    val gates = mutableMapOf<FolderRef, CompletableDeferred<Unit>>()
    var mostAtOnce = 0
        private set
    private var running = 0

    fun add(folder: FolderRef, folders: List<String> = emptyList(), photos: List<String> = emptyList()) {
        contents[folder] = FolderContents(folders.map { folder.child(it) }, photos.map { folder.photo(it) })
    }

    override suspend fun list(folder: FolderRef): FolderContents {
        listed += folder
        mostAtOnce = maxOf(mostAtOnce, ++running)
        try {
            gates[folder]?.let { withContext(NonCancellable) { it.await() } }
            failures[folder]?.let { throw LibraryException(it) }
            return contents[folder] ?: FolderContents(emptyList(), emptyList())
        } finally {
            running--
        }
    }

    override suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long) = error("unused")
    override suspend fun readStart(photo: PhotoRef, maxBytes: Int): ByteArray = error("unused")
}
