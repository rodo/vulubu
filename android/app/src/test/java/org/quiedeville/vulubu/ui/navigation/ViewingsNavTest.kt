package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import org.quiedeville.vulubu.core.api.AuthorDto
import org.quiedeville.vulubu.core.api.ViewingDto
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** Issue #139: viewings on the work page and from the entry form. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class ViewingsNavTest {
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
        env.api.addPerson("alice")
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.3.0+3", navController, BarcodeScanner { _, _, _ -> })
        }
    }

    private fun waitForText(text: String) =
        composeRule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    private fun viewings(state: String) = runBlocking { env.db.viewings().withState(state) }

    @Test
    fun theWorkPageShowsLatestViewingsAndAddsMine() {
        start()
        env.api.viewings["v1"] =
            ViewingDto("v1", AuthorDto("alice"), "netflix", "2026-11-20T10:00:00Z", isFriend = true)
        env.api.viewingWorks["v1"] = alien
        runBlocking { navController.navigate(Routes.work(alien)) }
        waitForText("alice · Netflix")
        composeRule.onNodeWithTag("viewing-add").performScrollTo().performClick()
        composeRule.onNodeWithTag("viewing-platform-mubi").performClick()
        composeRule.waitUntil(5_000) { viewings("pending").size == 1 }
        assertEquals("mubi", viewings("pending").single().platform)
        assertTrue(env.scheduler.now > 0)
        // Mine first, not sent yet; it can go.
        waitForText("You · MUBI")
        waitForText("Not sent yet")
        composeRule.onNodeWithTag("viewing-delete").performClick()
        composeRule.waitUntil(5_000) { viewings("pending").isEmpty() }
        composeRule.onNodeWithText("You · MUBI", substring = true).assertDoesNotExist()
    }

    @Test
    fun aBookHasNoViewings() {
        start()
        runBlocking { navController.navigate(Routes.work(dune)) }
        waitForTag("work-readers")
        composeRule.onNodeWithTag("viewings").assertDoesNotExist()
        assertTrue(env.api.calls.none { it.startsWith("viewings:") })
    }

    @Test
    fun theStreamingMediumOffersAPlatformThatAddsAViewing() {
        start()
        runBlocking { env.db.works().upsert(env.api.works.getValue(alien).toEntity()) }
        composeRule.runOnIdle { navController.navigate(Routes.newEntry(alien)) }
        waitForTag("save")
        composeRule.onNodeWithTag("platform-arte").assertDoesNotExist()
        composeRule.onNodeWithText("Streaming").performScrollTo().performClick()
        composeRule.onNodeWithTag("platform-arte").performScrollTo().performClick()
        // Another medium clears it; streaming again shows it empty.
        composeRule.onNodeWithText("TV").performScrollTo().performClick()
        composeRule.onNodeWithTag("platform-arte").assertDoesNotExist()
        composeRule.onNodeWithText("Streaming").performScrollTo().performClick()
        composeRule.onNodeWithTag("platform-arte").performScrollTo().performClick()
        composeRule.onNodeWithTag("save").performClick()
        composeRule.waitUntil(5_000) { viewings("pending").size == 1 }
        val viewing = viewings("pending").single()
        assertEquals(alien to "arte", viewing.workId to viewing.platform)
    }

    /** Issue #139: my entry shows the medium and my latest viewing, the pending one first. */
    @Test
    fun myEntryShowsMyLatestViewing() {
        start()
        runBlocking {
            env.db.works().upsert(env.api.works.getValue(alien).toEntity())
            env.db.entries().upsert(
                EntryEntity(
                    id = "e1",
                    workId = alien,
                    workType = "film",
                    status = "finished",
                    medium = "streaming",
                    latestViewing = "netflix",
                    syncState = "synced"
                )
            )
        }
        composeRule.runOnIdle { navController.navigate(Routes.entry("e1")) }
        waitForText("Streaming · Netflix")
        runBlocking { env.container.entries.addViewing(alien, StreamingPlatform.ARTE) }
        waitForText("Streaming · arte.tv")
    }

    /** Issue #139: someone's entry shows where they watched it. */
    @Test
    fun aSharedEntryShowsTheAuthorsLatestViewing() {
        start()
        val entry = env.api.sharedEntry("s1", "alice", alien)
        env.api.shared[env.api.shared.indexOf(entry)] =
            entry.copy(medium = "streaming", latestViewing = "canal_plus")
        composeRule.runOnIdle { navController.navigate(Routes.sharedEntry("s1")) }
        waitForText("Streaming · Canal+")
    }
}
