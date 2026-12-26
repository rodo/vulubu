package org.quiedeville.vulubu.ui.entries

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.data.local.TagEntity
import org.quiedeville.vulubu.data.local.WorkEntity

class EntryQueryTest {
    private fun item(
        id: String,
        type: String,
        title: String,
        person: String?,
        date: String,
        objective: Int,
        personal: Int,
        status: String = "finished",
        tags: List<String> = emptyList()
    ) = EntryWithWork(
        EntryEntity(id, "w$id", type, date, status, objective, personal),
        WorkEntity("w$id", type, title, people = listOfNotNull(person)),
        tags.map { TagEntity(it.lowercase(), it) }
    )

    private val all = listOf(
        item("1", "book", "Dune", "Frank Herbert", "2026-03-01", 4, 5, tags = listOf("SF")),
        item(
            "2",
            "film",
            "Alien",
            "Ridley Scott",
            "2025-07-14",
            5,
            3,
            tags = listOf("sf", "Horreur")
        ),
        item("3", "series", "Écran total", null, "2026-11-02", 2, 2, status = "abandoned"),
        item("4", "book", "émile", "Rousseau", "2026-11-02", 3, 4)
    )

    private fun ids(q: EntryQuery) = q.apply(all, Locale.FRENCH).map { it.entry.id }

    @Test
    fun newestFirstByDefault() = assertEquals(listOf("4", "3", "1", "2"), ids(EntryQuery()))

    @Test
    fun typeTab() = assertEquals(listOf("4", "1"), ids(EntryQuery(type = WorkType.BOOK)))

    @Test
    fun sortsByRatingsThenDate() {
        assertEquals(listOf("2", "1", "4", "3"), ids(EntryQuery(sort = EntrySort.RATING_OBJECTIVE)))
        assertEquals(listOf("1", "4", "2", "3"), ids(EntryQuery(sort = EntrySort.RATING_PERSONAL)))
    }

    @Test
    fun titleAndPersonSortsIgnoreCaseAndAccents() {
        assertEquals(listOf("2", "1", "3", "4"), ids(EntryQuery(sort = EntrySort.TITLE)))
        // Works without a person come last.
        assertEquals(listOf("1", "2", "4", "3"), ids(EntryQuery(sort = EntrySort.PERSON)))
    }

    @Test
    fun filters() {
        assertEquals(listOf("2"), ids(EntryQuery(year = 2025)))
        assertEquals(listOf("1", "2"), ids(EntryQuery(tag = "SF")))
        assertEquals(listOf("3"), ids(EntryQuery(status = EntryStatus.ABANDONED)))
        assertEquals(listOf("1", "2"), ids(EntryQuery(minObjective = 4)))
        assertEquals(listOf("4", "1"), ids(EntryQuery(minObjective = 3, minPersonal = 4)))
        assertEquals(2, EntryQuery(year = 2025, minPersonal = 1).filterCount)
        assertEquals(listOf(2026, 2025), EntryQuery.years(all))
    }
}
