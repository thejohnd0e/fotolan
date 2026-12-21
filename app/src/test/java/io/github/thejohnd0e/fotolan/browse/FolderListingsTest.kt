@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.browse

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.testing.FakePhotoLibrary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderListingsTest {
    private val library = FakePhotoLibrary()
    private var now = 1_000_000L
    private val listings = FolderListings(library) { now }
    private val root = FolderRef.root(ShareId("s"))
    private val other = FolderRef.root(ShareId("other"))

    @Test
    fun keepsOrderedListingsAndAsksAgainOnlyWhenTooOld() = runTest {
        library.add(root, photos = listOf("b.jpg", "a.jpg"))
        assertNull(listings.cached(root))

        assertEquals(listOf("a.jpg", "b.jpg"), listings.get(root).photos.map { it.name })
        assertEquals(listings.get(root), listings.cached(root))
        assertEquals(1, library.listed.size)

        now += 60_000
        assertTrue(listings.isFresh(root))
        listings.get(root, maxAgeMillis = 60_000)
        assertEquals(1, library.listed.size)

        now += 1
        assertFalse(listings.isFresh(root))
        library.add(root, photos = listOf("c.jpg"))
        assertEquals("any age will do", 2, listings.get(root).photos.size)
        assertEquals(listOf("c.jpg"), listings.get(root, maxAgeMillis = 60_000).photos.map { it.name })
        assertTrue(listings.isFresh(root))
    }

    @Test
    fun simultaneousRequestsShareOneListing() = runTest {
        val gate = CompletableDeferred<Unit>()
        library.gates[root] = gate
        library.add(root, photos = listOf("a.jpg"))
        val requests = List(5) { async { listings.get(root) } }
        advanceUntilIdle()
        gate.complete(Unit)

        assertEquals(1, requests.map { it.await() }.toSet().size)
        assertEquals(1, library.listed.size)
    }

    @Test
    fun aFailureIsReportedAndNotKept() = runTest {
        library.failures[root] = LibraryFailure.UNREACHABLE
        val failure = runCatching { listings.get(root) }.exceptionOrNull()
        assertEquals(LibraryFailure.UNREACHABLE, (failure as LibraryException).failure)

        library.failures.clear()
        assertTrue(listings.get(root).isEmpty)
        assertEquals(2, library.listed.size)
    }

    @Test
    fun forgettingAShareAlsoDropsWhatIsStillOnItsWay() = runTest {
        listings.get(other)
        listings.get(root)
        val sub = root.child("slow")
        val gate = CompletableDeferred<Unit>()
        library.gates[sub] = gate
        launch { listings.get(sub) }
        advanceUntilIdle()

        listings.forget(root.shareId)
        gate.complete(Unit)
        advanceUntilIdle()

        assertNull(listings.cached(root))
        assertNull("listed with the old settings", listings.cached(sub))
        assertNotNull("another share is not affected", listings.cached(other))
    }

    @Test
    fun theLeastRecentlyUsedListingsAreDropped() = runTest {
        listings.get(root)
        repeat(127) { listings.get(root.child("f$it")) }
        listings.cached(root) // used just now
        listings.get(root.child("one more"))

        assertNotNull(listings.cached(root))
        assertNull(listings.cached(root.child("f0")))
        assertNotNull(listings.cached(root.child("f1")))

        // Very large folders count by their size; the newest one is always kept.
        library.add(other, photos = List(40_000) { "$it.jpg" })
        listings.get(other)
        assertNotNull(listings.cached(other))
        assertNull(listings.cached(root))
    }
}
