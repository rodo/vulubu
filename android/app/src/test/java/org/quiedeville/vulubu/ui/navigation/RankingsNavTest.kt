package org.quiedeville.vulubu.ui.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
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
import org.quiedeville.vulubu.core.api.RankingRow
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.annotation.Config

/** My top, community rankings, my statistics and the quick status filter (lot 4). */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class RankingsNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private val works = listOf(
        Triple("01940000-0000-7000-8000-000000000001", "Dune", "Frank Herbert"),
        Triple("01940000-0000-7000-8000-000000000002", "Solaris", "Stanisław Lem"),
        Triple("01940000-0000-7000-8000-000000000003", "Ubik", "Philip K. Dick")
    )

    @After
    fun tearDown() = env.close()

    private fun start(entries: List<EntryEntity> = emptyList()) {
        env = TestEnv(loggedIn = true)
        runBlocking {
            works.forEach { (id, title, person) ->
                env.db.works().upsert(
                    env.api.addWork(id, title = title, people = listOf(person)).toEntity()
                )
            }
            entries.forEach { env.db.entries().upsert(it) }
        }
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.5.0+6", navController, BarcodeScanner { _, _, _ -> })
        }
    }

    private fun entry(
        id: String,
        work: Int,
        personal: Int?,
        status: String = "finished",
        date: String? = "2026-12-0$id"
    ) = EntryEntity(
        id = id,
        workId = works[work].first,
        workType = "book",
        finishedOn = date.takeIf { status != "planned" },
        status = status,
        ratingObjective = 3,
        ratingPersonal = personal,
        syncState = "synced",
        updatedAt = "x"
    )

    private fun waitForText(text: String) {
        try {
            composeRule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)
        } catch (e: Throwable) {
            System.err.println(
                "DEBUG route=" + navController.currentDestination?.route + " calls=" + env.api.calls
            )
            System.err.println(composeRule.onRoot(useUnmergedTree = true).printToString())
            throw e
        }
    }

    /** The titles shown in the list `tag`, from top to bottom. */
    private fun titlesIn(tag: String): List<String> {
        composeRule.onNodeWithTag(tag).assertExists()
        return works.map { it.second }
            .mapNotNull { title ->
                composeRule.onAllNodesWithText(title).fetchSemanticsNodes().firstOrNull()
                    ?.let { title to it.boundsInRoot.top }
            }
            .sortedBy { it.second }
            .map { it.first }
    }

    @Test
    fun myTopOrdersByRatingAndTiesMoveWithTheArrows() {
        start(listOf(entry("1", 0, 4), entry("2", 1, 5), entry("3", 2, 4)))
        composeRule.onNodeWithTag("nav-rankings").performClick()
        composeRule.waitUntil(5_000) { navController.currentDestination?.route == Routes.RANKINGS }
        composeRule.waitUntilAtLeastOneExists(hasTestTag("my-top"), 5_000)
        // 5 first, then the two 4s, the newest first.
        assertEquals(listOf("Solaris", "Ubik", "Dune"), titlesIn("my-top"))
        composeRule.onNodeWithTag("up-1").assertDoesNotExist() // a 5 alone: nothing to order
        composeRule.onNodeWithTag("up-3").performClick()
        composeRule.waitUntil(5_000) { titlesIn("my-top") == listOf("Solaris", "Dune", "Ubik") }
        val ranks = runBlocking { env.db.entries().withState("pending") }.associate {
            it.id to
                it.topRank
        }
        assertEquals(mapOf("1" to 0, "3" to 1), ranks)
        assertTrue(env.scheduler.now >= 1) // sent to the server like any change
    }

    @Test
    fun theCommunityRankingIsAskedPerTypePeriodAndOrder() {
        start()
        val dune = env.api.works.getValue(works[0].first)
        env.api.rankings["book/year/objective"] = listOf(RankingRow(dune, 3, 4.5, 3.0))
        composeRule.onNodeWithTag("nav-rankings").performClick()
        composeRule.onNodeWithTag("tab-community").performClick()
        waitForText("3 readers")
        waitForText("Objective rating: 4.5 / 5")
        composeRule.onNodeWithTag("order-count").performClick()
        composeRule.onNodeWithTag("period-month").performClick()
        composeRule.onNodeWithTag("rank-type-film").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("rankings-empty"), 5_000)
        waitForText("Most watched")
        assertEquals(
            listOf(
                "book/year/objective",
                "book/year/count",
                "book/month/count",
                "film/month/count"
            ),
            env.api.rankingCalls
        )
    }

    @Test
    fun myStatisticsFromTheProfile() {
        start(
            listOf(entry("1", 0, 4), entry("2", 1, null), entry("3", 2, null, status = "planned"))
        )
        composeRule.onNodeWithTag("nav-profile").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("my-stats"), 5_000)
        composeRule.onNodeWithTag("my-stats").performClick()
        composeRule.waitUntil(5_000) { navController.currentDestination?.route == Routes.STATS }
        waitForText("2 books read")
        waitForText("Herbert")
        waitForText("Personal rating: 4.0 / 5")
        composeRule.onNodeWithTag("stats-type-film").performClick()
        waitForText("0 titles watched")
    }

    @Test
    fun theQuickStatusFilterSwitchesBetweenToReadAndFinished() {
        start(listOf(entry("1", 0, 4), entry("3", 2, null, status = "planned")))
        waitForText("Dune")
        composeRule.onNodeWithTag("quick-planned").performClick()
        composeRule.onNodeWithTag("quick-planned").assertIsSelected()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Dune").fetchSemanticsNodes().isEmpty()
        }
        waitForText("Ubik")
        composeRule.onNodeWithTag("quick-finished").performClick()
        waitForText("Dune")
        composeRule.onNodeWithTag("quick-all").performClick()
        waitForText("Ubik")
    }
}
