package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** FIC-8 (issue #160): lend one of my books to a friend, get it back, see my lent books. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class LoanNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private val dune = "01940000-0000-7000-8000-000000000001"

    @After
    fun tearDown() = env.close()

    private fun open(type: String = "book", route: String = Routes.entry("e1")) {
        env = TestEnv(loggedIn = true)
        env.api.addWork(dune, type = type)
        env.api.myFriends += listOf("ana", "bob")
        runBlocking {
            env.db.works().upsert(env.api.works.getValue(dune).toEntity())
            env.db.entries().upsert(
                EntryEntity(
                    "e1",
                    dune,
                    type,
                    status = "finished",
                    syncState = "synced",
                    updatedAt = "x"
                )
            )
        }
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.3.0+3", navController, BarcodeScanner { _, _, _ -> })
        }
        runBlocking { navController.navigate(route) }
    }

    @Test
    fun lendToAFriendThenGetItBack() {
        open()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("lend"), 5_000)
        composeRule.onNodeWithTag("lend").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("lend-to-bob"), 5_000)
        composeRule.onNodeWithTag("lend-to-bob").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("loan-open"), 5_000)
        val loan = runBlocking { env.db.loans().ofEntry("e1").single() }
        assertEquals("bob", loan.borrowerPseudo)
        composeRule.onNodeWithTag("got-back").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("loan-past"), 5_000)
        composeRule.onNodeWithTag("lend").assertIsDisplayed()
        assertNotNull(runBlocking { env.db.loans().ofEntry("e1").single().returnedOn })
    }

    @Test
    fun onlyABookIsLent() {
        open(type = "film")
        composeRule.waitUntilAtLeastOneExists(hasTestTag("entry-status"), 5_000)
        composeRule.onNodeWithTag("lend").assertDoesNotExist()
    }

    @Test
    fun theLentBooksListOpensTheEntry() {
        open(route = Routes.LOANS)
        composeRule.waitUntilAtLeastOneExists(hasTestTag("loans-tab-lent"), 5_000)
        composeRule.onNodeWithTag("loans-tab-lent").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("loans-empty"), 5_000)
        runBlocking { env.container.entries.lend("e1", "ana", null) }
        val id = runBlocking { env.container.entries.observeLoans("e1").first().single().id }
        composeRule.waitUntilAtLeastOneExists(hasTestTag("lent-$id"), 5_000)
        composeRule.onNodeWithText("Lent now").assertIsDisplayed()
        composeRule.onNodeWithTag("lent-$id").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("loan-open"), 5_000)
    }
}
