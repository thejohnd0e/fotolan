package io.github.thejohnd0e.fotolan.frame

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.ShareId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class ShuffleCycleTest {
    private val folder = FolderRef.root(ShareId("s"))
    private val photos = (0 until 6).map { folder.photo("p$it.jpg") }

    @Test
    fun cycleHasNoRepeatsAndBoundaryDoesNotDuplicate() {
        repeat(200) { seed ->
            val cycle = ShuffleCycle(photos, Random(seed))
            var lastShown: Any? = null
            repeat(5) {
                val round = List(photos.size) { cycle.next()!! }
                assertEquals("each photo once per cycle", photos.toSet(), round.toSet())
                if (lastShown != null) assertNotEquals("no repeat across the boundary", lastShown, round.first())
                round.forEach(cycle::markDisplayed)
                lastShown = round.last()
            }
        }
    }

    @Test
    fun lastDisplayedPhotoGoesLastEvenWhenTrailingPhotosWereNotShown() {
        repeat(200) { seed ->
            val cycle = ShuffleCycle(photos, Random(seed))
            val round = List(photos.size) { cycle.next()!! }
            // Only the first two were readable; the rest failed and were never displayed.
            cycle.markDisplayed(round[0])
            cycle.markDisplayed(round[1])
            val next = List(photos.size) { cycle.next()!! }
            assertEquals(round[1], next.last())
        }
    }

    @Test
    fun singleAndEmptyFolders() {
        val one = ShuffleCycle(photos.take(1), Random(1))
        repeat(3) { assertEquals(photos[0], one.next()); one.markDisplayed(photos[0]) }
        assertNull(ShuffleCycle(emptyList(), Random(1)).next())
    }

    @Test
    fun duplicateReferencesAreShownOncePerCycle() {
        val cycle = ShuffleCycle(photos.take(2) + photos.take(2), Random(3))
        assertEquals(photos.take(2).toSet(), setOf(cycle.next(), cycle.next()))
    }
}
