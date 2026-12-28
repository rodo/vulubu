package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.api.AttributionDto
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** Issue #39: a book's publisher and collection. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class BookPublishingNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private val book = "01940000-0000-7000-8000-000000000001"

    @After
    fun tearDown() = env.close()

    private fun start() {
        env = TestEnv(loggedIn = true)
        env.api.works[book] = WorkDto(
            id = book,
            type = "book",
            title = "Les Années",
            details = buildJsonObject { put("publisher", "Gallimard") }
        )
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.3.0+3", navController, BarcodeScanner { _, _, _ -> })
        }
    }

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    private fun myEntry() = runBlocking {
        env.db.works().upsert(env.api.works.getValue(book).toEntity())
        env.db.entries().upsert(
            EntryEntity("e1", book, "book", null, syncState = "synced", updatedAt = "x")
        )
    }

    @Test
    fun aReaderCompletesTheMissingCollectionFromTheEntry() {
        start()
        myEntry()
        runBlocking { navController.navigate(Routes.entry("e1")) }
        composeRule.waitUntilAtLeastOneExists(hasText("Publisher: Gallimard"), 5_000)
        composeRule.onNodeWithTag("complete-book").performClick()
        waitForTag("fill-collection")
        // A filled field is not editable.
        composeRule.onNodeWithTag("fill-publisher-filled").assertExists()
        composeRule.onNodeWithTag("fill-publisher").assertDoesNotExist()
        composeRule.onNodeWithTag("fill-collection").performTextInput("Folio")
        composeRule.onNodeWithTag("fill-save").performClick()
        composeRule.waitUntilAtLeastOneExists(hasText("Collection: Folio"), 5_000)
        val (id, body) = env.api.bookFills.single()
        assertEquals(book, id)
        assertNull(body.details.publisher)
        assertEquals("Folio", body.details.collection)
        // The copy kept offline took the new value.
        val local = runBlocking { env.db.works().get(book) }!!
        assert(local.detailsJson.contains("Folio")) { local.detailsJson }
        // The form is still missing (issue #24): the pencil stays.
        composeRule.onNodeWithTag("complete-book").assertExists()
    }

    @Test
    fun theWorkPageOffersTheEditOnlyToAReader() {
        start()
        runBlocking { navController.navigate(Routes.work(book)) }
        composeRule.waitUntilAtLeastOneExists(hasText("Publisher: Gallimard"), 5_000)
        waitForTag("report-work-info")
        composeRule.onNodeWithTag("complete-book").assertDoesNotExist()
        myEntry()
        waitForTag("complete-book")
        composeRule.onNodeWithTag("complete-book").performClick()
        waitForTag("fill-collection")
        composeRule.onNodeWithTag("fill-collection").performTextInput("Folio")
        composeRule.onNodeWithTag("fill-save").performClick()
        composeRule.waitUntilAtLeastOneExists(hasText("Collection: Folio"), 5_000)
        assertEquals(
            "Folio",
            env.api.works.getValue(book).details["collection"]?.jsonPrimitive?.content
        )
    }

    @Test
    fun reportAWrongPublisher() {
        start()
        runBlocking { navController.navigate(Routes.work(book)) }
        waitForTag("report-work-info")
        composeRule.onNodeWithTag("report-work-info").performClick()
        composeRule.waitUntilAtLeastOneExists(hasText("Wrong information"), 5_000)
        composeRule.onNodeWithTag("report-send").performClick()
        composeRule.waitUntil(5_000) { env.api.reports.isNotEmpty() }
        val report = env.api.reports.single()
        assertEquals(book, report.workId)
        assertEquals("wrong_info", report.reason)
    }

    @Test
    fun theSharedEntryShowsThemWithoutEdit() {
        start()
        env.api.sharedEntry("s1", "alice", book)
        runBlocking { navController.navigate(Routes.sharedEntry("s1")) }
        composeRule.waitUntilAtLeastOneExists(hasText("Publisher: Gallimard"), 5_000)
        composeRule.onNodeWithTag("complete-book").assertDoesNotExist()
    }

    /** Issue #24: the form, filled when empty, never replaced. */
    @Test
    fun aReaderFillsTheMissingForm() {
        start()
        myEntry()
        runBlocking { navController.navigate(Routes.entry("e1")) }
        waitForTag("complete-book")
        composeRule.onNodeWithTag("complete-book").performClick()
        waitForTag("book-kind-essay")
        composeRule.onNodeWithTag("book-kind-essay").performClick()
        composeRule.onNodeWithTag("fill-save").performClick()
        composeRule.waitUntilAtLeastOneExists(hasText("Form: Essay"), 5_000)
        assertEquals("essay", env.api.bookFills.single().second.details.kind)
        // Publisher and form set: only the collection is left, so the pencil stays.
        waitForTag("complete-book")
        composeRule.onNodeWithTag("complete-book").performClick()
        waitForTag("fill-kind-filled")
        composeRule.onNodeWithTag("book-kind-novel").assertDoesNotExist()
    }

    /** Issue #88: a book taken from the BnF credits it at the bottom of its page. */
    @Test
    fun aBookFromTheBnfCreditsIt() {
        start()
        env.api.works[book] = env.api.works.getValue(book).copy(
            source = "bnf",
            attribution = AttributionDto("BnF", "Licence Ouverte Etalab 2.0")
        )
        runBlocking { navController.navigate(Routes.work(book)) }
        composeRule.waitUntilAtLeastOneExists(hasText("Source: BnF", substring = true), 5_000)
    }
}
