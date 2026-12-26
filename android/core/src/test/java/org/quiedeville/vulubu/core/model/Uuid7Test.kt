package org.quiedeville.vulubu.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Uuid7Test {
    @Test
    fun versionVariantAndTimestamp() {
        val now = 1_766_000_000_000L
        val uuid = Uuid7.next(now)
        assertEquals(7, uuid.version())
        assertEquals(2, uuid.variant())
        assertEquals(now, uuid.mostSignificantBits ushr 16)
    }

    @Test
    fun timeOrdered() {
        val a = Uuid7.next(1_000L).toString()
        val b = Uuid7.next(2_000L).toString()
        assertTrue(a < b)
    }

    @Test
    fun creationTimeComesBack() {
        assertEquals(
            1_766_000_000_000L,
            Uuid7.timeMillis(Uuid7.next(1_766_000_000_000L).toString())
        )
        assertNull(
            Uuid7.timeMillis(java.util.UUID.randomUUID().toString().replaceRange(14, 15, "4"))
        )
        assertNull(Uuid7.timeMillis("e1"))
    }
}
