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
}
