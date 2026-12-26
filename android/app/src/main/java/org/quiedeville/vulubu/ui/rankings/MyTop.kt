package org.quiedeville.vulubu.ui.rankings

import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.ui.entries.EntryQuery

/** Which of my two ratings orders my top. */
enum class TopCriterion { PERSONAL, OBJECTIVE }

/** A line of my top: one per work, with its rank and whether it can move among equals. */
data class TopItem(
    val item: EntryWithWork,
    val rating: Int,
    val position: Int,
    val canMoveUp: Boolean,
    val canMoveDown: Boolean
)

/**
 * CLA-3: my top per type, ordered by one of my ratings. Works of equal rating
 * keep the order I chose (`topRank`), then the most recent first. A work read
 * twice appears once, with its best-rated entry. Not rated: not in the top.
 */
object MyTop {
    fun build(
        entries: List<EntryWithWork>,
        type: WorkType,
        criterion: TopCriterion
    ): List<TopItem> {
        val rated = entries.filter {
            it.entry.workType == type.apiValue &&
                it.entry.syncState != SyncState.DELETING.value &&
                rating(it.entry, criterion) != null
        }
        val order = compareByDescending<EntryWithWork> { rating(it.entry, criterion) }
            .thenBy { it.entry.topRank ?: Int.MAX_VALUE }
            .thenByDescending { EntryQuery.sortDate(it.entry) }
            .thenByDescending { it.entry.id }
        val best = rated.sortedWith(order).distinctBy { it.entry.workId }
        return best.mapIndexed { index, item ->
            val value = rating(item.entry, criterion)!!
            TopItem(
                item = item,
                rating = value,
                position = index + 1,
                canMoveUp = index > 0 && rating(best[index - 1].entry, criterion) == value,
                canMoveDown =
                index < best.lastIndex && rating(best[index + 1].entry, criterion) == value
            )
        }
    }

    /**
     * The new order of the entries tied with `index` after moving it one step up
     * or down: every tied entry gets its rank, so the order is kept everywhere.
     */
    fun move(top: List<TopItem>, index: Int, up: Boolean): List<String> {
        val moved = top.getOrNull(index) ?: return emptyList()
        val target = if (up) index - 1 else index + 1
        if (top.getOrNull(target)?.rating != moved.rating) return emptyList()
        val group = top.filter {
            it.rating == moved.rating
        }.map { it.item.entry.id }.toMutableList()
        val from = group.indexOf(moved.item.entry.id)
        val to = if (up) from - 1 else from + 1
        group[from] = group[to].also { group[to] = group[from] }
        return group
    }

    fun rating(entry: EntryEntity, criterion: TopCriterion): Int? = when (criterion) {
        TopCriterion.PERSONAL -> entry.ratingPersonal
        TopCriterion.OBJECTIVE -> entry.ratingObjective
    }
}
