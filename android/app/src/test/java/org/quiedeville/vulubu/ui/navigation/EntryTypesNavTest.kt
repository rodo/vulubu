package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** Issue #96: one two-state button per type in "My entries", in place of the tabs. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class EntryTypesNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController

    @After
    fun tearDown() = env.close()

    private fun start(stored: Set<WorkType>? = null) {
        env = TestEnv(loggedIn = true)
        stored?.let(env.container.entryTypes::save)
        runBlocking {
            val works = listOf(
                Triple("w1", "book", "Dune"),
                Triple("w2", "film", "Alien"),
                Triple("w3", "series", "Twin Peaks")
            )
            works.forEachIndexed { i, (id, type, title) ->
                env.api.addWork(id, type = type, title = title)
                env.db.works().upsert(env.api.works.getValue(id).toEntity())
                env.db.entries().upsert(
                    EntryEntity("e$i", id, type, null, status = "finished", syncState = "synced")
                )
            }
        }
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.1.0+1", navController, BarcodeScanner { _, _, _ -> })
        }
        composeRule.waitUntilAtLeastOneExists(hasTestTag("toggle-book"), 5_000)
    }

    private fun shown(vararg titles: String) {
        val all = listOf("Dune", "Alien", "Twin Peaks")
        titles.forEach { composeRule.waitUntilAtLeastOneExists(hasText(it), 5_000) }
        (all - titles.toSet()).forEach {
            composeRule.waitUntilDoesNotExist(hasText(it), 5_000)
        }
    }

    private fun pressed(type: String, value: Boolean) = composeRule.onNodeWithTag("toggle-$type")
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, value))

    @Test
    fun allTypesPressedTheFirstTimeThenEachTapTogglesAndIsKept() {
        start()
        WorkType.entries.forEach { pressed(it.apiValue, true) }
        shown("Dune", "Alien", "Twin Peaks")
        composeRule.onNodeWithTag("toggle-book").performClick()
        pressed("book", false)
        shown("Alien", "Twin Peaks")
        assertEquals(
            WorkType.entries.toSet() - WorkType.BOOK,
            env.container.entryTypes.load()
        )
    }

    @Test
    fun theLastPressedButtonCannotBeReleased() {
        start(stored = setOf(WorkType.FILM))
        pressed("film", true)
        pressed("book", false)
        shown("Alien")
        composeRule.onNodeWithTag("toggle-film").performClick()
        pressed("film", true)
        shown("Alien")
    }

    @Test
    fun aLongPressKeepsTheTypeAloneThenPressesThemAllAgain() {
        start()
        composeRule.onNodeWithTag("toggle-series").performTouchInput { longClick() }
        shown("Twin Peaks")
        pressed("book", false)
        composeRule.onNodeWithTag("toggle-series").performTouchInput { longClick() }
        shown("Dune", "Alien", "Twin Peaks")
    }

    @Test
    fun oneTypePreselectsItsAddScreenAndStatusLabels() {
        start(stored = setOf(WorkType.BOOK))
        composeRule.onNodeWithTag("quick-finished").assert(hasText("Read")) // not "Finished"
        composeRule.onNodeWithTag("add-entry").performClick()
        composeRule.waitUntil(5_000) {
            navController.currentBackStackEntry?.arguments?.getString("type") == "book"
        }
    }

    @Test
    fun severalTypesOpenTheTypeChooserWithNeutralLabels() {
        start(stored = setOf(WorkType.BOOK, WorkType.FILM))
        composeRule.onNodeWithTag("quick-finished").assert(hasText("Finished"))
        composeRule.onNodeWithTag("add-entry").performClick()
        composeRule.waitUntil(5_000) { navController.currentDestination?.route == Routes.ADD }
        assertEquals(null, navController.currentBackStackEntry?.arguments?.getString("type"))
    }
}
