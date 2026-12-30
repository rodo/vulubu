package org.quiedeville.vulubu.ui.entries

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.quiedeville.vulubu.core.model.BookKind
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
    fun oneTypePressed() {
        assertEquals(listOf("4", "1"), ids(EntryQuery(types = setOf(WorkType.BOOK))))
    }

    @Test
    fun severalTypesPressed() = assertEquals(
        listOf("3", "2"),
        ids(EntryQuery(types = setOf(WorkType.FILM, WorkType.SERIES)))
    )

    @Test
    fun allTypesPressedTheFirstTimeAndTheSingleTypeFollowsThePressedOnes() {
        assertEquals(WorkType.entries.toSet(), EntryQuery().types)
        assertEquals(null, EntryQuery().singleType)
        assertEquals(WorkType.FILM, EntryQuery(types = setOf(WorkType.FILM)).singleType)
    }

    @Test
    fun aTapTogglesButNeverReleasesTheLastPressedType() {
        val films = EntryQuery(types = setOf(WorkType.FILM))
        assertEquals(setOf(WorkType.FILM, WorkType.SERIES), films.toggle(WorkType.SERIES).types)
        val back = films.toggle(WorkType.SERIES).toggle(WorkType.SERIES)
        assertEquals(setOf(WorkType.FILM), back.types)
        assertEquals(films, films.toggle(WorkType.FILM)) // the last one stays pressed
        assertThrows(IllegalArgumentException::class.java) { EntryQuery(types = emptySet()) }
    }

    @Test
    fun aLongPressKeepsTheTypeAloneThenPressesThemAllAgain() {
        val alone = EntryQuery().only(WorkType.SHOW)
        assertEquals(setOf(WorkType.SHOW), alone.types)
        assertEquals(WorkType.entries.toSet(), alone.only(WorkType.SHOW).types)
        assertEquals(setOf(WorkType.BOOK), alone.only(WorkType.BOOK).types)
    }

    @Test
    fun theFormFilterGoesWhenBooksAreReleased() {
        val novels = EntryQuery(bookKind = BookKind.NOVEL)
        assertTrue(novels.showsBooks)
        assertEquals(BookKind.NOVEL, novels.toggle(WorkType.FILM).bookKind)
        val noBooks = novels.toggle(WorkType.BOOK)
        assertFalse(noBooks.showsBooks)
        assertEquals(null, noBooks.bookKind)
        assertEquals(null, novels.only(WorkType.FILM).bookKind)
    }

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

    @Test
    fun entriesWithoutDateSortByCreationAndNotRatedComesLast() {
        // Created on 2026-12-20, after every end date of the fixtures: first.
        val created = org.quiedeville.vulubu.core.model.Uuid7.next(
            java.time.LocalDate.parse(
                "2026-12-20"
            ).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
                .toEpochMilli()
        ).toString()
        val planned = EntryWithWork(
            EntryEntity(created, "wp", "film", null, "planned", null, null),
            WorkEntity("wp", "film", "Heat"),
            emptyList()
        )
        val list = all + planned
        val byDate = EntryQuery().apply(list, Locale.FRENCH).map { it.entry.id }
        assertEquals(created, byDate.first())
        val byRating = EntryQuery(
            sort = EntrySort.RATING_OBJECTIVE
        ).apply(list, Locale.FRENCH).map {
            it.entry.id
        }
        assertEquals(created, byRating.last())
        // Not rated is not 0: a minimum rating leaves it out, no minimum keeps it.
        assertEquals(
            false,
            created in EntryQuery(minObjective = 1).apply(list, Locale.FRENCH).map { it.entry.id }
        )
        assertEquals(
            true,
            created in EntryQuery(year = null).apply(list, Locale.FRENCH).map { it.entry.id }
        )
        assertEquals(listOf(2026, 2025), EntryQuery.years(list))
        assertEquals(EntryStatus.PLANNED.apiValue, planned.entry.status)
    }

    /** Issue #24: the form filter, read from the details kept on the phone. */
    @Test
    fun bookKindFilter() {
        fun book(id: String, details: String) = EntryWithWork(
            EntryEntity(id, "w$id", "book", "2026-01-0$id", "finished", 3, 3),
            WorkEntity("w$id", "book", "Livre $id", detailsJson = details),
            emptyList()
        )
        val books = listOf(
            book("1", """{"kind":"essay"}"""),
            book("2", """{"kind":"novel"}"""),
            book("3", "{}"),
            book("4", """{"kind":"novel"}""")
        ) + all
        assertEquals(listOf(BookKind.NOVEL, BookKind.ESSAY), EntryQuery.bookKinds(books))
        val novels = EntryQuery(bookKind = BookKind.NOVEL)
        assertEquals(listOf("4", "2"), novels.apply(books, Locale.FRENCH).map { it.entry.id })
        assertEquals(1, novels.filterCount)
    }
}
