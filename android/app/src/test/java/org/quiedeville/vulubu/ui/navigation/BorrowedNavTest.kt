package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.data.local.BorrowedLoanEntity
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** Issue #170: the books my friends lent me, on my entry and in "Borrowed books". */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class BorrowedNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private val dune = "01940000-0000-7000-8000-000000000001"
    private val solaris = "01940000-0000-7000-8000-000000000002"

    @After
    fun tearDown() = env.close()

    private fun open(route: String, withEntry: Boolean = true) {
        env = TestEnv(loggedIn = true)
        env.api.addWork(dune)
        env.api.addWork(solaris, title = "Solaris")
        runBlocking {
            env.db.works().upsert(env.api.works.getValue(dune).toEntity())
            env.db.works().upsert(env.api.works.getValue(solaris).toEntity())
            if (withEntry) {
                env.db.entries().upsert(
                    EntryEntity("e1", dune, "book", syncState = "synced", updatedAt = "x")
                )
            }
            env.db.borrowed().replaceAll(
                listOf(
                    BorrowedLoanEntity("l1", dune, "ana", lentOn = "2026-12-01"),
                    BorrowedLoanEntity(
                        "l0",
                        solaris,
                        null,
                        lentOn = "2026-10-01",
                        returnedOn = "2026-10-20"
                    )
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
    fun myEntrySaysWhoLentMeTheBookWithoutGettingItBack() {
        open(Routes.entry("e1"))
        composeRule.waitUntilAtLeastOneExists(hasTestTag("borrowed-open"), 5_000)
        composeRule.onNodeWithText("Lent by ana", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("got-back").assertDoesNotExist()
    }

    @Test
    fun theListOpensMyEntryAndAddsABookIHaveNot() {
        open(Routes.LOANS)
        composeRule.waitUntilAtLeastOneExists(hasTestTag("borrowed-l1"), 5_000)
        composeRule.onNodeWithText("Borrowed now").assertIsDisplayed()
        composeRule.onNodeWithText("From a deleted account", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("borrowed-add-l1").assertDoesNotExist()
        composeRule.onNodeWithTag("borrowed-add-l0").performClick()
        composeRule.waitUntil(5_000) {
            runBlocking { countOf(solaris) == 1 }
        }
        composeRule.waitUntilDoesNotExist(hasTestTag("borrowed-add-l0"), 5_000)
        composeRule.onNodeWithTag("borrowed-l1").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("borrowed-open"), 5_000)
    }

    @Test
    fun aBookWithoutEntryOpensItsWork() {
        open(Routes.LOANS, withEntry = false)
        composeRule.waitUntilAtLeastOneExists(hasTestTag("borrowed-l1"), 5_000)
        composeRule.onNodeWithTag("borrowed-l1").performClick()
        composeRule.waitUntil(5_000) {
            navController.currentBackStackEntry?.destination?.route == Routes.WORK
        }
        assertEquals(dune, navController.currentBackStackEntry?.arguments?.getString("id"))
    }

    /** One profile button opens my loans on the "Borrowed" tab; the "Lent" tab is next to it. */
    @Test
    fun theProfileOpensTheLoansOnTheBorrowedTab() {
        open(Routes.PROFILE)
        composeRule.waitUntilAtLeastOneExists(hasTestTag("my-loans"), 5_000)
        composeRule.onNodeWithTag("my-loans").performScrollTo().performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("borrowed-l1"), 5_000)
        composeRule.onNodeWithText("Lent and borrowed books").assertIsDisplayed()
        composeRule.onNodeWithTag("loans-tab-lent").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("loans-empty"), 5_000)
        composeRule.onNodeWithTag("borrowed-l1").assertDoesNotExist()
    }

    private suspend fun countOf(workId: String) =
        env.db.entries().observeMine().first().count { it.workId == workId }
}
