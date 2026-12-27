package org.quiedeville.vulubu.ui.show

import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.PlaceDto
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
    val known: Boolean = false,
    /** From a DATAtourisme address (OEU-17): its town code and coordinates. */
    val insee: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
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
            known = true,
            insee = venue.insee,
            latitude = venue.latitude,
            longitude = venue.longitude
        )

        /** A DATAtourisme address: everything but the name, which the user types (OEU-17). */
        fun at(place: PlaceDto) = VenueChoice(
            id = Uuid7.next().toString(),
            name = "",
            city = place.city.orEmpty(),
            streetAddress = place.streetAddress.orEmpty(),
            postalCode = place.postalCode.orEmpty(),
            insee = place.insee,
            latitude = place.latitude,
            longitude = place.longitude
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
    val endsAt: LocalTime? = null,
    /** A DATAtourisme date is kept only when checked (issue #79); a typed one always is. */
    val included: Boolean = true,
    val fromDatatourisme: Boolean = false,
    /** The record's time zone; the phone's for a typed performance. */
    val timezone: String? = null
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
    val performances: List<PerformanceForm> = listOf(PerformanceForm()),
    /** Prefilled from this DATAtourisme record (OEU-14); the server checks it at creation. */
    val datatourismeUuid: String? = null,
    /** Who published the record, credited on the screen (Licence Ouverte). */
    val producer: String? = null,
    /** The record's contact: often the venue's name, proposed for it (OEU-17). */
    val contactName: String? = null
) {
    /** The performances saved: the typed ones and the checked DATAtourisme dates. */
    val kept: List<PerformanceForm> get() = performances.filter { it.included }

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
            if (kept.isEmpty()) add(ShowProblem.PERFORMANCE_MISSING)
            kept.forEach { addAll(it.problems) }
        }

    val valid: Boolean get() = problems.isEmpty()

    companion object {
        val WEB_URL = Regex("^https?://\\S+$")

        /**
         * Screen 15 prefilled from a DATAtourisme result (OEU-14): its dates to check, the next
         * one checked; one venue per address, the known venue there when the server found one
         * ([venues], by id), else the address to name.
         */
        fun fromCandidate(
            candidate: CandidateDto,
            venues: Map<String, VenueDto> = emptyMap()
        ): ShowForm {
            val details = candidate.details
            fun text(key: String) = (details[key] as? JsonPrimitive)?.contentOrNull
            val byPlace = mutableMapOf<String, VenueChoice?>()
            val performances = candidate.performances.mapIndexed { index, p ->
                val key =
                    p.venueId
                        ?: p.place?.let {
                            "${it.insee}|${it.latitude}|${it.longitude}|${it.streetAddress}"
                        }
                        ?: ""
                val venue = byPlace.getOrPut(key) {
                    p.venueId?.let(venues::get)?.let(VenueChoice::known)
                        ?: p.place?.let(VenueChoice::at)
                }
                PerformanceForm(
                    venue = venue,
                    date = parseDate(p.startsOn),
                    startsAt = parseTime(p.startsAt),
                    endsAt = parseTime(p.endsAt),
                    included = index == 0,
                    fromDatatourisme = true,
                    timezone = p.timezone
                )
            }
            return ShowForm(
                title = candidate.title.take(MAX_TITLE),
                kind = ShowKind.fromApiValue(text("kind")),
                synopsis = candidate.synopsis.take(MAX_SYNOPSIS),
                url = text("url").orEmpty(),
                performances = performances.ifEmpty { listOf(PerformanceForm()) },
                datatourismeUuid = text("datatourisme_uuid") ?: candidate.externalId,
                producer = candidate.attribution?.producer ?: text("datatourisme_producer"),
                contactName = candidate.contactName?.takeIf { it.isNotBlank() }
            )
        }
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
