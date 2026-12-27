package org.quiedeville.vulubu.ui.stats

import java.time.LocalDate
import java.time.YearMonth
import kotlinx.serialization.json.JsonObject
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryWithWork

/**
 * CLA-4: my figures for one type, computed on the phone from my own entries
 * (they are all there, even offline). Finished = status finished with an end
 * date; an average only counts the entries that have the rating.
 */
data class PersonalStats(
    val finished: Int,
    /** The last 12 months, oldest first, zeros included. */
    val byMonth: List<Pair<YearMonth, Int>>,
    /** Every year with a finished entry, newest first. */
    val byYear: List<Pair<Int, Int>>,
    val objectiveAvg: Double?,
    val personalAvg: Double?,
    /** Objective minus personal, on the entries that have both. */
    val gapAvg: Double?,
    /** Authors, directors or creators of my finished works, most frequent first. */
    val topPeople: List<Pair<String, Int>>,
    /** Books: pages read. */
    val pages: Int,
    /** Films and series: minutes watched. */
    val minutes: Int
) {
    companion object {
        const val MONTHS = 12
        const val PEOPLE = 5

        fun compute(
            entries: List<EntryWithWork>,
            type: WorkType,
            today: LocalDate = LocalDate.now()
        ): PersonalStats {
            val mine = entries.filter {
                it.entry.workType == type.apiValue && it.entry.syncState != SyncState.DELETING.value
            }
            val finished = mine.filter {
                it.entry.status == EntryStatus.FINISHED.apiValue && it.entry.finishedOn != null
            }
            val months = finished.groupingBy {
                YearMonth.parse(it.entry.finishedOn!!.take(7))
            }.eachCount()
            val thisMonth = YearMonth.from(today)
            val byMonth = (MONTHS - 1 downTo 0).map { back ->
                thisMonth.minusMonths(back.toLong()).let { it to (months[it] ?: 0) }
            }
            val byYear = finished.groupingBy { it.entry.finishedOn!!.take(4).toInt() }.eachCount()
                .toList().sortedByDescending { it.first }
            val objective = mine.mapNotNull { it.entry.ratingObjective }
            val personal = mine.mapNotNull { it.entry.ratingPersonal }
            val gaps = mine.mapNotNull { e ->
                val o = e.entry.ratingObjective
                val p = e.entry.ratingPersonal
                if (o != null && p != null) o - p else null
            }
            val people = finished.distinctBy {
                it.entry.workId
            }.flatMap { it.work.people.distinct() }
                .groupingBy { it }.eachCount().toList()
                .sortedWith(
                    compareByDescending<Pair<String, Int>> {
                        it.second
                    }.thenBy { it.first }
                )
                .take(PEOPLE)
            var pages = 0
            var minutes = 0
            finished.forEach { item ->
                when (val details = details(item, type)) {
                    is WorkDetails.Book -> pages += details.pageCount ?: 0
                    is WorkDetails.Film -> minutes += details.runtimeMinutes ?: 0
                    is WorkDetails.Series ->
                        minutes +=
                            seriesMinutes(details, item.entry.seasonsWatched)
                    is WorkDetails.Video -> minutes += (details.durationSeconds ?: 0) / 60
                    is WorkDetails.Show -> minutes += details.durationMinutes ?: 0
                    null -> Unit
                }
            }
            return PersonalStats(
                finished = finished.size,
                byMonth = byMonth,
                byYear = byYear,
                objectiveAvg = objective.average1(),
                personalAvg = personal.average1(),
                gapAvg = gaps.average1(),
                topPeople = people,
                pages = pages,
                minutes = minutes
            )
        }

        /** The whole series, or the share of its seasons I watched. */
        private fun seriesMinutes(details: WorkDetails.Series, seasons: List<Int>?): Int {
            val episodes = details.episodeCount ?: return 0
            val runtime = details.episodeRuntimeMinutes ?: return 0
            val total = episodes * runtime
            val count = details.seasonCount
            if (seasons.isNullOrEmpty() || count == null || count == 0) return total
            return total * seasons.size.coerceAtMost(count) / count
        }

        private fun details(item: EntryWithWork, type: WorkType): WorkDetails? = runCatching {
            WorkDetails.parse(
                type,
                VulubuJson.decodeFromString(JsonObject.serializer(), item.work.detailsJson)
            )
        }.getOrNull()

        private fun List<Int>.average1(): Double? =
            if (isEmpty()) null else Math.round(average() * 10) / 10.0
    }
}
