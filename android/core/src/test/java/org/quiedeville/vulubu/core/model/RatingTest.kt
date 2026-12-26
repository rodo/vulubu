package org.quiedeville.vulubu.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class RatingTest {
    @Test
    fun acceptsEveryValueFromZeroToFive() {
        assertEquals((0..5).toList(), (0..5).map { Rating(it).value })
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesANegativeValue() {
        Rating(-1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesAValueAboveFive() {
        Rating(6)
    }
}
