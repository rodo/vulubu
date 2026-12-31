package org.quiedeville.vulubu.ui.navigation

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertTextContains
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
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.quiedeville.vulubu.ui.entries.EntryTypesStore
import org.robolectric.annotation.Config

/** Issue #146: the kinds of works of my vulubu, chosen in a carousel or in my settings. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class WorkTypesNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController

    @After
    fun tearDown() = env.close()

    private fun start(chosen: List<String>?, pressed: Set<WorkType>? = null) {
        env = TestEnv(loggedIn = true)
        env.api.me = env.api.me.copy(workTypes = chosen)
        pressed?.let {
            EntryTypesStore(
                env.context.getSharedPreferences(EntryTypesStore.FILE, Context.MODE_PRIVATE)
            ).save(it)
        }
        runBlocking {
            listOf(
                Triple("w1", "book", "Dune"),
                Triple("w2", "film", "Alien"),
                Triple("w3", "series", "Twin Peaks")
            )
                .forEachIndexed { i, (id, type, title) ->
                    env.api.addWork(id, type = type, title = title)
                    env.db.works().upsert(env.api.works.getValue(id).toEntity())
                    val entry = EntryEntity(
                        "e$i",
                        id,
                        type,
                        null,
                        status = "finished",
                        syncState = "synced"
                    )
                    env.db.entries().upsert(entry)
                }
        }
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.1.0+1", navController, BarcodeScanner { _, _, _ -> })
        }
    }

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    private fun questionSays(text: String) = composeRule.waitUntil(5_000) {
        runCatching {
            composeRule.onNodeWithTag("carousel-question")
                .assertTextContains(text, substring = true)
        }.isSuccess
    }

    private fun answer(yes: Boolean) =
        composeRule.onNodeWithTag(if (yes) "carousel-yes" else "carousel-no").performClick()

    private fun shown(title: String, visible: Boolean) = if (visible) {
        composeRule.waitUntilAtLeastOneExists(hasText(title), 5_000)
    } else {
        composeRule.waitUntilDoesNotExist(hasText(title), 5_000)
    }

    @Test
    fun aNewAccountAnswersTheCarouselWithABroccoliInTheMiddle() {
        start(chosen = null)
        waitForTag("work-types-carousel")
        questionSays("books")
        answer(yes = true)
        questionSays("films")
        answer(yes = false)
        questionSays("series")
        answer(yes = true)
        // The broccoli changes nothing, but answers back.
        questionSays("broccoli")
        answer(yes = false)
        questionSays("there will be none")
        composeRule.onNodeWithTag("carousel-next").performClick()
        questionSays("videos")
        answer(yes = false)
        questionSays("shows")
        answer(yes = false)

        composeRule.waitUntilDoesNotExist(hasTestTag("work-types-carousel"), 5_000)
        composeRule.waitUntil(5_000) { env.api.me.workTypes == listOf("book", "series") }
        // My films are hidden, never deleted.
        shown("Dune", true)
        shown("Alien", false)
        runBlocking { assertTrue(env.db.entries().get("e1") != null) }
        composeRule.onNodeWithTag("toggle-film").assertDoesNotExist()
    }

    @Test
    fun allNoStartsAgainAndSkipKeepsEveryType() {
        start(chosen = null)
        waitForTag("work-types-carousel")
        repeat(3) { answer(yes = false) }
        composeRule.onNodeWithTag("carousel-yes").performClick() // broccoli
        composeRule.onNodeWithTag("carousel-next").performClick()
        repeat(2) { answer(yes = false) }
        waitForTag("carousel-none")
        questionSays("books")

        composeRule.onNodeWithTag("carousel-skip").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("work-types-carousel"), 5_000)
        composeRule.waitUntil(5_000) { env.api.me.workTypes?.size == 5 }
        shown("Alien", true)
    }

    @Test
    fun anAccountThatChoseSeesNoCarousel() {
        start(chosen = listOf("book"))
        shown("Dune", true)
        shown("Alien", false)
        composeRule.onNodeWithTag("work-types-carousel").assertDoesNotExist()
        // A single kind of work: no type buttons.
        composeRule.onNodeWithTag("type-toggles").assertDoesNotExist()
    }

    @Test
    fun mySettingsTurnFilmsOffThenBackOn() {
        start(chosen = listOf("book", "film"))
        shown("Alien", true)
        composeRule.runOnIdle { navController.navigate(Routes.PROFILE) }
        waitForTag("work-type-film")
        composeRule.onNodeWithTag("work-type-film").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { env.api.me.workTypes == listOf("book") }
        // The last kind of work cannot be turned off.
        composeRule.onNodeWithTag("work-type-book").performScrollTo().performClick()
        assertEquals(listOf("book"), env.api.me.workTypes)

        composeRule.runOnIdle { navController.navigate(Routes.ENTRIES) }
        shown("Alien", false)
        composeRule.runOnIdle { navController.navigate(Routes.PROFILE) }
        waitForTag("work-type-film")
        composeRule.onNodeWithTag("work-type-film").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { env.api.me.workTypes == listOf("book", "film") }
        composeRule.runOnIdle { navController.navigate(Routes.ENTRIES) }
        shown("Alien", true)
        assertTrue("patch-me" in env.api.calls)
    }

    @Test
    fun theFeedSurvivesItsTypeTurnedOff() {
        start(chosen = listOf("book", "film"))
        composeRule.onNodeWithTag("nav-feed").performClick()
        composeRule.waitUntilAtLeastOneExists(hasText("Films"), 5_000)
        composeRule.onNodeWithText("Films").performClick()
        composeRule.onNodeWithTag("nav-profile").performClick()
        waitForTag("work-type-film")
        composeRule.onNodeWithTag("work-type-film").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { env.api.me.workTypes == listOf("book") }
        // Back on the feed: its films tab is gone, "all" is selected, and nothing breaks.
        composeRule.onNodeWithTag("nav-feed").performClick()
        composeRule.waitUntilAtLeastOneExists(hasText("Books"), 5_000)
        composeRule.onNodeWithText("Films").assertDoesNotExist()
    }

    @Test
    fun theTypeButtonsActOnWhatIsShown() {
        // Kept on the phone: books and films pressed; my kinds: books and series.
        start(chosen = listOf("book", "series"), pressed = setOf(WorkType.BOOK, WorkType.FILM))
        shown("Dune", true)
        shown("Twin Peaks", false)
        pressed("book", true)
        pressed("series", false)
        // Books is the only one pressed: tapping it changes nothing.
        composeRule.onNodeWithTag("toggle-book").performClick()
        shown("Twin Peaks", false)
        pressed("book", true)
        pressed("series", false)
        // Then series pressed too, and both shown.
        composeRule.onNodeWithTag("toggle-series").performClick()
        shown("Twin Peaks", true)
        pressed("book", true)
    }

    private fun pressed(type: String, value: Boolean) = composeRule.onNodeWithTag("toggle-$type")
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, value))
}
