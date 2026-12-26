package org.quiedeville.vulubu.ui.stats

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.data.local.WorkEntity

class PersonalStatsTest {
    private val today = LocalDate.parse("2026-12-27")

    private fun item(
        id: String,
        type: String,
        date: String?,
        objective: Int? = null,
        personal: Int? = null,
        status: String = "finished",
        details: String = "{}",
        people: List<String> = emptyList(),
        seasons: List<Int>? = null
    ) = EntryWithWork(
        EntryEntity(
            id = id,
            workId = "w$id",
            workType = type,
            finishedOn = date,
            status = status,
            ratingObjective = objective,
            ratingPersonal = personal,
            seasonsWatched = seasons
        ),
        WorkEntity("w$id", type, "T$id", people = people, detailsJson = details),
        emptyList()
    )

    @Test
    fun booksFinishedByMonthAndYearWithPagesAndAuthors() {
        val books = listOf(
            item(
                "1",
                "book",
                "2026-12-01",
                5,
                3,
                details = """{"page_count": 300}""",
                people = listOf("Herbert")
            ),
            item(
                "2",
                "book",
                "2026-12-20",
                3,
                null,
                details = """{"page_count": 120}""",
                people = listOf("Le Guin")
            ),
            item(
                "3",
                "book",
                "2025-06-01",
                null,
                4,
                details = """{"page_count": 80}""",
                people = listOf("Herbert")
            ),
            item("4", "book", null, 1, 1), // finished without date: not in the finished figures
            item("5", "book", null, status = "planned"),
            item("6", "film", "2026-12-02", 5, 5)
        )
        val stats = PersonalStats.compute(books, WorkType.BOOK, today)
        assertEquals(3, stats.finished)
        assertEquals(12, stats.byMonth.size)
        assertEquals(YearMonth.of(2026, 12) to 2, stats.byMonth.last())
        assertEquals(YearMonth.of(2026, 1) to 0, stats.byMonth.first())
        assertEquals(listOf(2026 to 2, 2025 to 1), stats.byYear)
        assertEquals(3.0, stats.objectiveAvg) // 5, 3, 1: not rated is not 0
        assertEquals(2.7, stats.personalAvg) // 3, 4, 1
        assertEquals(1.0, stats.gapAvg) // (5-3) and (1-1)
        assertEquals(listOf("Herbert" to 2, "Le Guin" to 1), stats.topPeople)
        assertEquals(500, stats.pages)
        assertEquals(0, stats.minutes)
    }

    @Test
    fun filmsAndSeriesInMinutesWithTheShareOfSeasonsWatched() {
        val film = item("1", "film", "2026-11-01", details = """{"runtime_minutes": 117}""")
        val series = """{"episode_count": 20, "episode_runtime_minutes": 50, "season_count": 4}"""
        assertEquals(117, PersonalStats.compute(listOf(film), WorkType.FILM, today).minutes)
        val whole = item("2", "series", "2026-11-01", details = series)
        val half = item("3", "series", "2026-11-02", details = series, seasons = listOf(1, 2))
        val stats = PersonalStats.compute(listOf(whole, half), WorkType.SERIES, today)
        assertEquals(1000 + 500, stats.minutes)
        assertNull(stats.objectiveAvg)
        assertNull(stats.gapAvg)
    }
}
