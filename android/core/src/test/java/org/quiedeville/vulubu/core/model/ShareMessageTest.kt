package org.quiedeville.vulubu.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareMessageTest {
    private fun en(title: String, year: Int?, details: WorkDetails) =
        ShareMessage.build(title, year, details, { "« $it »" }, { "by $it" })

    @Test
    fun `a book names its authors, publisher and year`() {
        val book = WorkDetails.Book(authors = listOf("Frank Herbert"), publisher = "Chilton")
        assertEquals("« Dune » by Frank Herbert (Chilton, 1965)", en("Dune", 1965, book))
    }

    @Test
    fun `a film names all its directors and its year, in French too`() {
        val film = WorkDetails.Film(directors = listOf("Lana Wachowski", "Lilly Wachowski"))
        assertEquals(
            "« Matrix » by Lana Wachowski, Lilly Wachowski (1999)",
            en("Matrix", 1999, film)
        )
        assertEquals(
            "« Matrix » de Lana Wachowski, Lilly Wachowski (1999)",
            ShareMessage.build("Matrix", 1999, film, { "« $it »" }, { "de $it" })
        )
    }

    @Test
    fun `a missing field is left out with its punctuation`() {
        assertEquals("« X » by A", en("X", null, WorkDetails.Book(authors = listOf("A"))))
        assertEquals("« X » (2001)", en("X", 2001, WorkDetails.Book(publisher = " ")))
        assertEquals("« X » (P)", en("X", null, WorkDetails.Book(publisher = "P")))
        assertEquals("« Alien »", en("Alien", null, WorkDetails.Film()))
    }

    @Test
    fun `series, videos and shows give only the title`() {
        val series = WorkDetails.Series(creators = listOf("David Lynch"))
        assertEquals("« Twin Peaks »", en("Twin Peaks", 1990, series))
        assertEquals("« Clip »", en("Clip", 2020, WorkDetails.Video(channel = "C")))
    }

    @Test
    fun `the link goes on its own line when there is one`() {
        assertEquals(
            "« Dune »\nhttps://v.test/s/Ab3dEf7h/",
            ShareMessage.text("« Dune »", "https://v.test/s/Ab3dEf7h/")
        )
        assertEquals("« Dune »", ShareMessage.text("« Dune »", null))
    }
}
