package org.quiedeville.vulubu.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookshopsTest {
    private val expected = listOf(
        BookshopLink(
            "Librairies indépendantes",
            "https://www.librairiesindependantes.com/product/9782073161505/"
        ),
        BookshopLink("Place des Libraires", "https://www.placedeslibraires.fr/livre/9782073161505")
    )

    @Test
    fun linksFromTheIsbn13() = assertEquals(expected, Bookshops.links("9782073161505"))

    @Test
    fun linksFromTheIsbn10WhenItIsTheOnlyOne() {
        // 2-07-036822-X ↔ 978-2-07-036822-8
        assertEquals(
            "https://www.placedeslibraires.fr/livre/9782070368228",
            Bookshops.links(null, "207036822X").last().url
        )
    }

    @Test
    fun theIsbn13WinsOverTheIsbn10() =
        assertEquals(expected, Bookshops.links("9782073161505", "207036822X"))

    @Test
    fun noLinkWithoutAValidIsbn() {
        assertTrue(Bookshops.links(null).isEmpty())
        assertTrue(Bookshops.links("9782073161506").isEmpty())
        assertTrue(Bookshops.links("", "").isEmpty())
    }

    @Test
    fun anInvalidIsbn13FallsBackOnTheIsbn10() =
        assertEquals(2, Bookshops.links("bad", "207036822X").size)
}
