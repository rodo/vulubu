package org.quiedeville.vulubu.ui.rankings

import org.junit.Assert.assertEquals
import org.junit.Test
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.data.local.WorkEntity

class MyTopTest {
    private fun item(
        id: String,
        work: String,
        personal: Int?,
        objective: Int? = 3,
        rank: Int? = null,
        date: String = "2026-01-0$id",
        type: String = "book",
        state: String = "synced"
    ) = EntryWithWork(
        EntryEntity(
            id = id,
            workId = work,
            workType = type,
            finishedOn = date,
            status = "finished",
            ratingObjective = objective,
            ratingPersonal = personal,
            topRank = rank,
            syncState = state
        ),
        WorkEntity(work, type, "Title $work"),
        emptyList()
    )

    private fun ids(top: List<TopItem>) = top.map { it.item.entry.id }

    @Test
    fun byRatingThenMyOrderThenNewest() {
        val entries = listOf(
            item("1", "a", 4),
            item("2", "b", 5),
            item("3", "c", 4, rank = 0),
            item("4", "d", 4),
            item("5", "e", null), // not rated: not in the top
            item("6", "f", 5, type = "film"), // another type
            item("7", "g", 5, state = "deleting")
        )
        val top = MyTop.build(entries, WorkType.BOOK, TopCriterion.PERSONAL)
        assertEquals(listOf("2", "3", "4", "1"), ids(top))
        assertEquals(listOf(1, 2, 3, 4), top.map { it.position })
        assertEquals(listOf(false, false, true, true), top.map { it.canMoveUp })
        assertEquals(listOf(false, true, true, false), top.map { it.canMoveDown })
        // All rated 3 on the objective: my order first, then the newest.
        assertEquals(
            listOf("3", "5", "4", "2", "1"),
            ids(MyTop.build(entries, WorkType.BOOK, TopCriterion.OBJECTIVE))
        )
    }

    @Test
    fun aWorkReadTwiceAppearsOnceWithItsBestEntry() {
        val top = MyTop.build(
            listOf(item("1", "a", 2), item("2", "a", 5)),
            WorkType.BOOK,
            TopCriterion.PERSONAL
        )
        assertEquals(listOf("2"), ids(top))
    }

    @Test
    fun movingOnlyHappensAmongEqualsAndRanksTheWholeGroup() {
        val top = MyTop.build(
            listOf(item("1", "a", 5), item("2", "b", 4), item("3", "c", 4), item("4", "d", 4)),
            WorkType.BOOK,
            TopCriterion.PERSONAL
        )
        assertEquals(listOf("1", "4", "3", "2"), ids(top))
        assertEquals(listOf("3", "4", "2"), MyTop.move(top, 2, up = true))
        assertEquals(listOf("4", "2", "3"), MyTop.move(top, 2, up = false))
        assertEquals(emptyList<String>(), MyTop.move(top, 1, up = true)) // above is a 5
        assertEquals(emptyList<String>(), MyTop.move(top, 0, up = true))
    }
}
