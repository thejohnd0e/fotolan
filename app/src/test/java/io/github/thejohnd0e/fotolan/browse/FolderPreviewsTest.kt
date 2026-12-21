@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.browse

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.testing.FakePhotoLibrary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderPreviewsTest {
    private val library = FakePhotoLibrary()
    private val previews = FolderPreviews(FolderListings(library))
    private val root = FolderRef.root(ShareId("s"))

    @Test
    fun theFirstPhotoIsTheCover() = runTest {
        library.add(root, folders = listOf("Sub"), photos = listOf("b.jpg", "a.jpg"))
        assertNull(previews.recent(root))

        val preview = previews.load(root)

        assertEquals(FolderPreview(photos = 2, folders = 1, cover = root.photo("a.jpg")), preview)
        assertEquals(preview, previews.recent(root))
        assertEquals("subfolders are not needed", listOf(root), library.listed)
    }

    @Test
    fun aFolderOfFoldersBorrowsACoverFromBelow() = runTest {
        library.add(root, folders = listOf("1 denied", "2 empty", "3 nested"))
        library.failures[root.child("1 denied")] = LibraryFailure.DENIED
        val nested = root.child("3 nested")
        library.add(nested, folders = listOf("deep"))
        library.add(nested.child("deep"), photos = listOf("x.jpg"))

        assertEquals(FolderPreview(photos = 0, folders = 3, cover = nested.child("deep").photo("x.jpg")), previews.load(root))
    }

    @Test
    fun theSearchForACoverGivesUpSoon() = runTest {
        library.add(root, folders = List(50) { "empty %02d".format(it) })
        library.add(root.child("empty 49"), photos = listOf("x.jpg"))

        assertEquals(FolderPreview(photos = 0, folders = 50, cover = null), previews.load(root))
        assertEquals("the folder itself and four below", 5, library.listed.size)
    }

    @Test
    fun aFolderThatCannotBeListedFails() = runTest {
        library.failures[root] = LibraryFailure.UNREACHABLE
        val failure = runCatching { previews.load(root) }.exceptionOrNull()
        assertEquals(LibraryFailure.UNREACHABLE, (failure as LibraryException).failure)
        assertNull(previews.recent(root))
    }

    @Test
    fun manyCardsDoNotFloodTheServer() = runTest {
        val gate = CompletableDeferred<Unit>()
        val folders = List(30) { root.child("f$it") }
        folders.forEach { library.gates[it] = gate }
        folders.forEach { launch { previews.load(it) } }
        advanceUntilIdle()
        assertEquals(4, library.mostAtOnce)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(4, library.mostAtOnce)
        assertTrue(folders.all { previews.recent(it) != null })
    }
}
