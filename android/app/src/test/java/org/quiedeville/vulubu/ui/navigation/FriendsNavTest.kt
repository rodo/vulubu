package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** SOC-11 on Android (issue #122): the friend button, the requests received, my friends. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class FriendsNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController

    @After
    fun tearDown() = env.close()

    private fun start(setup: TestEnv.() -> Unit = {}) {
        env = TestEnv(loggedIn = true)
        env.api.addPerson("alice").addPerson("bob").addPerson("carol")
        env.setup()
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.3.0+3", navController, BarcodeScanner { _, _, _ -> })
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

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    private fun openUser(pseudo: String) {
        composeRule.runOnIdle { navController.navigate(Routes.user(pseudo)) }
        waitForTag("friend-button")
    }

    private fun friendButtonSays(label: String) = composeRule.waitUntil(5_000) {
        runCatching {
            composeRule.onNodeWithTag("friend-button").assertTextContains(label)
        }.isSuccess
    }

    @Test
    fun aRequestIsSentThenCancelled() {
        start()
        openUser("alice")
        friendButtonSays("Add as friend")
        composeRule.onNodeWithTag("friend-button").performClick()
        friendButtonSays("Request sent")
        assertTrue("alice" in env.api.sentFriendRequests)
        // A tap on "Request sent" cancels it.
        composeRule.onNodeWithTag("friend-button").performClick()
        friendButtonSays("Add as friend")
        assertTrue("cancel-friend:alice" in env.api.calls)
        assertTrue("unfriend:alice" !in env.api.calls)
    }

    /** Review of #154: cancelling my request never ends a friendship accepted meanwhile. */
    @Test
    fun cancellingARequestAcceptedMeanwhileKeepsTheFriendship() {
        start { api.sentFriendRequests += "alice" }
        openUser("alice")
        friendButtonSays("Request sent")
        env.api.becomeFriends("alice") // she accepted after my page was read
        composeRule.onNodeWithTag("friend-button").performClick()
        friendButtonSays("Friends")
        assertTrue("alice" in env.api.myFriends)
        assertTrue("unfriend:alice" !in env.api.calls)
    }

    @Test
    fun aNewRequestTooSoonAfterADeclineSaysWhy() {
        start { api.declinedRecently += "bob" }
        openUser("bob")
        composeRule.onNodeWithTag("friend-button").performClick()
        waitForText("You cannot send a new friend request to this account yet.")
        friendButtonSays("Add as friend")
    }

    @Test
    fun endingAFriendshipAsksFirstAndKeepsTheFollows() {
        start {
            api.myFriends += "carol"
            api.following += "carol"
        }
        openUser("carol")
        friendButtonSays("Friends")
        composeRule.onNodeWithTag("friend-button").performClick()
        waitForText("End the friendship?")
        composeRule.onNodeWithTag("confirm-unfriend").performClick()
        friendButtonSays("Add as friend")
        assertTrue("carol" !in env.api.myFriends)
        assertTrue("carol" in env.api.following)
    }

    @Test
    fun requestsReceivedHaveABadgeAndAreAnsweredFromMyProfile() {
        start {
            api.friendRequest(1, "alice")
            api.friendRequest(2, "bob")
            api.friendRequest(3, "carol")
        }
        composeRule.onNodeWithTag("nav-profile").performClick()
        // The badge (Profile tab and requests icon), refreshed when the profile opens.
        composeRule.waitUntil(5_000) { env.container.social.pendingFriendRequests.value == 3 }
        waitForText("3")
        composeRule.onNodeWithTag("open-friend-requests").performClick()
        waitForTag("friend-request-1")
        composeRule.onNodeWithTag("accept-friend-1").performClick()
        composeRule.waitUntil(5_000) { "alice" in env.api.myFriends }
        composeRule.onNodeWithTag("decline-friend-2").performClick()
        composeRule.waitUntil(5_000) { "decline-friend:2" in env.api.calls }
        composeRule.onNodeWithTag("friend-menu-carol").performClick()
        composeRule.onNodeWithTag("block-carol").performClick()
        composeRule.waitUntil(5_000) { "carol" in env.api.blocked }
        waitForText("No friend request.")
        assertEquals(0, env.container.social.pendingFriendRequests.value)
        // Back on my profile: one friend, whose list opens her page.
        composeRule.runOnIdle { navController.popBackStack() }
        waitForText("1 friend")
        composeRule.onNodeWithTag("my-friends").performScrollTo().performClick()
        waitForText("alice")
        composeRule.onNodeWithText("alice").performClick()
        waitForTag("friend-button")
        friendButtonSays("Friends")
    }

    @Test
    fun withoutRequestsTheScreenSaysSo() {
        start()
        composeRule.onNodeWithTag("nav-profile").performClick()
        composeRule.onNodeWithTag("open-friend-requests").performClick()
        waitForText("No friend request.")
    }

    /** Review of #152: what I do on a sender's page shows on the requests screen and badge. */
    @Test
    fun acceptingFromTheSendersPageUpdatesTheBadgeAndTheRequestsScreen() {
        start {
            api.friendRequest(1, "alice")
            api.friendRequest(2, "bob")
        }
        composeRule.onNodeWithTag("nav-profile").performClick()
        composeRule.waitUntil(5_000) { env.container.social.pendingFriendRequests.value == 2 }
        composeRule.onNodeWithTag("open-friend-requests").performClick()
        waitForTag("friend-request-1")
        composeRule.onNodeWithText("alice").performClick()
        waitForTag("friend-button")
        friendButtonSays("Accept as friend")
        composeRule.onNodeWithTag("friend-button").performClick()
        friendButtonSays("Friends")
        composeRule.waitUntil(5_000) { env.container.social.pendingFriendRequests.value == 1 }
        // Back on the requests: alice's is gone, read again from the server.
        composeRule.runOnIdle { navController.popBackStack() }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("friend-request-1")).fetchSemanticsNodes()
                .isEmpty()
        }
        waitForTag("friend-request-2")
    }

    @Test
    fun aRequestAnsweredMeanwhileDisappearsWithoutAnError() {
        start { api.friendRequest(1, "alice") }
        composeRule.onNodeWithTag("nav-profile").performClick()
        composeRule.onNodeWithTag("open-friend-requests").performClick()
        waitForTag("friend-request-1")
        env.api.friendRequests.clear() // answered elsewhere: the server says 404
        composeRule.onNodeWithTag("accept-friend-1").performClick()
        waitForText("No friend request.")
        composeRule.onNodeWithText("Not found.", substring = true).assertDoesNotExist()
    }

    @Test
    fun endingAFriendshipFromMyFriendsListUpdatesTheListAndMyCount() {
        start { api.myFriends += listOf("alice", "bob") }
        composeRule.onNodeWithTag("nav-profile").performClick()
        waitForText("2 friends")
        composeRule.onNodeWithTag("my-friends").performScrollTo().performClick()
        waitForText("alice")
        composeRule.onNodeWithText("alice").performClick()
        friendButtonSays("Friends")
        composeRule.onNodeWithTag("friend-button").performClick()
        composeRule.onNodeWithTag("confirm-unfriend").performClick()
        friendButtonSays("Add as friend")
        composeRule.runOnIdle { navController.popBackStack() }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasText("alice")).fetchSemanticsNodes().isEmpty()
        }
        waitForText("bob")
        composeRule.runOnIdle { navController.popBackStack() }
        waitForText("1 friend")
    }

    @Test
    fun myFriendCountFollowsAFriendshipMadeFromTheFeed() {
        start { api.friendRequest(1, "bob") }
        composeRule.onNodeWithTag("nav-profile").performClick()
        waitForText("0 friends")
        // Another tab, then bob's page: the profile was not left for one of its lists.
        composeRule.onNodeWithTag("nav-feed").performClick()
        openUser("bob")
        composeRule.onNodeWithTag("friend-button").performClick()
        friendButtonSays("Friends")
        composeRule.runOnIdle { navController.popBackStack() }
        composeRule.onNodeWithTag("nav-profile").performClick()
        waitForText("1 friend")
    }
}
