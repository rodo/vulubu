package org.quiedeville.vulubu.ui.navigation

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Issue #42: buy a book from an independent bookshop. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class BookshopNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private lateinit var context: Context
    private val book = "01940000-0000-7000-8000-000000000001"
    private val bookWithoutIsbn = "01940000-0000-7000-8000-000000000002"
    private val oldBook = "01940000-0000-7000-8000-000000000003"
    private val film = "01940000-0000-7000-8000-000000000004"

    @After
    fun tearDown() = env.close()

    private fun start() {
        env = TestEnv(loggedIn = true)
        env.api.works[book] = WorkDto(
            id = book,
            type = "book",
            title = "Les Années",
            details = buildJsonObject { put("isbn13", "9782073161505") }
        )
        env.api.works[oldBook] = WorkDto(
            id = oldBook,
            type = "book",
            title = "La Peste",
            details = buildJsonObject { put("isbn10", "207036822X") }
        )
        env.api.addWork(bookWithoutIsbn, title = "Zine")
        env.api.addWork(film, type = "film", title = "Alien")
        composeRule.setContent {
            context = LocalContext.current
            navController = TestNavHostController(context).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.3.0+3", navController, BarcodeScanner { _, _, _ -> })
        }
    }

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    private fun openedUrl(): String? =
        shadowOf(context as Activity).nextStartedActivity?.data?.toString()

    private fun myEntry(workId: String) = runBlocking {
        env.db.works().upsert(env.api.works.getValue(workId).toEntity())
        env.db.entries().upsert(
            EntryEntity(
                "e1",
                workId,
                env.api.works.getValue(workId).type,
                null,
                syncState = "synced",
                updatedAt = "x"
            )
        )
    }

    @Test
    fun myBookEntryShowsTheLinksAboveRecommend() {
        start()
        myEntry(book)
        runBlocking { navController.navigate(Routes.entry("e1")) }
        waitForTag("bookshop-0")
        composeRule.waitUntilAtLeastOneExists(hasText("Buy from an independent bookshop"), 5_000)
        val links = composeRule.onNodeWithTag("bookshops").fetchSemanticsNode().boundsInRoot
        val recommend = composeRule.onNodeWithTag("recommend").fetchSemanticsNode().boundsInRoot
        assert(links.bottom <= recommend.top) {
            "links $links should be above recommend $recommend"
        }
        composeRule.onNodeWithTag("bookshop-0").performClick()
        composeRule.runOnIdle {
            val intent = shadowOf(context as Activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(
                "https://www.librairiesindependantes.com/product/9782073161505/",
                intent.data.toString()
            )
        }
        composeRule.onNodeWithTag("bookshop-1").performClick()
        composeRule.runOnIdle {
            assertEquals("https://www.placedeslibraires.fr/livre/9782073161505", openedUrl())
        }
    }

    @Test
    fun theWorkPageAndTheIsbn10() {
        start()
        runBlocking { navController.navigate(Routes.work(oldBook)) }
        waitForTag("bookshop-1")
        composeRule.onNodeWithTag("bookshop-1").performClick()
        composeRule.runOnIdle {
            assertEquals("https://www.placedeslibraires.fr/livre/9782070368228", openedUrl())
        }
    }

    @Test
    fun theSharedEntryScreen() {
        start()
        env.api.sharedEntry("s1", "alice", book)
        runBlocking { navController.navigate(Routes.sharedEntry("s1")) }
        waitForTag("bookshop-0")
    }

    @Test
    fun noLinkForAFilmOrABookWithoutIsbn() {
        start()
        runBlocking { navController.navigate(Routes.work(film)) }
        composeRule.waitUntilAtLeastOneExists(hasText("Alien"), 5_000)
        waitForTag("work-add-planned")
        composeRule.onNodeWithTag("bookshops").assertDoesNotExist()
        runBlocking { navController.navigate(Routes.work(bookWithoutIsbn)) }
        composeRule.waitUntilAtLeastOneExists(hasText("Zine"), 5_000)
        waitForTag("work-add-planned")
        composeRule.onNodeWithTag("bookshops").assertDoesNotExist()
    }
}
