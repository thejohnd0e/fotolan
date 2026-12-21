package io.github.thejohnd0e.fotolan.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FocusRowsTest {
    private val favorites = FocusRow("favorites", listOf("f1", "f2", "f3"))
    private val nas = FocusRow("s:nas", listOf("d1", "d2"))
    private val loading = FocusRow("s:laptop", emptyList())
    private val more = FocusRow("more", listOf("add"))

    @Test
    fun focusReturnsToTheWantedCard() {
        assertEquals("d2", focusTarget(listOf(favorites, nas, more), "d2"))
        assertEquals("a server stands for its first card", "d1", focusTarget(listOf(favorites, nas, more), "s:nas"))
    }

    @Test
    fun withoutAWantedCardItIsTheFirstOne() {
        assertEquals("f1", focusTarget(listOf(favorites, nas, more), null))
        assertEquals("f1", focusTarget(listOf(favorites, nas, more), "gone"))
    }

    @Test
    fun aRowThatIsLoadingIsWaitedFor() {
        assertNull(focusTarget(listOf(loading, nas, more), null))
        assertNull(focusTarget(listOf(favorites, loading, more), "s:laptop"))
        assertEquals("not when another card is wanted", "d1", focusTarget(listOf(loading, nas, more), "d1"))
    }

    @Test
    fun aRemovedCardPassesFocusToItsNeighbour() {
        val rows = listOf(favorites, nas, more)
        assertEquals("f2", neighbour(rows, "f1", "f1"))
        assertEquals("f2", neighbour(rows, "f3", "f3"))
        assertEquals("focus was elsewhere", "d1", neighbour(rows, "f1", "d1"))

        val single = listOf(FocusRow("favorites", listOf("f1")), nas, more)
        assertEquals("the row goes away with its last card", "s:nas", neighbour(single, "f1", "f1"))
    }
}
