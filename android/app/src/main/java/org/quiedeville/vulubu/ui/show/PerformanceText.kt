package org.quiedeville.vulubu.ui.show

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.quiedeville.vulubu.data.local.PerformanceWithVenue

/** "15 janv. 2027": the date as the phone's language writes it. */
fun formatDate(date: LocalDate): String =
    date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

/** "20:30": the time as the phone's language writes it. */
fun formatTime(time: LocalTime): String =
    time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

/** A server or Room time ("20:30:00") read back; null when missing or unreadable. */
fun parseTime(value: String?): LocalTime? =
    value?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

fun parseDate(value: String?): LocalDate? = value?.let {
    runCatching { LocalDate.parse(it) }.getOrNull()
}

/** "Le Quartz, Brest · Grande salle": where a performance takes place. */
fun placeText(venue: String, city: String?, hall: String?): String = listOfNotNull(
    listOfNotNull(
        venue,
        city?.takeIf {
            it.isNotBlank()
        }
    ).joinToString(", "),
    hall?.takeIf { it.isNotBlank() }
)
    .joinToString(" · ")

/** "15 janv. 2027, 20:30–22:00": when; null without a date. */
fun whenText(date: LocalDate?, startsAt: LocalTime?, endsAt: LocalTime?): String? {
    date ?: return null
    val times = listOfNotNull(
        startsAt?.let(::formatTime),
        endsAt?.let(::formatTime)
    ).joinToString("–")
    return listOf(formatDate(date), times).filter { it.isNotEmpty() }.joinToString(", ")
}

/** One line for a stored performance: place, then when. */
fun PerformanceWithVenue.text(): String = listOfNotNull(
    placeText(venue.name, venue.city, performance.hall),
    whenText(
        parseDate(performance.startsOn),
        parseTime(performance.startsAt),
        parseTime(performance.endsAt)
    )
).joinToString(" · ")
