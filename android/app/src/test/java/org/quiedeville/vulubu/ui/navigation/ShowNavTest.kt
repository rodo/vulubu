package org.quiedeville.vulubu.ui.navigation

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.data.local.PerformanceEntity
import org.quiedeville.vulubu.data.local.VenueEntity
import org.quiedeville.vulubu.data.local.WorkEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** Issue #79: a show typed by hand (screen 15), then its entry with the performance (screen 4). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h2400dp")
class ShowNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private lateinit var context: Context

    @After
    fun tearDown() = env.close()

    private fun start(setUp: () -> Unit = {}) {
        env = TestEnv(loggedIn = true)
        setUp()
        composeRule.setContent {
            context = LocalContext.current
            navController = TestNavHostController(context).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(
                env.container,
                "0.3.0+3",
                navController,
                BarcodeScanner { _, _, _ -> },
                sharedText = MutableStateFlow(null),
                onSharedTextOpened = {}
            )
        }
    }

    private fun route() = navController.currentDestination?.route

    private fun waitForRoute(expected: String) {
        try {
            composeRule.waitUntil(5_000) { route() == expected }
        } catch (e: Throwable) {
            System.err.println("DEBUG route=" + route() + " calls=" + env.api.calls)
            throw e
        }
    }

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    private fun waitForText(text: String) =
        composeRule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    /** Scrolled to first when it sits in a scrolling column (screen 15, the entry form). */
    private fun click(tag: String) {
        val node = composeRule.onNodeWithTag(tag)
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun openShowForm() {
        waitForTag("add-entry")
        composeRule.onNodeWithTag("add-entry").performClick()
        composeRule.onNodeWithTag("type-show").performClick()
        click("manual")
        waitForTag("show-title")
    }

    @Test
    fun aShowTypedByHandInAKnownVenueThenItsEntry() {
        start { env.api.addVenue("v0", "Le Quartz") }
        openShowForm()
        composeRule.onNodeWithTag("show-title").performTextInput("Feu !")
        click("kind-theatre")
        // Nothing saved without a venue.
        click("show-save")
        waitForText("Choose a venue or create one.")
        assertEquals(Routes.MANUAL, route())

        composeRule.onNodeWithTag(
            "performance-0-venue"
        ).performScrollTo().performTextInput("Quartz")
        waitForTag("performance-0-venue-suggestion")
        composeRule.onAllNodesWithTag("performance-0-venue-suggestion").onFirst().performClick()
        click("show-save")
        waitForRoute(Routes.NEW_ENTRY)

        // The show has a single performance: the entry starts on it.
        val work = runBlocking { env.db.works().pending() }.single()
        val performance = runBlocking { env.db.performances().ofWork(work.id) }.single()
        assertEquals("v0", performance.venueId)
        waitForTag("save")
        click("save")
        waitForRoute(Routes.ENTRY)
        val entry = runBlocking { env.db.entries().withState("pending") }.single()
        assertEquals(performance.id, entry.performanceId)
        assertEquals("planned", entry.status)
    }

    @Test
    fun aNewVenueAndANameProposedByTheCatalogue() {
        start { env.api.names["director"] = listOf("Ana Delmas") }
        openShowForm()
        composeRule.onNodeWithTag("show-title").performTextInput("Feu !")
        composeRule.onNodeWithTag("names-directors").performScrollTo().performTextInput("Ana")
        waitForTag("names-directors-suggestion")
        composeRule.onAllNodesWithTag("names-directors-suggestion").onFirst().performClick()
        composeRule.onNodeWithTag(
            "performance-0-venue"
        ).performScrollTo().performTextInput("La Carène")
        click("performance-0-venue-new")
        composeRule.onNodeWithTag(
            "performance-0-venue-city"
        ).performScrollTo().performTextInput("Brest")
        click("show-save")
        waitForRoute(Routes.NEW_ENTRY)
        val work = runBlocking { env.db.works().pending() }.single()
        assertEquals(listOf("Ana Delmas"), work.people)
        val venueId = runBlocking { env.db.performances().ofWork(work.id) }.single().venueId
        val venue = runBlocking { env.db.venues().get(venueId) }!!
        assertEquals("La Carène", venue.name)
        assertEquals("Brest", venue.city)
        assertEquals("pending", venue.syncState)
    }

    @Test
    fun aPastPerformanceProposesItsDateAsTheEndDate() {
        val show = "01940000-0000-7000-8000-0000000000b1"
        start {
            runBlocking {
                env.db.works().upsert(WorkEntity(show, "show", "Feu !"))
                env.db.venues().upsert(VenueEntity("v0", "Le Quartz", city = "Brest"))
                env.db.performances().upsertAll(
                    listOf(
                        PerformanceEntity("p1", show, "v0", startsOn = "2026-12-01"),
                        PerformanceEntity("p2", show, "v0", startsOn = "2030-01-01")
                    )
                )
            }
        }
        runBlocking { composeRule.awaitIdle() }
        composeRule.runOnIdle { navController.navigate(Routes.newEntry(show)) }
        waitForTag("performance-p2")
        click("performance-p2")
        // A future performance proposes nothing.
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("performance-use-date").fetchSemanticsNodes().size
        )
        click("performance-p1")
        click("performance-use-date")
        click("save")
        waitForRoute(Routes.ENTRY)
        val entry = runBlocking { env.db.entries().withState("pending") }.single()
        assertEquals("p1", entry.performanceId)
        assertEquals("finished", entry.status)
        assertEquals(LocalDate.of(2026, 12, 1).toString(), entry.finishedOn)
    }
}
