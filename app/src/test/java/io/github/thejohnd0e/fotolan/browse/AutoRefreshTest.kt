package io.github.thejohnd0e.fotolan.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoRefreshTest {
    @Test
    fun typedTimesAreTakenOnlyWithinTheRange() {
        assertEquals(45, AutoRefresh.parse("45", minutes = false))
        assertEquals(120, AutoRefresh.parse(" 2 ", minutes = true))
        assertEquals(10, AutoRefresh.parse("10", minutes = false))
        assertEquals(86_400, AutoRefresh.parse("1440", minutes = true))
        listOf("", "9", "0", "-30", "1.5", "abc", "86401", "99999999999999999999").forEach { assertNull(it, AutoRefresh.parse(it, minutes = false)) }
        listOf("0", "1441", "86400").forEach { assertNull(it, AutoRefresh.parse(it, minutes = true)) }
    }

    @Test
    fun stepsGoThroughTheWholeRangeAndStopAtItsEnds() {
        val up = generateSequence(AutoRefresh.MIN_SECONDS) { s -> AutoRefresh.longer(s).takeIf { it != s } }.toList()
        val down = generateSequence(AutoRefresh.MAX_SECONDS) { s -> AutoRefresh.shorter(s).takeIf { it != s } }.toList()
        assertEquals(AutoRefresh.MAX_SECONDS, up.last())
        assertEquals(up, down.reversed())
        assertTrue(up.containsAll(AutoRefresh.CHOICES))
        assertEquals("from a typed time to the next step", 50, AutoRefresh.longer(47))
        assertEquals(45, AutoRefresh.shorter(47))
    }
}
