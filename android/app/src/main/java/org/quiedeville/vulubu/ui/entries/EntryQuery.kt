package org.quiedeville.vulubu.ui.entries

import java.text.Collator
import java.util.Locale
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryWithWork

enum class EntrySort { DATE, RATING_OBJECTIVE, RATING_PERSONAL, TITLE, PERSON }

/** CLA-1 and CLA-2: type tab, sort and filters of "My entries", applied locally. */
data class EntryQuery(
    val type: WorkType? = null,
    val sort: EntrySort = EntrySort.DATE,
    val year: Int? = null,
    val tag: String? = null,
    val status: EntryStatus? = null,
    val minObjective: Int = 0,
    val minPersonal: Int = 0
) {
    val filterCount: Int
        get() = listOf(
            year != null,
            tag != null,
            status != null,
            minObjective > 0,
            minPersonal > 0
        ).count {
            it
        }

    fun apply(
        entries: List<EntryWithWork>,
        locale: Locale = Locale.getDefault()
    ): List<EntryWithWork> {
        val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        val filtered = entries.filter { item ->
            val e = item.entry
            (type == null || e.workType == type.apiValue) &&
                (year == null || e.finishedOn.startsWith("$year-")) &&
                (tag == null || item.tags.any { it.key == tag.lowercase() }) &&
                (status == null || e.status == status.apiValue) &&
                e.ratingObjective >= minObjective &&
                e.ratingPersonal >= minPersonal
        }
        // Newest first as the tie-break of every sort.
        val byDate = compareByDescending<EntryWithWork> {
            it.entry.finishedOn
        }.thenByDescending { it.entry.id }
        val comparator: Comparator<EntryWithWork> = when (sort) {
            EntrySort.DATE -> byDate
            EntrySort.RATING_OBJECTIVE -> compareByDescending<EntryWithWork> {
                it.entry.ratingObjective
            }.then(byDate)
            EntrySort.RATING_PERSONAL -> compareByDescending<EntryWithWork> {
                it.entry.ratingPersonal
            }.then(byDate)
            EntrySort.TITLE -> Comparator<EntryWithWork> { a, b ->
                collator.compare(a.work.title, b.work.title)
            }.then(byDate)
            EntrySort.PERSON -> Comparator<EntryWithWork> { a, b ->
                val pa = a.work.people.firstOrNull()
                val pb = b.work.people.firstOrNull()
                when {
                    pa == pb -> 0
                    pa == null -> 1 // works without a person last
                    pb == null -> -1
                    else -> collator.compare(pa, pb)
                }
            }.then(byDate)
        }
        return filtered.sortedWith(comparator)
    }

    companion object {
        /** Years of the entries, newest first, for the year filter. */
        fun years(entries: List<EntryWithWork>): List<Int> = entries.mapNotNull {
            it.entry.finishedOn.take(4).toIntOrNull()
        }.distinct().sortedDescending()
    }
}
