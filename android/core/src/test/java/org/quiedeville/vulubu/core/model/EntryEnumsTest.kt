package org.quiedeville.vulubu.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EntryEnumsTest {
    @Test
    fun cinemaIsOnlyForFilms() {
        assertEquals(Medium.entries, Medium.forType(WorkType.FILM))
        assertEquals(
            listOf(Medium.TV, Medium.STREAMING, Medium.PHYSICAL),
            Medium.forType(WorkType.SERIES)
        )
        assertEquals(emptyList<Medium>(), Medium.forType(WorkType.BOOK))
    }

    @Test
    fun apiValuesRoundTrip() {
        assertEquals(EntryStatus.IN_PROGRESS, fromApi<EntryStatus>("in_progress"))
        assertEquals(Visibility.FOLLOWERS, fromApi<Visibility>("followers"))
        assertNull(fromApi<BookFormat>(null))
        assertNull(fromApi<LanguageVersion>("klingon"))
    }

    @Test
    fun detailsParsedByType() {
        val json = Json.parseToJsonElement(
            """{"creators": ["V. Gilligan"], "season_count": 5, "network": "AMC", "cast_members": []}"""
        ) as JsonObject
        val series = WorkDetails.parse(WorkType.SERIES, json) as WorkDetails.Series
        assertEquals(listOf("V. Gilligan"), series.creators)
        assertEquals(5, series.seasonCount)
        val book = WorkDetails.parse(WorkType.BOOK, JsonObject(emptyMap())) as WorkDetails.Book
        assertNull(book.isbn13)
    }
}
