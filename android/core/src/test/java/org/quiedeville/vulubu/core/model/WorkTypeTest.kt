package org.quiedeville.vulubu.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkTypeTest {
    @Test
    fun apiValuesMatchTheServer() {
        assertEquals(
            listOf("book", "film", "series", "video", "show"),
            WorkType.entries.map {
                it.apiValue
            }
        )
    }

    @Test
    fun parsesAnApiValue() {
        assertEquals(WorkType.SERIES, WorkType.fromApiValue("series"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesAnUnknownApiValue() {
        WorkType.fromApiValue("podcast")
    }
}
