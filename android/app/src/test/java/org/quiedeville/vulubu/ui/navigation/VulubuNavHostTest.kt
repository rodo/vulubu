package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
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
import org.quiedeville.vulubu.core.api.LookupResult
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.FakeApi
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class VulubuNavHostTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private var scannedCode = "9782070612758"
    private val workId = "01940000-0000-7000-8000-000000000001"

    @After
    fun tearDown() = env.close()

    private fun start(loggedIn: Boolean) {
        env = TestEnv(loggedIn)
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(
                env.container,
                "0.1.0+1",
                navController,
                BarcodeScanner { _, onCode, _ ->
                    onCode(scannedCode)
                }
            )
        }
    }

    private fun route() = navController.currentDestination?.route

    private fun SemanticsNodeInteractionsProvider.waitForText(text: String) {
        try {
            composeRule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)
        } catch (e: Throwable) {
            System.err.println("DEBUG route=" + route() + " calls=" + env.api.calls)
            System.err.println(composeRule.onRoot(useUnmergedTree = true).printToString())
            throw e
        }
    }

    private fun waitForRoute(expected: String) {
        try {
            composeRule.waitUntil(5_000) { route() == expected }
        } catch (e: Throwable) {
            System.err.println("DEBUG route=" + route() + " calls=" + env.api.calls)
            System.err.println(composeRule.onRoot().printToString())
            throw e
        }
    }

    /** A search result, in the lazy list: scrolled to once the answer is there. */
    private fun waitForResult(text: String) {
        composeRule.waitUntil(5_000) { env.api.calls.any { it.startsWith("lookup:") } }
        composeRule.onNodeWithTag("search-results").performScrollToNode(hasText(text))
    }

    private fun waitForDescription(description: String) =
        composeRule.waitUntilAtLeastOneExists(hasContentDescription(description), 5_000)

    private fun seedEntry(id: String = "e1", rating: Int = 4) = runBlocking {
        env.db.works().upsert(env.api.addWork(workId).toEntity())
        env.db.entries().upsert(
            EntryEntity(
                id, workId, "book", "2026-12-01", ratingObjective = rating, ratingPersonal = 2,
                review = "Superbe", syncState = "synced", updatedAt = "x"
            )
        )
    }

    @Test
    fun loggedOutStartsOnLoginAndShowsServerErrors() {
        start(loggedIn = false)
        assertEquals(Routes.LOGIN, route())
        composeRule.onNodeWithText("Version 0.1.0+1").assertExists()
        composeRule.onNodeWithTag("submit").assertIsNotEnabled()
        composeRule.onNodeWithTag("email").performTextInput("reader@example.org")
        composeRule.onNodeWithTag("password").performTextInput("unverified")
        composeRule.onNodeWithTag("submit").performClick()
        composeRule.waitForText("Verify your e-mail address first.")
        composeRule.onNodeWithText("Send the verification link again").performClick()
        composeRule.waitForText("A new verification link has been sent.")
        assertTrue("resend" in env.api.calls)
    }

    @Test
    fun loginOpensMyEntriesAndStartsTheSync() {
        start(loggedIn = false)
        composeRule.onNodeWithTag("email").performTextInput("reader@example.org")
        composeRule.onNodeWithTag("password").performTextInput("good")
        composeRule.onNodeWithTag("submit").performClick()
        waitForRoute(Routes.ENTRIES)
        composeRule.waitForText("No entry yet")
        composeRule.waitUntil(5_000) { env.scheduler.periodic == 1 }
        assertEquals(1, env.scheduler.now)
        assertEquals("friends", env.tokens.defaultVisibility)
    }

    @Test
    fun registerAndForgottenPassword() {
        start(loggedIn = false)
        composeRule.onNodeWithText("Create an account").performClick()
        composeRule.onNodeWithTag("email").performTextInput("new@example.org")
        composeRule.onNodeWithTag("pseudo").performTextInput("taken")
        composeRule.onNodeWithTag("password").performTextInput("long enough password")
        composeRule.onNodeWithTag("submit").performClick()
        composeRule.waitForText("Already taken.")
        composeRule.onNodeWithText("Back to login").performClick()
        composeRule.onNodeWithText("Forgotten password?").performClick()
        assertEquals(Routes.FORGOT, route())
        composeRule.onNodeWithTag("email").performTextInput("new@example.org")
        composeRule.onNodeWithTag("submit").performClick()
        composeRule.waitForText("If an account uses this address")
    }

    @Test
    fun addABookFromTheSearchThenRateAndSave() {
        start(loggedIn = true)
        env.api.lookupResult =
            LookupResult(
                local = listOf(env.api.addWork(workId)),
                external = listOf(FakeApi.candidate("OL1"))
            )
        composeRule.onNodeWithTag("add-entry").performClick()
        composeRule.onNodeWithTag("type-book").performClick()
        composeRule.onNodeWithTag("query").performTextInput("dune")
        composeRule.onNodeWithTag("search").performClick()
        waitForResult("Candidate OL1")
        composeRule.onNodeWithTag("search-results").performScrollToNode(hasText("Dune"))
        composeRule.onNodeWithText("Dune").performClick()
        waitForRoute(Routes.NEW_ENTRY)

        waitForDescription("Objective rating: 4")
        // Only the work is needed: a new entry is "to read", without end date, not rated.
        composeRule.onNodeWithTag("save").assertIsEnabled()
        composeRule.onNodeWithTag("date").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Objective rating: 4").performClick()
        composeRule.onNodeWithContentDescription("Personal rating: 5").performClick()
        composeRule.onNodeWithTag("tags").performTextInput("SF, sf, Classique")
        composeRule.onNodeWithTag("save").assertIsEnabled().performClick()

        waitForRoute(Routes.ENTRY)
        val saved = runBlocking { env.db.entries().withState("pending") }.single()
        assertEquals(4, saved.ratingObjective)
        assertEquals(5, saved.ratingPersonal)
        assertEquals("planned", saved.status)
        assertNull(saved.finishedOn)
        // The account's default, read again at launch (issue #146 reads `me` then).
        assertEquals("friends", saved.visibility)
        assertEquals(listOf("Classique", "SF"), runBlocking { env.db.tags().labelsOf(saved.id) })
        assertTrue(env.scheduler.now >= 1)
        composeRule.onNodeWithContentDescription("Back").performClick()
        waitForRoute(Routes.ENTRIES)
        composeRule.waitForText("Dune")
    }

    @Test
    fun aFilmWatchedWithoutDateNorRatings() {
        start(loggedIn = true)
        val film = "01940000-0000-7000-8000-000000000009"
        runBlocking {
            env.db.works().upsert(env.api.addWork(film, type = "film", title = "Alien").toEntity())
        }
        runBlocking { navController.navigate(Routes.newEntry(film)) }
        waitForRoute(Routes.NEW_ENTRY)
        composeRule.waitUntilAtLeastOneExists(hasText("To watch"), 5_000)
        composeRule.onNodeWithText("Watched").performClick()
        composeRule.onNodeWithTag("date").assertExists()
        composeRule.waitForText("End date (optional)")
        composeRule.onNodeWithTag("save").assertIsEnabled().performClick()
        waitForRoute(Routes.ENTRY)
        val saved = runBlocking { env.db.entries().withState("pending") }.single()
        assertEquals("finished", saved.status)
        assertNull(saved.finishedOn)
        assertNull(saved.ratingObjective)
        assertNull(saved.ratingPersonal)
        composeRule.waitForText("Not rated")
    }

    @Test
    fun anExternalResultIsCreatedByTheServer() {
        start(loggedIn = true)
        env.api.lookupResult = LookupResult(external = listOf(FakeApi.candidate("OL9")))
        navigateToBookSearch()
        composeRule.onNodeWithTag("query").performTextInput("x")
        composeRule.onNodeWithTag("search").performClick()
        waitForResult("Candidate OL9")
        composeRule.onNodeWithText("Candidate OL9").performClick()
        waitForRoute(Routes.NEW_ENTRY)
        assertTrue("createExternal:OL9" in env.api.calls)
        composeRule.waitForText("Created OL9")
    }

    @Test
    fun scanningABookLooksItsIsbnUp() {
        start(loggedIn = true)
        navigateToBookSearch()
        composeRule.onNodeWithTag("scan").performClick()
        composeRule.waitUntil(5_000) {
            env.api.calls.any { it.startsWith("lookup:book::9782070612758") }
        }

        scannedCode = "3017620422003" // not a book
        composeRule.onNodeWithTag("scan").performClick()
        composeRule.waitForText("This barcode is not a book's.")

        composeRule.onNodeWithTag("isbn").performTextInput("2070612758")
        composeRule.onNodeWithContentDescription("Search by ISBN").performClick()
        composeRule.waitForText("Invalid ISBN")
    }

    @Test
    fun aSeriesTypedByHandWithItsSeasons() {
        start(loggedIn = true)
        composeRule.onNodeWithTag("add-entry").performClick()
        composeRule.onNodeWithTag("type-series").performClick()
        composeRule.onNodeWithTag("search-results").performScrollToNode(hasTestTag("manual"))
        composeRule.onNodeWithTag("manual").performClick()
        composeRule.onNodeWithTag("manual-title").performTextInput("Ma série")
        composeRule.onNodeWithText("Number of seasons").performTextInput("3")
        composeRule.onNodeWithTag("manual-save").performClick()
        waitForRoute(Routes.NEW_ENTRY)
        waitForDescription("Objective rating: 3")
        composeRule.onNodeWithContentDescription("Objective rating: 3").performClick()
        composeRule.onNodeWithContentDescription("Personal rating: 3").performClick()
        composeRule.onNodeWithTag("seasons").performTextInput("1-4")
        composeRule.waitForText("Invalid seasons")
        composeRule.onNodeWithTag("save").assertIsNotEnabled()
        composeRule.onNodeWithTag("seasons").performTextClearance()
        composeRule.onNodeWithTag("seasons").performTextInput("1, 2")
        composeRule.onNodeWithTag("save").performClick()
        waitForRoute(Routes.ENTRY)
        val entry = runBlocking { env.db.entries().withState("pending") }.single()
        assertEquals("series", entry.workType)
        assertEquals(listOf(1, 2), entry.seasonsWatched)
        assertEquals("pending", runBlocking { env.db.works().get(entry.workId) }!!.syncState)
    }

    @Test
    fun editAndDeleteAnEntry() {
        start(loggedIn = true)
        seedEntry()
        composeRule.waitForText("Dune")
        composeRule.onNodeWithText("Dune").performClick()
        waitForRoute(Routes.ENTRY)
        composeRule.waitForText("Superbe")
        composeRule.onNodeWithTag("edit").performClick()
        waitForRoute(Routes.EDIT_ENTRY)
        waitForDescription("Objective rating: 1")
        composeRule.onNodeWithContentDescription("Objective rating: 1").performClick()
        composeRule.onNodeWithTag("save").performClick()
        waitForRoute(Routes.ENTRY)
        composeRule.waitUntil(5_000) {
            runBlocking { env.db.entries().get("e1") }?.ratingObjective ==
                1
        }
        assertEquals("pending", runBlocking { env.db.entries().get("e1") }!!.syncState)

        composeRule.onNodeWithTag("delete").performClick()
        composeRule.onNodeWithTag("confirm-delete").performClick()
        waitForRoute(Routes.ENTRIES)
        assertEquals("deleting", runBlocking { env.db.entries().get("e1") }!!.syncState)
        composeRule.waitForText("No entry yet")
    }

    @Test
    fun typeButtonsAndLogout() {
        start(loggedIn = true)
        seedEntry()
        composeRule.waitForText("Dune")
        // Issue #96: a long press keeps films alone.
        composeRule.onNodeWithTag("toggle-film").performTouchInput { longClick() }
        composeRule.waitForText("No entry matches these filters.")
        composeRule.onNodeWithContentDescription("More").assertDoesNotExist()
        composeRule.onNodeWithTag("nav-profile").performClick()
        waitForRoute(Routes.PROFILE)
        composeRule.onNodeWithTag("logout").performScrollTo().performClick()
        waitForRoute(Routes.LOGIN)
        assertTrue("logout" in env.api.calls)
        assertEquals(1, env.scheduler.cancelled)
        composeRule.waitUntil(5_000) { runBlocking { env.db.entries().get("e1") } == null }
        assertNull(env.tokens.refresh)
    }

    private fun navigateToBookSearch() {
        composeRule.onNodeWithTag("add-entry").performClick()
        composeRule.onNodeWithTag("type-book").performClick()
    }
}
