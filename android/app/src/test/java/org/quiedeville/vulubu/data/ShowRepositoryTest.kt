package org.quiedeville.vulubu.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.model.ShowRole
import org.quiedeville.vulubu.sync.Syncer
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.show.PerformanceForm
import org.quiedeville.vulubu.ui.show.ShowForm
import org.quiedeville.vulubu.ui.show.VenueChoice
import org.robolectric.annotation.Config

/** Issue #79: a show typed by hand, kept locally first, then sent by the sync. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ShowRepositoryTest {
    private val env = TestEnv()
    private val shows = env.container.shows

    @After
    fun tearDown() = env.close()

    @Test
    fun aShowIsCreatedOfflineWithItsVenuesAndPerformances() = runTest {
        val known = VenueChoice.known(env.api.addVenue("v0", "Le Quartz"))
        val new = VenueChoice.new("La Carène").copy(city = "Brest", postalCode = "29200")
        val form = ShowForm(
            title = " Feu ! ",
            synopsis = "Une pièce.",
            names = mapOf(ShowRole.DIRECTORS to listOf("Ana")),
            performances = listOf(
                PerformanceForm(
                    venue = known,
                    date = LocalDate.of(2027, 1, 15),
                    startsAt = LocalTime.of(20, 30)
                ),
                PerformanceForm(venue = new, hall = " Club "),
                PerformanceForm(venue = new, date = LocalDate.of(2027, 1, 16))
            )
        )
        val id = shows.create(form)
        val work = env.db.works().get(id)!!
        assertEquals("Feu !", work.title)
        assertEquals("pending", work.syncState)
        assertEquals("Une pièce.", work.synopsis)
        assertEquals(listOf("Ana"), work.people)
        assertEquals("synced", env.db.venues().get("v0")!!.syncState)
        assertEquals("pending", env.db.venues().get(new.id)!!.syncState)
        val performances = env.db.performances().ofWork(id)
        assertEquals(3, performances.size)
        assertEquals("20:30:00", performances.first().startsAt)
        assertEquals("Club", performances.single { it.startsOn == null }.hall)
        assertEquals(1, env.scheduler.now)

        // The sync sends the new venue only, then the show with its three performances.
        Syncer(env.api, env.db).sync()
        assertEquals(
            listOf("createVenue:${new.id}", "createManual:$id"),
            env.api.calls.filter { it.startsWith("create") }
        )
        assertEquals(3, env.api.works.getValue(id).performances.size)
        assertTrue(env.db.performances().ofWork(id).all { it.syncState == "synced" })
    }

    @Test
    fun suggestionsAreEmptyOfflineOrForAShortQuery() = runTest {
        env.api.names["director"] = listOf("Ana Delmas")
        assertEquals(listOf("Ana Delmas"), shows.suggestNames("director", "an"))
        assertEquals(emptyList<String>(), shows.suggestNames("director", "a"))
        env.api.namesDown = true
        assertEquals(emptyList<String>(), shows.suggestNames("director", "an"))
    }

    @Test
    fun aShowFromDatatourismeSendsItsRecordApartAndOnlyTheCheckedDates() = runTest {
        val form = ShowForm(
            title = "Feu !",
            datatourismeUuid = "u1",
            producer = "Brest Métropole",
            performances = listOf(
                PerformanceForm(
                    venue = VenueChoice.new("Le Quartz"),
                    fromDatatourisme = true,
                    timezone = "Europe/Paris"
                ),
                PerformanceForm(
                    venue = VenueChoice.new("Le Quartz"),
                    included = false,
                    fromDatatourisme = true
                )
            )
        )
        val id = shows.create(form)
        assertEquals(1, env.db.performances().ofWork(id).size)
        Syncer(env.api, env.db).sync()
        val sent = env.api.lastManual!!
        assertEquals("u1", sent.datatourismeUuid)
        // Read-only in `details`: the server fills them from the record it checks.
        assertEquals(null, sent.details["datatourisme_uuid"])
        assertEquals(null, sent.details["datatourisme_producer"])
        assertEquals(1, sent.performances!!.size)
    }

    @Test
    fun aPreparedResultNamesTheKnownVenueAtItsAddress() = runTest {
        env.api.addVenue("v9", "La Carène")
        env.api.nearby["29019"] = "v9"
        val place = org.quiedeville.vulubu.core.api.PlaceDto(
            city = "Brest",
            insee = "29019",
            latitude = 48.39,
            longitude = -4.49
        )
        val candidate = org.quiedeville.vulubu.core.api.CandidateDto(
            type = "show",
            provider = "datatourisme",
            externalId = "u1",
            title = "Feu !",
            performances = listOf(
                org.quiedeville.vulubu.core.api.CandidatePerformanceDto(
                    "2027-01-15",
                    place = place,
                    venueId = "v9"
                )
            )
        )
        val form = shows.prepare(candidate)
        assertEquals("La Carène", form.performances.single().venue!!.name)
        assertTrue(form.performances.single().venue!!.known)
        shows.offer(form)
        assertEquals(form, shows.takeDraft())
        assertEquals(null, shows.takeDraft())
    }

    @Test
    fun aPerformanceAddedOnlineCreatesItsNewVenueFirst() = runTest {
        env.api.addVenue("v0", "Le Quartz")
        val show = "01940000-0000-7000-8000-0000000000e1"
        env.api.addShow(show, venueId = "v0", performanceIds = arrayOf("p0"))
        val form = PerformanceForm(venue = VenueChoice.new("La Carène").copy(city = "Brest"))
        shows.addPerformance(show, form)
        val calls = env.api.calls.filter {
            it.startsWith("createVenue") ||
                it.startsWith("addPerformance")
        }
        assertEquals(listOf("createVenue:${form.venue!!.id}", "addPerformance:${form.id}"), calls)
        // The show stored again, with both performances, all synced.
        val stored = env.db.performances().ofWork(show)
        assertEquals(setOf("p0", form.id), stored.map { it.id }.toSet())
        assertTrue(stored.all { it.syncState == "synced" })
        // A known venue is not created again.
        shows.addPerformance(
            show,
            PerformanceForm(venue = VenueChoice.known(env.api.venues.getValue("v0")))
        )
        assertEquals(1, env.api.calls.count { it.startsWith("createVenue") })
    }
}
