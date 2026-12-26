package org.quiedeville.vulubu.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeasonsTest {
    @Test
    fun parsesListsAndRanges() {
        assertEquals(listOf(1, 2, 4, 5, 6), Seasons.parse("1, 2, 4-6"))
        assertEquals(listOf(1, 2, 3), Seasons.parse("3 1 2 2"))
        assertEquals(emptyList<Int>(), Seasons.parse("  "))
    }

    @Test
    fun refusesInvalidText() {
        assertNull(Seasons.parse("0"))
        assertNull(Seasons.parse("3-1"))
        assertNull(Seasons.parse("one"))
        assertNull(Seasons.parse("1-2-3"))
        assertNull(Seasons.parse("1-500"))
    }

    @Test
    fun respectsTheKnownSeasonCount() {
        assertEquals(listOf(1, 2), Seasons.parse("1-2", max = 3))
        assertNull(Seasons.parse("4", max = 3))
    }

    @Test
    fun formatsCompactly() {
        assertEquals("1-3, 5", Seasons.format(listOf(1, 2, 3, 5)))
        assertEquals("2", Seasons.format(listOf(2)))
        assertEquals("", Seasons.format(emptyList()))
    }
}
