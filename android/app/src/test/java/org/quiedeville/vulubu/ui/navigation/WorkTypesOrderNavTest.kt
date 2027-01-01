package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.repo.mergedOrder
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.quiedeville.vulubu.ui.common.myTypes
import org.quiedeville.vulubu.ui.common.orderedTypes
import org.robolectric.annotation.Config

/** Issue #166: my order of the kinds of works, set in my settings, used by every screen. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class WorkTypesOrderNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController

    @After
    fun tearDown() {
        if (::env.isInitialized) env.close()
    }

    private fun start(chosen: List<String>, order: List<String>?) {
        env = TestEnv(loggedIn = true)
        env.api.me = env.api.me.copy(workTypes = chosen, workTypesOrder = order)
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.1.0+1", navController, BarcodeScanner { _, _, _ -> })
        }
    }

    private fun top(tag: String) = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        .boundsInRoot.top

    private fun left(tag: String) = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        .boundsInRoot.left

    @Test
    fun myTogglesAndTheAddChoiceFollowMyOrder() {
        start(listOf("book", "film", "series"), listOf("series", "book", "film"))
        // The type buttons of my entries, in one row: series, books, films.
        composeRule.waitUntil(5_000) {
            runCatching {
                left("toggle-series") < left("toggle-book") &&
                    left("toggle-book") < left("toggle-film")
            }.getOrDefault(false)
        }
        composeRule.runOnIdle { navController.navigate(Routes.add(null)) }
        composeRule.waitUntilAtLeastOneExists(hasTestTag("type-series"), 5_000)
        assertTrue(top("type-series") < top("type-book"))
    }

    @Test
    fun movingAKindUpSavesTheWholeOrder() {
        start(listOf("book", "film"), null)
        composeRule.runOnIdle { navController.navigate(Routes.PROFILE) }
        composeRule.waitUntilAtLeastOneExists(hasTestTag("work-type-up-series"), 5_000)
        composeRule.onNodeWithTag("work-type-up-series").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            env.api.me.workTypesOrder == listOf("book", "series", "film", "video", "show")
        }
        assertEquals(
            listOf("book", "series", "film", "video", "show"),
            env.container.tokens.workTypesOrder.value
        )
        composeRule.onNodeWithTag("work-type-up-book").assertIsNotEnabled()
    }

    @Test
    fun anOrderChosenOfflineIsSentLater() {
        start(listOf("book", "film"), null)
        env.api.meDown = true
        composeRule.runOnIdle { navController.navigate(Routes.PROFILE) }
        composeRule.waitUntilAtLeastOneExists(hasTestTag("work-type-down-book"), 5_000)
        composeRule.onNodeWithTag("work-type-down-book").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            env.container.tokens.workTypesOrder.value?.first() == "film"
        }
        assertTrue(env.container.tokens.workTypesOrderPending)
        env.api.meDown = false
        kotlinx.coroutines.runBlocking { env.container.social.refreshWorkTypes() }
        assertEquals("film", env.api.me.workTypesOrder?.first())
        assertTrue(!env.container.tokens.workTypesOrderPending)
    }

    @Test
    fun helpersIgnoreUnknownKindsAndKeepThemInPlace() {
        assertEquals(
            listOf(WorkType.SERIES, WorkType.BOOK, WorkType.FILM, WorkType.VIDEO, WorkType.SHOW),
            orderedTypes(listOf("series", "comic", "book", "series"))
        )
        assertEquals(
            listOf(WorkType.SERIES, WorkType.BOOK),
            myTypes(listOf("book", "series"), listOf("series"))
        )
        // A type this app does not know keeps its place.
        assertEquals(
            listOf("comic", "film", "book", "series", "video", "show"),
            mergedOrder(
                listOf("film", "book", "series", "video", "show"),
                listOf("comic", "book", "film", "series", "video", "show")
            )
        )
    }
}
