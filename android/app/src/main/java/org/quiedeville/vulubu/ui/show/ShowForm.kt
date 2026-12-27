package org.quiedeville.vulubu.ui.show

import java.time.LocalDate
import java.time.LocalTime
import org.quiedeville.vulubu.core.api.VenueDto
import org.quiedeville.vulubu.core.model.ShowKind
import org.quiedeville.vulubu.core.model.ShowRole
import org.quiedeville.vulubu.core.model.Uuid7

/**
 * The venue of a performance (OEU-17): a known one picked in the predictive input, or a new
 * one typed here, created with the show (offline too).
 */
data class VenueChoice(
    val id: String,
    val name: String,
    val city: String = "",
    val streetAddress: String = "",
    val postalCode: String = "",
    val website: String = "",
    /** Picked among the server's venues; a new venue otherwise. */
    val known: Boolean = false
) {
    /** What a new venue lacks or gets wrong; empty for a known venue. */
    val problems: Set<ShowProblem>
        get() = if (known) {
            emptySet()
        } else {
            buildSet {
                if (name.isBlank() || name.trim().length > MAX_TEXT) add(ShowProblem.VENUE_NAME)
                if (city.trim().length > MAX_TEXT) add(ShowProblem.VENUE_CITY)
                if (streetAddress.trim().length > MAX_ADDRESS) add(ShowProblem.VENUE_ADDRESS)
                val postal = postalCode.trim().uppercase()
                if (postal.isNotEmpty() &&
                    !POSTAL_CODE.matches(postal)
                ) {
                    add(ShowProblem.VENUE_POSTAL_CODE)
                }
                val site = website.trim()
                if (site.isNotEmpty() && (!site.startsWith("https://") || site.length > MAX_URL)) {
                    add(ShowProblem.VENUE_WEBSITE)
                }
            }
        }

    companion object {
        fun known(venue: VenueDto) = VenueChoice(
            id = venue.id,
            name = venue.name,
            city = venue.city.orEmpty(),
            streetAddress = venue.streetAddress.orEmpty(),
            postalCode = venue.postalCode.orEmpty(),
            website = venue.website.orEmpty(),
            known = true
        )

        fun new(name: String) = VenueChoice(id = Uuid7.next().toString(), name = name.trim())

        /** The server's check (docs/data-model.md § 5.5). */
        val POSTAL_CODE = Regex("^[0-9A-Z][0-9A-Z -]{1,8}[0-9A-Z]$")
    }
}

/** One performance: the venue is required, the date and times are not (decision 33). */
data class PerformanceForm(
    val id: String = Uuid7.next().toString(),
    val venue: VenueChoice? = null,
    val hall: String = "",
    val date: LocalDate? = null,
    val startsAt: LocalTime? = null,
    val endsAt: LocalTime? = null
) {
    val problems: Set<ShowProblem>
        get() = buildSet {
            if (venue == null) add(ShowProblem.VENUE_MISSING) else addAll(venue.problems)
            if (hall.trim().length > MAX_TEXT) add(ShowProblem.HALL)
            if (startsAt != null && date == null) add(ShowProblem.TIME_NEEDS_DATE)
            if (endsAt != null && startsAt == null) add(ShowProblem.END_NEEDS_START)
        }
}

/** Screen 15 (OEU-15): a show typed by hand. */
data class ShowForm(
    val title: String = "",
    val kind: ShowKind? = null,
    val synopsis: String = "",
    val duration: String = "",
    val url: String = "",
    val names: Map<ShowRole, List<String>> = emptyMap(),
    val company: String = "",
    val performances: List<PerformanceForm> = listOf(PerformanceForm())
) {
    /** The roles shown for the kind: all of them when none is chosen. */
    val roles: List<ShowRole> get() = ShowRole.entries.filter { it.allowedFor(kind) }

    /** The names of a role kept at save: trimmed, without blanks nor repeats. */
    fun namesOf(role: ShowRole): List<String> = if (role.allowedFor(
            kind
        )
    ) {
        names[role].orEmpty().map(
            String::trim
        ).filter(String::isNotEmpty).distinct()
    } else {
        emptyList()
    }

    val durationMinutes: Int? get() = duration.trim().toIntOrNull()

    val problems: Set<ShowProblem>
        get() = buildSet {
            if (title.isBlank() || title.trim().length > MAX_TITLE) add(ShowProblem.TITLE)
            if (synopsis.trim().length > MAX_SYNOPSIS) add(ShowProblem.SYNOPSIS)
            if (duration.isNotBlank() &&
                (durationMinutes ?: 0) !in 1..MAX_DURATION
            ) {
                add(ShowProblem.DURATION)
            }
            val link = url.trim()
            if (link.isNotEmpty() &&
                (!WEB_URL.matches(link) || link.length > MAX_URL)
            ) {
                add(ShowProblem.URL)
            }
            if (company.trim().length > MAX_TEXT) add(ShowProblem.COMPANY)
            if (roles.any { role ->
                    namesOf(role).let {
                        it.size > ShowRole.MAX_NAMES ||
                            it.any { n -> n.length > ShowRole.MAX_NAME }
                    }
                }
            ) {
                add(ShowProblem.NAMES)
            }
            if (performances.isEmpty()) add(ShowProblem.PERFORMANCE_MISSING)
            performances.forEach { addAll(it.problems) }
        }

    val valid: Boolean get() = problems.isEmpty()

    companion object {
        val WEB_URL = Regex("^https?://\\S+$")
    }
}

enum class ShowProblem {
    TITLE,
    SYNOPSIS,
    DURATION,
    URL,
    COMPANY,
    NAMES,
    PERFORMANCE_MISSING,
    VENUE_MISSING,
    VENUE_NAME,
    VENUE_CITY,
    VENUE_ADDRESS,
    VENUE_POSTAL_CODE,
    VENUE_WEBSITE,
    HALL,
    TIME_NEEDS_DATE,
    END_NEEDS_START
}

/* The server's limits (docs/data-model.md § 5). */
const val MAX_TITLE = 500
const val MAX_SYNOPSIS = 2000
const val MAX_TEXT = 200
const val MAX_ADDRESS = 300
const val MAX_URL = 500
const val MAX_DURATION = 10000
