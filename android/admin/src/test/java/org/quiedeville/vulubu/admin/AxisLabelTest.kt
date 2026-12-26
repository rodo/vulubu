package org.quiedeville.vulubu.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AxisLabelTest {
    private val dates = listOf("2026-12-25", "2026-12-26")

    @Test
    fun aBucketShowsItsMonthAndDay() {
        assertEquals("12-25", axisDateLabel(dates, 0.0))
        assertEquals("12-26", axisDateLabel(dates, 1.0))
    }

    @Test
    fun aPositionWithoutBucketIsNeverBlank() {
        // Vico throws on a blank label (crash of 0.3.0 build 2).
        for (value in listOf(-1.0, 2.0, 7.0)) assertTrue(axisDateLabel(dates, value).isNotBlank())
        assertTrue(axisDateLabel(listOf(""), 0.0).isNotBlank())
        assertTrue(axisDateLabel(emptyList(), 0.0).isNotBlank())
    }
}
