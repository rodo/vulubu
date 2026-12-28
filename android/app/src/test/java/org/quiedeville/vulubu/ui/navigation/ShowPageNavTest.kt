package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.api.AttributionDto
import org.quiedeville.vulubu.core.api.PerformanceDto
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.storeWork
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** Issue #80: a show's page, its performances, and what a reader adds (OEU-18). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h2400dp")
class ShowPageNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private val show = "01940000-0000-7000-8000-0000000000d1"

    @After
    fun tearDown() = env.close()

    private fun start() {
        env = TestEnv(loggedIn = true)
        env.api.addVenue("v0", "Le Quartz")
        val work = env.api.addShow(show, venueId = "v0", performanceIds = arrayOf("p0"))
        env.api.works[show] = work.copy(
            details = buildJsonObject {
                put("kind", "theatre")
                putJsonArray("directors") { add(JsonPrimitive("Ariane Mnouchkine")) }
                put("datatourisme_uuid", "u1")
            },
            attribution = AttributionDto("DATAtourisme", "Licence Ouverte", "Brest Métropole"),
            performances = listOf(
                PerformanceDto("p-past", env.api.venues.getValue("v0"), startsOn = "2020-03-01"),
                PerformanceDto(
                    "p0",
                    env.api.venues.getValue("v0"),
                    startsOn = "2030-01-15",
                    startsAt = "20:30:00"
                ),
                PerformanceDto(
                    "p-off",
                    env.api.venues.getValue("v0"),
                    startsOn = "2030-01-16",
                    canceled = true
                )
            )
        )
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.3.0+3", navController, BarcodeScanner { _, _, _ -> })
        }
    }

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    private fun waitForText(text: String) =
        composeRule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    private fun click(tag: String) {
        val node = composeRule.onNodeWithTag(tag)
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun myEntry(performanceId: String? = null) = runBlocking {
        env.db.storeWork(env.api.works.getValue(show))
        env.db.entries().upsert(
            EntryEntity(
                "e1",
                show,
                "show",
                null,
                syncState = "synced",
                updatedAt = "x",
                performanceId = performanceId
            )
        )
    }

    @Test
    fun theWorkPageShowsCreditsPerformancesAndSource() {
        start()
        runBlocking { navController.navigate(Routes.work(show)) }
        waitForText("Directed by Ariane Mnouchkine")
        waitForTag("show-performance-p0")
        waitForText("Brest Métropole")
        // Not in my list: no pencil, but the report.
        composeRule.onNodeWithTag("complete-show").assertDoesNotExist()
        waitForTag("report-work-info")
        // Upcoming first, canceled said, the past last.
        val order = listOf("p0", "p-off", "p-past").map { id ->
            composeRule.onNodeWithTag("show-performance-$id").fetchSemanticsNode().boundsInRoot.top
        }
        assertEquals(order.sorted(), order)
        waitForText("canceled")
    }

    @Test
    fun aPerformanceAddedFromTheWorkPageInANewVenue() {
        start()
        runBlocking { navController.navigate(Routes.work(show)) }
        waitForTag("add-performance")
        click("add-performance")
        waitForTag("performance-save")
        // Saved without a venue: the problem is said, nothing sent.
        click("performance-save")
        waitForText("venue")
        assertEquals(emptyList<String>(), env.api.calls.filter { it.startsWith("addPerformance") })
        composeRule.onNodeWithTag("performance-0-venue").performTextInput("La Carène")
        click("performance-0-venue-new")
        composeRule.onNodeWithTag("performance-0-venue-city").performTextInput("Brest")
        click("performance-save")
        composeRule.waitUntil(5_000) { navController.currentDestination?.route == Routes.WORK }
        val added = env.api.works.getValue(show).performances.last()
        assertEquals("La Carène", added.venue.name)
        assert(
            env.api.calls.indexOfFirst { it.startsWith("createVenue") } <
                env.api.calls.indexOfFirst { it.startsWith("addPerformance") }
        )
        waitForTag("show-performance-${added.id}")
        // Kept in Room with the show.
        assertEquals(4, runBlocking { env.db.performances().ofWork(show) }.size)
    }

    @Test
    fun aViewerCompletesTheEmptyCreditsFromTheEntry() {
        start()
        myEntry(performanceId = "p0")
        runBlocking { navController.navigate(Routes.entry("e1")) }
        waitForText("Directed by Ariane Mnouchkine")
        // The performance of the entry is marked.
        waitForText("(seen)")
        click("complete-show")
        waitForTag("fill-directors-filled")
        composeRule.onNodeWithTag("names-playwrights").performTextInput("Joël Pommerat")
        click("names-playwrights-add")
        composeRule.onNodeWithTag("fill-url").performTextInput("https://lequartz.com/feu")
        click("fill-save")
        waitForText("Written by Joël Pommerat")
        val (id, body) = env.api.showFills.single()
        assertEquals(show, id)
        assertEquals(JsonArray(listOf(JsonPrimitive("Joël Pommerat"))), body.details["playwrights"])
        assertEquals(JsonPrimitive("https://lequartz.com/feu"), body.details["url"])
        // A filled field is never sent.
        assertNull(body.details["directors"])
        assertNull(body.details["company"])
    }

    @Test
    fun theSharedEntryShowsTheShowWithoutActions() {
        start()
        env.api.sharedEntry("s1", "alice", show)
        env.api.shared.replaceAll { it.copy(performanceId = "p0") }
        runBlocking { navController.navigate(Routes.sharedEntry("s1")) }
        waitForText("Directed by Ariane Mnouchkine")
        waitForText("(seen)")
        waitForTag("show-attribution")
        composeRule.onNodeWithTag("complete-show").assertDoesNotExist()
        composeRule.onNodeWithTag("add-performance").assertDoesNotExist()
    }
}
