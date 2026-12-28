package org.quiedeville.vulubu.ui.show

import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.CandidatePerformanceDto
import org.quiedeville.vulubu.core.api.PlaceDto
import org.quiedeville.vulubu.core.api.VenueDto
import org.quiedeville.vulubu.core.model.ShowKind
import org.quiedeville.vulubu.core.model.ShowRole
import org.quiedeville.vulubu.data.repo.ShowRepository

/** Screen 15: the server's rules checked before saving (decision 33, OEU-15, OEU-17). */
class ShowFormTest {
    private val quartz = VenueChoice.new("Le Quartz")
    private val valid =
        ShowForm(title = "Feu !", performances = listOf(PerformanceForm(venue = quartz)))

    @Test
    fun aTitleAndAPerformanceWithItsVenueAreEnough() {
        assertTrue(valid.valid)
        assertEquals(setOf(ShowProblem.TITLE, ShowProblem.VENUE_MISSING), ShowForm().problems)
        assertEquals(
            setOf(ShowProblem.PERFORMANCE_MISSING),
            valid.copy(performances = emptyList()).problems
        )
    }

    @Test
    fun aTimeNeedsADateAndAnEndAStart() {
        val time = LocalTime.of(20, 30)
        fun problems(p: PerformanceForm) = valid.copy(performances = listOf(p)).problems
        assertEquals(
            setOf(ShowProblem.TIME_NEEDS_DATE),
            problems(PerformanceForm(venue = quartz, startsAt = time))
        )
        assertEquals(
            setOf(ShowProblem.END_NEEDS_START),
            problems(
                PerformanceForm(venue = quartz, date = LocalDate.of(2027, 1, 15), endsAt = time)
            )
        )
        assertTrue(
            problems(
                PerformanceForm(venue = quartz, date = LocalDate.of(2027, 1, 15), startsAt = time)
            ).isEmpty()
        )
    }

    @Test
    fun theUrlAndTheNewVenueFollowTheServer() {
        assertTrue(valid.copy(url = "http://lequartz.com/feu").valid)
        assertEquals(setOf(ShowProblem.URL), valid.copy(url = "www.lequartz.com").problems)
        assertEquals(setOf(ShowProblem.DURATION), valid.copy(duration = "0").problems)
        fun venue(v: VenueChoice) =
            valid.copy(performances = listOf(PerformanceForm(venue = v))).problems
        assertEquals(setOf(ShowProblem.VENUE_NAME), venue(quartz.copy(name = " ")))
        assertEquals(setOf(ShowProblem.VENUE_POSTAL_CODE), venue(quartz.copy(postalCode = "2")))
        assertTrue(venue(quartz.copy(postalCode = "29200")).isEmpty())
        // A venue's website is https only, unlike a show's URL.
        assertEquals(
            setOf(ShowProblem.VENUE_WEBSITE),
            venue(quartz.copy(website = "http://lequartz.com"))
        )
        // A known venue is the server's: nothing to check.
        assertTrue(venue(quartz.copy(name = "", known = true)).isEmpty())
    }

    @Test
    fun theRolesFollowTheKind() {
        assertEquals(ShowRole.entries, valid.roles)
        assertFalse(ShowRole.OPENING_ACTS in valid.copy(kind = ShowKind.THEATRE).roles)
        assertEquals(
            listOf(ShowRole.CAST, ShowRole.PERFORMERS, ShowRole.OPENING_ACTS),
            valid.copy(kind = ShowKind.CONCERT).roles
        )
    }

    @Test
    fun detailsKeepOnlyTheNamesOfTheKind() {
        val form = valid.copy(
            kind = ShowKind.CONCERT,
            names = mapOf(
                ShowRole.DIRECTORS to listOf("Ana"),
                ShowRole.PERFORMERS to listOf(" Pomme ", "Pomme", ""),
                ShowRole.OPENING_ACTS to listOf("Lou")
            ),
            company = " ",
            duration = "90",
            url = "https://pomme.fr"
        )
        val details = ShowRepository.details(form)
        assertEquals(JsonPrimitive("concert"), details["kind"])
        assertEquals(JsonArray(listOf(JsonPrimitive("Pomme"))), details["performers"])
        assertEquals(null, details["directors"])
        assertEquals(null, details["company"])
        assertEquals(JsonPrimitive(90), details["duration_minutes"])
        assertEquals(listOf("Pomme"), ShowRepository.people(form))
        assertEquals(listOf("Cie Lune"), ShowRepository.people(valid.copy(company = "Cie Lune")))
    }
}

