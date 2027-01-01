package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.quiedeville.vulubu.ui.auth.GoogleSignIn
import org.quiedeville.vulubu.ui.auth.GoogleSignInUnavailable
import org.robolectric.annotation.Config

/** CPT-5: "Continue with Google", the pseudo of a new account, deletion without password. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class GoogleSignInNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController

    @After
    fun tearDown() = env.close()

    private fun start(google: GoogleSignIn?) {
        env = TestEnv(loggedIn = false)
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(
                env.container,
                "0.7.0+8",
                navController,
                BarcodeScanner { _, _, _ ->
                },
                google
            )
        }
    }

    private fun waitForText(text: String) =
        composeRule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    private fun waitForRoute(expected: String) =
        composeRule.waitUntil(5_000) { navController.currentDestination?.route == expected }

    @Test
    fun aNewGoogleAccountChoosesItsPseudoThenDeletesItWithIt() {
        start { "id-token" }
        composeRule.onNodeWithTag("google-sign-in").performClick()
        waitForText("Choose the pseudo")
        composeRule.onNodeWithTag("google-pseudo").performTextInput("taken")
        composeRule.onNodeWithTag("submit").performClick()
        waitForText("This pseudo is already taken.")
        composeRule.onNodeWithTag("google-pseudo").performTextClearance()
        composeRule.onNodeWithTag("google-pseudo").performTextInput("lea")
        composeRule.onNodeWithTag("submit").performClick()
        waitForRoute(Routes.ENTRIES)
        assertEquals(listOf(null, "taken", "lea"), env.api.googleCalls.map { it.pseudo })
        assertEquals("id-token", env.api.googleCalls.last().idToken)
        assertEquals("lea", env.tokens.pseudo)

        // No password: the deletion asks the pseudo.
        composeRule.onNodeWithTag("nav-profile").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("delete-account"), 5_000)
        composeRule.onNodeWithTag("delete-account").performScrollTo().performClick()
        waitForText("Type your pseudo to confirm")
        composeRule.onNodeWithTag("delete-password").performTextInput("LEA")
        composeRule.onNodeWithTag("delete-confirm").performScrollTo().performClick()
        waitForRoute(Routes.LOGIN)
        assertNull(env.tokens.refresh)
    }

    @Test
    fun aKnownGoogleAccountLogsInAtOnce() {
        start { "id-token" }
        env.api.googleAccounts["id-token"] = "lea"
        composeRule.onNodeWithTag("google-sign-in").performClick()
        waitForRoute(Routes.ENTRIES)
        assertEquals(listOf<String?>(null), env.api.googleCalls.map { it.pseudo })
    }

    @Test
    fun cancelledOrUnavailable() {
        var unavailable = false
        start { if (unavailable) throw GoogleSignInUnavailable() else null }
        composeRule.onNodeWithTag("google-sign-in").performClick()
        composeRule.waitForIdle()
        assertEquals(Routes.LOGIN, navController.currentDestination?.route)
        assertEquals(emptyList<Any>(), env.api.googleCalls)
        unavailable = true
        composeRule.onNodeWithTag("google-sign-in").performClick()
        waitForText("Google sign-in is not available")
    }

    @Test
    fun withoutClientIdThereIsNoGoogleButton() {
        start(null)
        composeRule.waitUntilAtLeastOneExists(hasTestTag("submit"), 5_000)
        composeRule.onNodeWithTag("google-sign-in").assertDoesNotExist()
    }
}
