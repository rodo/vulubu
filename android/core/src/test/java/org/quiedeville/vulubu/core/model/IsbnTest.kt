package org.quiedeville.vulubu.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IsbnTest {
    @Test
    fun isbn13ChecksumAndPrefix() {
        assertTrue(Isbn.isValidIsbn13("9782070612758"))
        assertFalse(Isbn.isValidIsbn13("9782070612757"))
        assertFalse(Isbn.isValidIsbn13("4006381333931")) // valid EAN-13, not a book
        assertFalse(Isbn.isValidIsbn13("978207061275"))
    }

    @Test
    fun isbn10WithXCheckDigit() {
        assertTrue(Isbn.isValidIsbn10("2070612759"))
        assertTrue(Isbn.isValidIsbn10("080442957X"))
        assertFalse(Isbn.isValidIsbn10("2070612758"))
    }

    @Test
    fun toIsbn13NormalisesAndConverts() {
        assertEquals("9782070612758", Isbn.toIsbn13("978-2-07-061275-8"))
        assertEquals("9782070612758", Isbn.toIsbn13("2 07 061275 9"))
        assertEquals("9780804429573", Isbn.toIsbn13("080442957x"))
        assertNull(Isbn.toIsbn13("not an isbn"))
    }

    @Test
    fun barcodeMustBeABook() {
        assertEquals("9782070612758", Isbn.fromBarcode("9782070612758"))
        assertNull(Isbn.fromBarcode("3017620422003")) // a jar of spread
        assertNull(Isbn.fromBarcode("9782070612750")) // wrong check digit
    }
}
