package org.quiedeville.vulubu.ui.show

import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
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
