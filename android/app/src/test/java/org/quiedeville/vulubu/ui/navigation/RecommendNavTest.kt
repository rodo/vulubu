package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.api.RecommendRequest
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** SOC-10: recommend a work to mutual follows; the inbox of the recipient. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class RecommendNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private val dune = "01940000-0000-7000-8000-000000000001"
    private val alien = "01940000-0000-7000-8000-000000000002"

    @After
    fun tearDown() = env.close()

    private fun start(setup: TestEnv.() -> Unit = {}) {
        env = TestEnv(loggedIn = true)
        env.api.addWork(dune)
        env.api.addWork(alien, type = "film", title = "Alien", people = listOf("Ridley Scott"))
        env.api.addPerson("alice").addPerson("bob").addPerson("carol")
        env.setup()
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.3.0+3", navController, BarcodeScanner { _, _, _ -> })
        }
    }

    private fun route() = navController.currentDestination?.route

    private fun waitForText(text: String) {
        try {
            composeRule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)
        } catch (e: Throwable) {
            System.err.println("DEBUG route=" + route() + " calls=" + env.api.calls)
            System.err.println(composeRule.onRoot(useUnmergedTree = true).printToString())
            throw e
        }
    }

    private fun waitForRoute(expected: String) = composeRule.waitUntil(5_000) {
        route() == expected
    }

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    private fun pendingEntries() = runBlocking { env.db.entries().withState("pending") }

    @Test
    fun theWorkPageRecommendsToFriendsOnly() {
        start {
            api.following += listOf("alice", "bob", "carol")
            api.followers += listOf("alice", "bob", "carol")
            api.myFriends += listOf("alice", "carol")
            api.pendingFromMe += "carol" to dune
        }
        runBlocking { navController.navigate(Routes.work(dune)) }
        waitForTag("recommend")
        composeRule.onNodeWithTag("recommend").performClick()
        waitForRoute(Routes.RECOMMEND)
        waitForText("Recommend “Dune”")
        waitForTag("friend-alice")
        assertTrue("friends:$dune" in env.api.calls)
        // Bob follows me both ways but is not a friend (SOC-11); carol already has it pending.
        composeRule.onNodeWithTag("friend-bob").assertDoesNotExist()
        composeRule.onNodeWithTag("friend-carol").assertIsNotEnabled()
        waitForText("Already recommended")
        composeRule.onNodeWithTag("recommend-send").assertIsNotEnabled()
        composeRule.onNodeWithTag("friend-alice").performClick()
        composeRule.onNodeWithTag("recommend-message").performTextInput("You will love it")
        composeRule.onNodeWithTag("recommend-send").performClick()
        composeRule.waitUntil(5_000) { env.api.recommended.isNotEmpty() }
        assertEquals(
            RecommendRequest(dune, listOf("alice"), "You will love it"),
            env.api.recommended.single()
        )
        waitForRoute(Routes.WORK)
    }

    @Test
    fun withoutFriendsTheScreenExplainsWhy() {
        start { api.following += "bob" }
        runBlocking { navController.navigate(Routes.work(dune)) }
        waitForTag("recommend")
        composeRule.onNodeWithTag("recommend").performClick()
        waitForTag("recommend-empty")
        composeRule.onNodeWithTag("recommend-send").assertDoesNotExist()
    }

    @Test
    fun theFeedShowsTheInboxWithItsBadge() {
        start {
            api.recommendation(1, "alice", dune, message = "A desert classic")
            api.recommendation(2, "bob", alien)
        }
        composeRule.onNodeWithTag("nav-feed").performClick()
        waitForRoute(Routes.FEED)
        // The badge, on the tab and on the inbox icon.
        try {
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodes(
                    hasText("2"),
                    useUnmergedTree = true
                ).fetchSemanticsNodes().size >=
                    2
            }
        } catch (e: Throwable) {
            System.err.println("DEBUG badge=" + env.container.social.pendingRecommendations.value)
            System.err.println(composeRule.onRoot(useUnmergedTree = true).printToString())
            throw e
        }
        composeRule.onNodeWithTag("open-inbox").performClick()
        waitForRoute(Routes.INBOX)
        waitForText("« A desert classic »")
        waitForText("Ridley Scott")
        composeRule.onNodeWithTag("recommendation-2-decline").performClick()
        composeRule.waitUntil(5_000) { "decline:2" in env.api.calls }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("recommendation-2")).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(1, env.container.social.pendingRecommendations.value)
    }

    @Test
    fun acceptOpensThePlannedEntryFormThenGoesBackToTheInbox() {
        start { api.recommendation(1, "alice", alien) }
        runBlocking { navController.navigate(Routes.INBOX) }
        waitForTag("recommendation-1-accept")
        composeRule.onNodeWithTag("recommendation-1-accept").performClick()
        waitForRoute(Routes.NEW_ENTRY)
        waitForText("Alien")
        composeRule.onNodeWithTag("save").performClick()
        waitForRoute(Routes.INBOX)
        val entry = pendingEntries().single()
        assertEquals(alien, entry.workId)
        assertEquals("planned", entry.status)
        // Accepted by the entry, when it syncs: no accept call, and hidden meanwhile.
        assertTrue(env.api.calls.none { it.startsWith("accept:") })
        waitForText("No recommendation for now")
        assertEquals(0, env.container.social.pendingRecommendations.value)
    }

    @Test
    fun aWorkAlreadyInMyListIsAcceptedWithoutASecondEntry() {
        start { api.recommendation(1, "alice", dune) }
        runBlocking { navController.navigate(Routes.work(dune)) }
        waitForTag("work-add-planned")
        composeRule.onNodeWithTag("work-add-planned").performClick()
        composeRule.waitUntil(5_000) { pendingEntries().size == 1 }
        runBlocking { navController.navigate(Routes.INBOX) }
        waitForTag("recommendation-1-ok")
        waitForText("In your list: To read")
        composeRule.onNodeWithTag("recommendation-1-accept").assertDoesNotExist()
        composeRule.onNodeWithTag("recommendation-1-ok").performClick()
        composeRule.waitUntil(5_000) { "accept:1" in env.api.calls }
        assertEquals(1, pendingEntries().size)
    }

    @Test
    fun theSenderCanBeReportedOrBlockedFromTheInbox() {
        start {
            api.recommendation(1, "alice", dune, message = "Rude words")
            api.recommendation(2, "bob", alien)
        }
        runBlocking { navController.navigate(Routes.INBOX) }
        waitForTag("recommendation-1-menu")
        composeRule.onNodeWithTag("recommendation-1-menu").performClick()
        composeRule.onNodeWithTag("recommendation-1-report").performClick()
        waitForRoute(Routes.REPORT)
        waitForText("Report this recommendation")
        composeRule.onNodeWithText("Send").performClick()
        composeRule.waitUntil(5_000) { env.api.reports.isNotEmpty() }
        assertEquals(1L, env.api.reports.single().recommendationId)
        waitForRoute(Routes.INBOX)
        waitForTag("recommendation-2-menu")
        composeRule.onNodeWithTag("recommendation-2-menu").performClick()
        composeRule.onNodeWithTag("recommendation-2-block").performClick()
        composeRule.waitUntil(5_000) { "block:bob" in env.api.calls }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("recommendation-2")).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun myEntry(workId: String, workSync: String = "synced") = runBlocking {
        env.db.works().upsert(env.api.works.getValue(workId).toEntity().copy(syncState = workSync))
        env.db.entries().upsert(
            EntryEntity("e1", workId, "book", "2026-12-01", syncState = "synced", updatedAt = "x")
        )
    }

    @Test
    fun myOwnEntryRecommendsItsWork() {
        start { api.myFriends += "alice" }
        myEntry(dune)
        runBlocking { navController.navigate(Routes.entry("e1")) }
        waitForTag("recommend")
        composeRule.onNodeWithTag("recommend").performClick()
        waitForRoute(Routes.RECOMMEND)
        waitForText("Recommend “Dune”")
        waitForTag("friend-alice")
        assertTrue("friends:$dune" in env.api.calls)
    }

    @Test
    fun aWorkTheServerDoesNotKnowYetCannotBeRecommended() {
        start()
        myEntry(dune, workSync = "pending")
        runBlocking { navController.navigate(Routes.entry("e1")) }
        waitForTag("edit")
        composeRule.onNodeWithTag("recommend").assertDoesNotExist()
    }
}
