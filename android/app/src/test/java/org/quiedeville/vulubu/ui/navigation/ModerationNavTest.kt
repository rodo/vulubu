package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** SOC-8 (block, report) and decision 20 (private review, shared note). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class ModerationNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private val dune = "01940000-0000-7000-8000-000000000001"

    @After
    fun tearDown() = env.close()

    private fun start() {
        env = TestEnv(loggedIn = true)
        env.api.addWork(dune)
        env.api.addPerson("alice").addPerson("bob")
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.6.0+7", navController, BarcodeScanner { _, _, _ -> })
        }
    }

    private fun waitForText(text: String) {
        try {
            composeRule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)
        } catch (e: Throwable) {
            System.err.println("DEBUG calls=" + env.api.calls)
            System.err.println(composeRule.onRoot(useUnmergedTree = true).printToString())
            throw e
        }
    }

    private fun waitForRoute(expected: String) = composeRule.waitUntil(5_000) {
        navController.currentDestination?.route == expected
    }

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    @Test
    fun blockingHidesTheEntriesAndUnblockingFromMyListRestoresThem() {
        start()
        env.api.following += "alice"
        env.api.sharedEntry("s1", "alice", dune, note = "Alice shares this")
        runBlocking { navController.navigate(Routes.user("alice")) }
        waitForText("Alice shares this")
        composeRule.onNodeWithTag("block-user").performClick()
        composeRule.waitUntil(5_000) { "block:alice" in env.api.calls }
        waitForText("You blocked this account")
        composeRule.onNodeWithText("Alice shares this").assertDoesNotExist()
        composeRule.onNodeWithTag("follow-button").assertDoesNotExist()
        assertEquals(emptySet<String>(), env.api.following)
        // Profile → blocked accounts → unblock.
        runBlocking { navController.navigate(Routes.PROFILE) }
        waitForTag("my-blocked")
        composeRule.onNodeWithTag("my-blocked").performScrollTo().performClick()
        waitForTag("unblock-alice")
        composeRule.onNodeWithTag("unblock-alice").performClick()
        composeRule.waitUntil(5_000) { "unblock:alice" in env.api.calls }
        waitForText("Nobody")
    }

    @Test
    fun reportAnAccountAndOneOfItsNotes() {
        start()
        env.api.sharedEntry("s1", "alice", dune, note = "Spoils the end")
        runBlocking { navController.navigate(Routes.user("alice")) }
        waitForText("Spoils the end")
        // No Report button on the cards of a list (#34): the entry is reported from its screen.
        composeRule.onNodeWithTag("report-s1").assertDoesNotExist()
        composeRule.onNodeWithText("Spoils the end", useUnmergedTree = true).performClick()
        waitForRoute(Routes.SHARED_ENTRY)
        waitForTag("report-entry")
        composeRule.onNodeWithTag("report-entry").performClick()
        waitForText("Report this note")
        composeRule.onNodeWithTag("reason-spoiler").performClick()
        composeRule.onNodeWithTag("report-send").performClick()
        composeRule.waitUntil(5_000) { "report:s1:spoiler" in env.api.calls }
        // Sent: back to the entry, then to the user page.
        waitForRoute(Routes.SHARED_ENTRY)
        composeRule.runOnIdle { navController.popBackStack() }
        waitForRoute(Routes.USER)

        composeRule.onNodeWithTag("report-user").performClick()
        waitForText("Report this account")
        composeRule.onNodeWithTag("report-comment").performTextInput("Ads everywhere")
        composeRule.onNodeWithTag("report-send").performClick()
        composeRule.waitUntil(5_000) { "report:alice:spam" in env.api.calls }
        assertEquals("Ads everywhere", env.api.reports.last().comment)
        assertEquals(null, env.api.reports.last().entryId)
    }

    @Test
    fun onlyOthersEntriesCanBeReportedFromTheirScreen() {
        start()
        env.api.sharedEntry("s1", "alice", dune, note = "Hers")
        env.container.tokens.pseudo = "reader"
        env.api.sharedEntry("s2", "reader", dune, note = "Mine")
        runBlocking { navController.navigate(Routes.work(dune)) }
        waitForText("Mine")
        composeRule.onNodeWithTag("report-s1").assertDoesNotExist()
        composeRule.onNodeWithText("Mine", useUnmergedTree = true).performClick()
        waitForRoute(Routes.SHARED_ENTRY)
        waitForTag("shared-note")
        composeRule.onNodeWithTag("report-entry").assertDoesNotExist()
        composeRule.runOnIdle { navController.popBackStack() }
        waitForRoute(Routes.WORK)
        composeRule.onNodeWithText("Hers", useUnmergedTree = true).performClick()
        waitForRoute(Routes.SHARED_ENTRY)
        waitForTag("report-entry")
    }

    @Test
    fun theDetailShowsMyReviewAndMySharedNote() {
        start()
        runBlocking {
            env.db.works().upsert(env.api.works.getValue(dune).toEntity())
            env.db.entries().upsert(
                EntryEntity(
                    "e1",
                    dune,
                    "book",
                    "2026-12-01",
                    review = "Only for me",
                    sharedNote = "For my followers",
                    syncState = "synced",
                    updatedAt = "x"
                )
            )
        }
        waitForText("Dune")
        composeRule.onNodeWithText("Dune").performClick()
        waitForTag("detail-review")
        composeRule.onNodeWithTag("detail-review").assertExists()
        waitForText("Only for me")
        waitForText("For my followers")
        waitForText("Review (only you)")
        waitForText("Shared note")
    }
}
