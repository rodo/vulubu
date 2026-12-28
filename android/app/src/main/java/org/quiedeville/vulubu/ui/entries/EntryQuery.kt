package org.quiedeville.vulubu.ui.entries

import java.text.Collator
import java.util.Locale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.model.BookKind
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.Uuid7
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryEntity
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
    val minPersonal: Int = 0,
    /** Issue #24: books of this form only. */
    val bookKind: BookKind? = null
) {
    val filterCount: Int
        get() = listOf(
            year != null,
            tag != null,
            status != null,
            minObjective > 0,
            minPersonal > 0,
            bookKind != null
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
                (year == null || e.finishedOn?.startsWith("$year-") == true) &&
                (tag == null || item.tags.any { it.key == tag.lowercase() }) &&
                (status == null || e.status == status.apiValue) &&
                // Not rated is not 0: it only passes when no minimum is asked.
                (minObjective == 0 || (e.ratingObjective ?: -1) >= minObjective) &&
                (minPersonal == 0 || (e.ratingPersonal ?: -1) >= minPersonal) &&
                (bookKind == null || bookKindOf(item) == bookKind)
        }
        // Newest first as the tie-break of every sort: by end date, or by
        // creation date (in the UUID v7) for an entry without end date (CLA-1).
        val byDate = compareByDescending<EntryWithWork> {
            sortDate(it.entry)
        }.thenByDescending { it.entry.id }
        val comparator: Comparator<EntryWithWork> = when (sort) {
            EntrySort.DATE -> byDate
            // Not rated after every rating, 0 included.
            EntrySort.RATING_OBJECTIVE -> compareByDescending<EntryWithWork> {
                it.entry.ratingObjective ?: -1
            }.then(byDate)
            EntrySort.RATING_PERSONAL -> compareByDescending<EntryWithWork> {
                it.entry.ratingPersonal ?: -1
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
        /** Issue #24: the form of a book's entry, read from the details kept locally. */
        fun bookKindOf(item: EntryWithWork): BookKind? {
            if (item.entry.workType != WorkType.BOOK.apiValue) return null
            val details = runCatching {
                VulubuJson.decodeFromString(JsonObject.serializer(), item.work.detailsJson)
            }.getOrNull() ?: return null
            return BookKind.fromApiValue((details["kind"] as? JsonPrimitive)?.contentOrNull)
        }

        /** The forms of my books, in the list's order, for the form filter. */
        fun bookKinds(entries: List<EntryWithWork>): List<BookKind> {
            val found = entries.mapNotNull(::bookKindOf).toSet()
            return BookKind.entries.filter { it in found }
        }

        /** Years of the entries, newest first, for the year filter. */
        fun years(entries: List<EntryWithWork>): List<Int> = entries.mapNotNull {
            it.entry.finishedOn?.take(4)?.toIntOrNull()
        }.distinct().sortedDescending()

        /** End date, or creation date of the entry when it has none (ISO, sorts as text). */
        fun sortDate(entry: EntryEntity): String = entry.finishedOn
            ?: Uuid7.timeMillis(entry.id)?.let {
                java.time.Instant.ofEpochMilli(
                    it
                ).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
            }
            ?: ""
    }
}
