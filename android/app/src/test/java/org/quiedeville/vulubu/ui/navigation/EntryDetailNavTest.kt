package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** The detail of one of my entries. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class EntryDetailNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private val dune = "01940000-0000-7000-8000-000000000001"

    @After
    fun tearDown() = env.close()

    private fun openEntry(finishedOn: String?) {
        env = TestEnv(loggedIn = true)
        env.api.addWork(dune)
        runBlocking {
            env.db.works().upsert(env.api.works.getValue(dune).toEntity())
            env.db.entries().upsert(
                EntryEntity(
                    "e1",
                    dune,
                    "book",
                    finishedOn,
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
        runBlocking { navController.navigate(Routes.entry("e1")) }
        composeRule.waitUntilAtLeastOneExists(hasTestTag("entry-status"), 5_000)
    }

    @Test
    fun aFinishedEntryWithoutEndDateShowsItsStatusAlone() {
        // The quick-add creates such entries (decision 16): no "Read · null".
        openEntry(finishedOn = null)
        composeRule.onNodeWithTag("entry-status").assertTextEquals("Read")
    }

    @Test
    fun theEndDateFollowsTheStatus() {
        openEntry(finishedOn = "2026-12-01")
        composeRule.onNodeWithTag("entry-status").assertTextEquals("Read · 2026-12-01")
    }
}