/** OEU-14: screen 15 prefilled from a DATAtourisme result (issue #79). */
class ShowFormFromCandidateTest {
    private val place =
        PlaceDto(
            streetAddress = "60 rue du Château",
            postalCode = "29200",
            city = "Brest",
            insee = "29019",
            latitude = 48.39,
            longitude = -4.49
        )
    private val other = place.copy(streetAddress = "1 quai", latitude = 48.38)
    private val candidate = CandidateDto(
        type = "show",
        provider = "datatourisme",
        externalId = "u1",
        title = "Feu !",
        details = buildJsonObject {
            put("kind", "theatre")
            put("url", "https://lequartz.com/feu")
            put("datatourisme_uuid", "u1")
            put("datatourisme_producer", "Brest Métropole")
        },
        synopsis = "Une pièce.",
        contactName = "Le Quartz",
        performances = listOf(
            CandidatePerformanceDto("2027-01-15", "20:30:00", null, place = place),
            CandidatePerformanceDto("2027-01-16", "20:30:00", null, place = place),
            CandidatePerformanceDto("2027-02-01", null, null, place = other, venueId = "v9")
        )
    )

    @Test
    fun theNextDateIsCheckedAndEachAddressIsOneVenue() {
        val form = ShowForm.fromCandidate(
            candidate,
            mapOf(
                "v9" to VenueDto("v9", "La Carène", city = "Brest")
            )
        )
        assertEquals("Feu !", form.title)
        assertEquals(ShowKind.THEATRE, form.kind)
        assertEquals("https://lequartz.com/feu", form.url)
        assertEquals("u1", form.datatourismeUuid)
        assertEquals("Brest Métropole", form.producer)
        assertEquals("Le Quartz", form.contactName)
        assertEquals(listOf(true, false, false), form.performances.map { it.included })
        val (first, second, third) = form.performances
        // Same address, same venue: its name is typed once.
        assertEquals(first.venue!!.id, second.venue!!.id)
        assertEquals("", first.venue!!.name)
        assertEquals("29019", first.venue!!.insee)
        assertEquals(LocalTime.of(20, 30), first.startsAt)
        // A known venue at the address (the server found it): named already.
        assertEquals(
            VenueChoice(id = "v9", name = "La Carène", city = "Brest", known = true),
            third.venue
        )
        // Only the dates kept are checked: here the venue's name is missing.
        assertEquals(setOf(ShowProblem.VENUE_NAME), form.problems)
        val named = form.copy(
            performances = form.performances.map {
                it.copy(venue = it.venue!!.copy(name = "Le Quartz"))
            }
        )
        assertTrue(named.valid)
        assertEquals(
            setOf(ShowProblem.PERFORMANCE_MISSING),
            named.copy(
                performances = named.performances.map {
                    it.copy(included = false)
                }
            ).problems
        )
    }

    @Test
    fun aResultWithoutDatesGetsAnEmptyPerformanceToFill() {
        val form = ShowForm.fromCandidate(candidate.copy(performances = emptyList()))
        assertEquals(1, form.performances.size)
        assertEquals(setOf(ShowProblem.VENUE_MISSING), form.problems)
    }
}

/** Issue #80: the order of the performances on screens 5, 6 and 11. */
class PerformanceLineTest {
    private fun line(id: String, date: String?, time: String? = null) = PerformanceLine(
        id,
        "Le Quartz",
        "Brest",
        null,
        date?.let(LocalDate::parse),
        time?.let(LocalTime::parse),
        null,
        false
    )

    @Test
    fun upcomingFirstThenThePastThenTheUndated() {
        val today = LocalDate.of(2027, 1, 10)
        val lines = listOf(
            line("old", "2026-12-01"),
            line("none", null),
            line("late", "2027-02-01"),
            line("soon-evening", "2027-01-10", "20:30"),
            line("soon-afternoon", "2027-01-10", "15:00"),
            line("recent", "2027-01-09")
        )
        assertEquals(
            listOf("soon-afternoon", "soon-evening", "late", "recent", "old", "none"),
            PerformanceLine.ordered(lines, today).map { it.id }
        )
    }
}
