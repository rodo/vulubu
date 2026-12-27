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
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.api.ArtworkDto
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.LookupResult
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.quiedeville.vulubu.ui.add.BarcodeScanner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Issue #17: videos, added from their URL or shared from the platform's app. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class VideoNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private lateinit var context: Context
    private val shared = MutableStateFlow<String?>(null)
    private val video = "01940000-0000-7000-8000-0000000000v1".replace("v", "a")
    private val watchUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"

    @After
    fun tearDown() = env.close()

    private fun videoDto(unavailable: Boolean = false) = WorkDto(
        id = video,
        type = "video",
        title = "Never Gonna Give You Up",
        source = "youtube",
        people = listOf("Rick Astley"),
        details = buildJsonObject {
            put("platform", "youtube")
            put("video_id", "dQw4w9WgXcQ")
            put("url", watchUrl)
            put("duration_seconds", 213)
            if (unavailable) put("unavailable_at", "2026-12-27T03:30:00Z")
        },
        artwork = ArtworkDto("ok", "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg")
    )

    private val candidate = CandidateDto(
        type = "video",
        provider = "youtube",
        externalId = "dQw4w9WgXcQ",
        title = "Never Gonna Give You Up",
        people = listOf("Rick Astley")
    )

    private fun start(sharedText: String? = null, setUp: () -> Unit = {}) {
        env = TestEnv(loggedIn = true)
        setUp()
        shared.value = sharedText
        composeRule.setContent {
            context = LocalContext.current
            navController = TestNavHostController(context).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(
                env.container,
                "0.3.0+3",
                navController,
                BarcodeScanner { _, _, _ -> },
                sharedText = shared,
                onSharedTextOpened = { shared.value = null }
            )
        }
    }

    private fun route() = navController.currentDestination?.route

    private fun waitForRoute(expected: String) {
        try {
            composeRule.waitUntil(5_000) { route() == expected }
        } catch (e: Throwable) {
            System.err.println("DEBUG route=" + route() + " calls=" + env.api.calls)
            throw e
        }
    }

    private fun waitForTag(tag: String) =
        composeRule.waitUntilAtLeastOneExists(hasTestTag(tag), 5_000)

    @Test
    fun pasteALinkThenPickTheVideo() {
        start()
        env.api.lookupResult = LookupResult(external = listOf(candidate), provider = "youtube")
        runBlocking { navController.navigate(Routes.add("video")) }
        waitForTag("video-url")
        composeRule.onNodeWithTag("manual").assertDoesNotExist() // a video needs its URL
        composeRule.onNodeWithTag("video-url").performTextInput("https://youtu.be/dQw4w9WgXcQ")
        composeRule.onNodeWithTag("find-video").performClick()
        composeRule.waitUntilAtLeastOneExists(hasText("Never Gonna Give You Up"), 5_000)
        assertTrue("lookup:video:::https://youtu.be/dQw4w9WgXcQ" in env.api.calls)
        composeRule.onNode(hasText("Never Gonna Give You Up")).performClick()
        waitForRoute(Routes.NEW_ENTRY)
        assertTrue("createExternal:dQw4w9WgXcQ" in env.api.calls)
    }

    @Test
    fun aSharedLinkOpensTheNewEntryAtOnce() {
        start(sharedText = "Never Gonna Give You Up https://youtu.be/dQw4w9WgXcQ?si=abc") {
            env.api.lookupResult = LookupResult(external = listOf(candidate), provider = "youtube")
        }
        waitForRoute(Routes.NEW_ENTRY)
        assertTrue(env.api.calls.any { it.startsWith("lookup:video:::Never Gonna") })
        assertNull(shared.value) // opened once
        composeRule.waitUntilAtLeastOneExists(hasText("To watch"), 5_000)
    }

    @Test
    fun aSharedVideoAlreadyInMyListOpensItsEntry() {
        start()
        env.api.works[video] = videoDto()
        env.api.lookupResult = LookupResult(local = listOf(videoDto()), provider = "youtube")
        runBlocking {
            env.db.works().upsert(videoDto().toEntity())
            env.db.entries().upsert(
                EntryEntity("e1", video, "video", null, syncState = "synced", updatedAt = "x")
            )
        }
        shared.value = "https://youtu.be/dQw4w9WgXcQ"
        waitForRoute(Routes.ENTRY)
        assertEquals("e1", navController.currentBackStackEntry?.arguments?.getString("id"))
        waitForTag("watch-video")
    }

    @Test
    fun theEntryShowsTheDurationTheServerCompletedLater() {
        start()
        // Saved on the phone before the server knew the duration (oEmbed, no API key).
        val saved = videoDto().copy(
            details = buildJsonObject {
                put("platform", "youtube")
                put("video_id", "dQw4w9WgXcQ")
                put("url", watchUrl)
            }
        )
        env.api.works[video] = videoDto() // the server has completed it since: 3:33
        runBlocking {
            env.db.works().upsert(saved.toEntity())
            env.db.entries().upsert(
                EntryEntity("e1", video, "video", null, syncState = "synced", updatedAt = "x")
            )
            navController.navigate(Routes.entry("e1"))
        }
        composeRule.waitUntilAtLeastOneExists(hasText("3:33", substring = true), 5_000)
    }

    @Test
    fun theWorkPageLinksToThePlatformAndSaysWhenItIsGone() {
        start()
        env.api.works[video] = videoDto(unavailable = true)
        runBlocking { navController.navigate(Routes.work(video)) }
        waitForTag("watch-video")
        waitForTag("video-unavailable")
        composeRule.waitUntilAtLeastOneExists(hasText("Watch on YouTube"), 5_000)
        composeRule.onNodeWithTag("watch-video").performClick()
        composeRule.runOnIdle {
            val intent = shadowOf(context as Activity).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(watchUrl, intent.data.toString())
        }
    }
}
