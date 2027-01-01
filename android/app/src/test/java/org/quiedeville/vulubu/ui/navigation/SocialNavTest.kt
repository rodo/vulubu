package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.api.WorkStatsDto
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** Feed, people, user and work pages, profile settings (lot 3). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class SocialNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private val dune = "01940000-0000-7000-8000-000000000001"
    private val alien = "01940000-0000-7000-8000-000000000002"

    @After
    fun tearDown() = env.close()

    private fun start() {
        env = TestEnv(loggedIn = true)
        env.api.addWork(dune)
        env.api.addWork(alien, type = "film", title = "Alien", people = listOf("Ridley Scott"))
        env.api.addPerson("alice", "Reads at night").addPerson("alix").addPerson("bob")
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

    @Test
    fun theFeedShowsWhatFollowedPeopleShareAndFiltersByType() {
        start()
        env.api.following += "alice"
        env.api.myFriends += "alice" // her "friends" entries too (SOC-11)
        env.api.sharedEntry("s1", "alice", dune, note = "A desert classic")
        env.api.sharedEntry("s2", "alice", alien, visibility = "friends", note = "Still scary")
        env.api.sharedEntry("s3", "bob", dune, note = "Not followed")
        composeRule.onNodeWithTag("nav-feed").performClick()
        waitForRoute(Routes.FEED)
        waitForText("A desert classic")
        waitForText("Still scary")
        composeRule.onNodeWithText("Not followed").assertDoesNotExist()
        composeRule.onNodeWithText("Films").performClick()
        composeRule.waitUntil(5_000) { "feed:film:" in env.api.calls }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTextCount("A desert classic") == 0
        }
        waitForText("Still scary")
    }

    @Test
    fun anEmptyFeedLeadsToThePeopleSearchAndFollowing() {
        start()
        composeRule.onNodeWithTag("nav-feed").performClick()
        waitForText("Follow people")
        composeRule.onNodeWithTag("search-people").performClick()
        waitForRoute(Routes.PEOPLE)
        composeRule.onNodeWithTag("people-query").performTextInput("al")
        composeRule.onNodeWithTag("people-search").performClick()
        waitForText("alix")
        waitForText("Reads at night")
        composeRule.onNodeWithTag("follow-alice").performClick()
        composeRule.waitUntil(5_000) { "follow:alice" in env.api.calls }
        assertTrue("alice" in env.api.following)
        composeRule.onNodeWithText("Following").assertExists()
    }

    @Test
    fun followingIsNotEnoughButAFriendshipRevealsTheirFriendsEntries() {
        start()
        env.api.sharedEntry("s1", "alice", dune, note = "Public review")
        env.api.sharedEntry(
            "s2",
            "alice",
            alien,
            visibility = "friends",
            note = "For my friends"
        )
        env.api.friendRequest(7, "alice")
        runBlocking { navController.navigate(Routes.user("alice")) }
        waitForText("Public review")
        composeRule.onNodeWithText("For my friends").assertDoesNotExist()
        composeRule.onNodeWithTag("follow-button").performClick()
        composeRule.waitUntil(5_000) { "follow:alice" in env.api.calls }
        waitForText("1 follower")
        // Decision 34: following only shows public entries.
        composeRule.onNodeWithText("For my friends").assertDoesNotExist()
        // She asked first: my button accepts her request (SOC-11).
        composeRule.onNodeWithTag("friend-button").assertTextContains("Accept as friend")
        composeRule.onNodeWithTag("friend-button").performClick()
        composeRule.waitUntil(5_000) { "friend:alice" in env.api.calls }
        waitForText("For my friends")
        composeRule.onNodeWithTag("friend-button").assertTextContains("Friends")
        // A work of the list opens its page.
        composeRule.onAllNodes(hasText("Alien")).onLast().performClick()
        waitForRoute(Routes.WORK)
    }

    @Test
    fun theWorkPageShowsAveragesAndReviewsFromMyEntry() {
        start()
        env.api.works[dune] = env.api.works.getValue(dune).copy(
            stats = WorkStatsDto(
                entryCount = 3,
                ratingObjectiveAvg = 4.333,
                ratingPersonalAvg = 3.0
            )
        )
        env.api.sharedEntry("s1", "alice", dune, note = "A desert classic")
        env.api.sharedEntry("s2", "bob", dune, visibility = "friends", note = "Hidden")
        runBlocking {
            env.db.works().upsert(env.api.works.getValue(dune).toEntity())
            env.db.entries().upsert(
                EntryEntity(
                    "e1",
                    dune,
                    "book",
                    "2026-12-01",
                    ratingObjective = 4,
                    ratingPersonal = 2,
                    syncState = "synced",
                    updatedAt = "x"
                )
            )
        }
        waitForText("Dune")
        composeRule.onNodeWithText("Dune").performClick()
        waitForRoute(Routes.ENTRY)
        composeRule.onNodeWithTag("work-page").performClick()
        waitForRoute(Routes.WORK)
        waitForText("Objective rating: 4.3 / 5")
        waitForText("Personal rating: 3.0 / 5")
        waitForText("3 shared entries")
        waitForText("A desert classic")
        composeRule.onNodeWithText("Hidden").assertDoesNotExist()
        composeRule.onNodeWithTag("author-alice").performClick()
        waitForRoute(Routes.USER)
    }

    private fun pendingEntries() = runBlocking { env.db.entries().withState("pending") }

    @Test
    fun theWorkPageAddsTheWorkToMyListInOneTap() {
        start()
        env.tokens.defaultVisibility = "friends"
        env.api.sharedEntry("s1", "alice", dune, note = "A desert classic")
        runBlocking { navController.navigate(Routes.work(dune)) }
        waitForTag("work-add-planned")
        val syncs = env.scheduler.now
        composeRule.onNodeWithTag("work-add-planned").performClick()
        composeRule.waitUntil(5_000) { pendingEntries().size == 1 }
        val entry = pendingEntries().single()
        assertEquals(dune, entry.workId)
        assertEquals("planned", entry.status)
        // No form: no end date (decision 16), my default visibility.
        assertNull(entry.finishedOn)
        assertEquals("friends", entry.visibility)
        assertTrue(env.scheduler.now > syncs)
        // The buttons give way to my status, also on the review of the same work.
        waitForText("In your list: To read")
        composeRule.onNodeWithTag("work-add-finished").assertDoesNotExist()
        composeRule.onNodeWithTag("quick-add-s1").assertDoesNotExist()
        // The snackbar offers to complete the entry.
        waitForText("Added to your list: To read")
        composeRule.onNodeWithText("Edit").performClick()
        waitForRoute(Routes.EDIT_ENTRY)
    }

    @Test
    fun aFeedCardAddsTheWorkAsWatchedThenLeadsToMyEntry() {
        start()
        env.api.following += "alice"
        env.api.sharedEntry("s1", "alice", alien, note = "Still scary")
        composeRule.onNodeWithTag("nav-feed").performClick()
        waitForTag("quick-add-s1")
        // The arrow of the split button opens the other choice.
        composeRule.onNodeWithTag("quick-add-more-s1").performClick()
        composeRule.onNodeWithTag("quick-add-finished").performClick()
        composeRule.waitUntil(5_000) { pendingEntries().size == 1 }
        val entry = pendingEntries().single()
        assertEquals("finished", entry.status)
        assertEquals("film", entry.workType)
        assertNull(entry.finishedOn)
        // The account's default, read again at launch (issue #146 reads `me` then).
        assertEquals("friends", entry.visibility)
        // The work is copied into Room so that my entry can show it offline.
        assertEquals("Alien", runBlocking { env.db.works().get(alien) }?.title)
        waitForTag("my-entry-s1")
        composeRule.onNodeWithTag("my-entry-s1").assert(hasText("In your list: Watched"))
        composeRule.onNodeWithTag("my-entry-s1").performClick()
        waitForRoute(Routes.ENTRY)
    }

    @Test
    fun aCardOpensTheEntryScreenWithItsAuthorWorkAndQuickAdd() {
        start()
        env.api.following += "alice"
        env.api.sharedEntry("s1", "alice", alien, note = "Still scary")
        composeRule.onNodeWithTag("nav-feed").performClick()
        waitForText("Still scary")
        composeRule.onNodeWithText("Still scary", useUnmergedTree = true).performClick()
        waitForRoute(Routes.SHARED_ENTRY)
        waitForTag("shared-note")
        assertTrue("shared-entry:s1" in env.api.calls)
        waitForText("Ridley Scott")
        // SOC-9 also works from here.
        composeRule.onNodeWithTag("work-add-planned").performClick()
        composeRule.waitUntil(5_000) { pendingEntries().size == 1 }
        waitForText("In your list: To watch")
        composeRule.onNodeWithTag("shared-work").performClick()
        waitForRoute(Routes.WORK)
        composeRule.runOnIdle { navController.popBackStack() }
        waitForRoute(Routes.SHARED_ENTRY)
        composeRule.onNodeWithTag("author-alice").performClick()
        waitForRoute(Routes.USER)
    }

    @Test
    fun anEntryThatIsNoLongerVisibleShowsAnError() {
        start()
        runBlocking { navController.navigate(Routes.sharedEntry("gone")) }
        waitForText("Not found.")
        waitForText("Retry")
    }

    @Test
    fun theMainPartOfTheCardSplitButtonAddsToWatchInOneTap() {
        start()
        env.api.following += "alice"
        env.api.sharedEntry("s1", "alice", alien, note = "Still scary")
        composeRule.onNodeWithTag("nav-feed").performClick()
        waitForTag("quick-add-s1")
        composeRule.onNodeWithTag("quick-add-s1").assert(hasText("To watch"))
        composeRule.onNodeWithTag("quick-add-s1").performClick()
        composeRule.waitUntil(5_000) { pendingEntries().size == 1 }
        assertEquals("planned", pendingEntries().single().status)
        waitForTag("my-entry-s1")
        composeRule.onNodeWithTag("my-entry-s1").assert(hasText("In your list: To watch"))
    }

    @Test
    fun profileSettingsAndAttributions() {
        start()
        env.api.followers += "bob"
        composeRule.onNodeWithTag("nav-profile").performClick()
        waitForRoute(Routes.PROFILE)
        waitForText("reader")
        // The counts are on the buttons, not repeated in the header (#30).
        composeRule.onNodeWithTag("my-followers").assert(hasText("1 follower"))
        composeRule.onNodeWithTag("my-following").assert(hasText("0 following"))
        composeRule.onNodeWithTag("follow-counts").assertDoesNotExist()
        composeRule.onNodeWithTag("default-public").performClick()
        composeRule.waitUntil(5_000) { "patch-me" in env.api.calls }
        composeRule.waitUntil(5_000) { env.tokens.defaultVisibility == "public" }
        composeRule.onRoot().performScrollToNodeIfAny("about-version")
        waitForText("not endorsed or certified by TMDB")
        waitForText("CC BY-SA")
        waitForText("Version 0.3.0+3")
        composeRule.onNodeWithTag("my-followers").performScrollTo().performClick()
        waitForRoute(Routes.PEOPLE)
        waitForText("bob")
    }

    @Test
    fun theProfileCountsAreRefreshedAfterUnfollowingFromTheList() {
        start()
        env.api.following += "alice"
        composeRule.onNodeWithTag("nav-profile").performClick()
        waitForRoute(Routes.PROFILE)
        composeRule.waitUntil(5_000) { countOn("my-following") == "1 following" }
        composeRule.onNodeWithTag("my-following").performClick()
        waitForRoute(Routes.PEOPLE)
        waitForText("alice")
        composeRule.onNodeWithTag("follow-alice").performClick()
        composeRule.waitUntil(5_000) { "unfollow:alice" in env.api.calls }
        composeRule.runOnIdle { navController.popBackStack() }
        waitForRoute(Routes.PROFILE)
        composeRule.waitUntil(5_000) { countOn("my-following") == "0 following" }
    }

    private fun countOn(tag: String): String? = runCatching {
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString()
    }.getOrNull()

    @Test
    fun deletingTheAccountAsksThePasswordThenLogsOut() {
        start()
        runBlocking {
            env.db.works().upsert(env.api.works.getValue(dune).toEntity())
            env.db.entries().upsert(
                EntryEntity(
                    "e1",
                    dune,
                    "book",
                    "2026-12-01",
                    ratingObjective = 4,
                    ratingPersonal = 2,
                    syncState = "synced",
                    updatedAt = "x"
                )
            )
        }
        composeRule.onNodeWithTag("nav-profile").performClick()
        waitForTag("delete-account")
        composeRule.onNodeWithTag("delete-account").performScrollTo().performClick()
        composeRule.onNodeWithTag("delete-password").performTextInput("wrong")
        composeRule.onNodeWithTag("delete-confirm").performScrollTo().performClick()
        waitForText("Wrong password.")
        assertEquals(Routes.PROFILE, route())
        composeRule.onNodeWithTag("delete-password").performTextClearance()
        composeRule.onNodeWithTag("delete-password").performTextInput("good")
        composeRule.onNodeWithTag("delete-confirm").performScrollTo().performClick()
        waitForRoute(Routes.LOGIN)
        assertNull(env.tokens.refresh)
        composeRule.waitUntil(5_000) { runBlocking { env.db.entries().get("e1") } == null }
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(
        text: String
    ) = onAllNodes(hasText(text)).fetchSemanticsNodes().size

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performScrollToNodeIfAny(
        tag: String
    ) {
        try {
            performScrollToNode(hasTestTag(tag))
        } catch (_: AssertionError) {
            // Not scrollable, or already visible.
        }
    }
}
