package org.quiedeville.vulubu.admin

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.api.AdminStats
import org.quiedeville.vulubu.core.api.Me
import org.quiedeville.vulubu.core.api.MissingArtwork
import org.quiedeville.vulubu.core.api.TokenPair
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.auth.SecureTokenStore
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class AdminAppTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val api = mockk<VulubuApi>(relaxed = true)
    private lateinit var tokens: SecureTokenStore

    private fun stats(period: String) = AdminStats(
        period = period,
        start = "2026-11-27",
        end = "2026-12-26",
        users = AdminStats.UserFigures(total = 42, new = 5, active = 17),
        entries = AdminStats.EntryFigures(
            total = mapOf("book" to 30, "film" to 12, "series" to 4),
            created = mapOf("book" to 7, "film" to 3, "series" to 1),
            series = listOf(
                JsonObject(
                    mapOf(
                        "date" to JsonPrimitive("2026-12-25"),
                        "book" to JsonPrimitive(3),
                        "film" to JsonPrimitive(1),
                        "series" to JsonPrimitive(0)
                    )
                ),
                JsonObject(
                    mapOf(
                        "date" to JsonPrimitive("2026-12-26"),
                        "book" to JsonPrimitive(4),
                        "film" to JsonPrimitive(2),
                        "series" to JsonPrimitive(1)
                    )
                )
            )
        ),
        works = mapOf("book" to 25, "film" to 10, "series" to 3),
        artwork = AdminStats.ArtworkFigures(
            byType = mapOf("book" to mapOf("ok" to 20, "error" to 2)),
            bySource = mapOf(
                "openlibrary" to
                    JsonObject(
                        mapOf("ok" to JsonPrimitive(20), "success_rate" to JsonPrimitive(0.9))
                    )
            )
        ),
        topWorks = mapOf(
            "book" to AdminStats.TopWorks(
                mostFinished = listOf(AdminStats.TopWork("w1", "Dune", 9)),
                bestRated = listOf(AdminStats.TopWork("w2", "Ubik", 3, ratingObjectiveAvg = 4.5))
            )
        ),
        queues = mapOf("artwork" to mapOf("todo" to 6, "doing" to 0, "failed" to 2)),
        versions = AdminStats.VersionFigures(
            logins = 5,
            androidSdk = listOf(AdminStats.SdkCount(34, 4), AdminStats.SdkCount(null, 1)),
            appVersion = listOf(AdminStats.AppVersionCount("0.7.10", 5))
        )
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        tokens =
            SecureTokenStore(
                context.getSharedPreferences("admin-test", Context.MODE_PRIVATE)
            ).also {
                it.clear()
            }
        coEvery { api.login(any()) } returns TokenPair("access", "refresh")
        coEvery { api.adminStats(any()) } answers { stats(firstArg()) }
        coEvery { api.adminArtwork(any(), any()) } returns emptyList()
    }

    private fun start() = composeRule.setContent { AdminRoot(AdminSession(api, tokens), "0.3.0+3") }

    private fun login() {
        composeRule.onNodeWithTag("email").performTextInput("staff@example.org")
        composeRule.onNodeWithTag("password").performTextInput("secret")
        composeRule.onNodeWithTag("login").performClick()
    }

    private fun waitForText(text: String) =
        composeRule.waitUntilAtLeastOneExists(hasText(text, substring = true), 5_000)

    @Test
    fun aStaffAccountSeesTheDashboardAndChangesThePeriod() {
        coEvery { api.me() } returns Me("staff@example.org", true, "staff", isStaff = true)
        start()
        login()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("users-total"), 5_000)
        waitForText("42")
        waitForText("Books · 7")
        waitForText("90 %")
        composeRule.onNodeWithTag("period-365d").performClick()
        composeRule.waitUntil(5_000) {
            runCatching { coVerify { api.adminStats("365d") } }.isSuccess
        }
        composeRule.onNodeWithTag("logout").performClick()
        composeRule.waitUntilAtLeastOneExists(hasTestTag("login"), 5_000)
        assertFalse(tokens.isLoggedIn.value)
    }

    @Test
    fun aNonStaffAccountIsRefused() {
        coEvery { api.me() } returns Me("user@example.org", true, "user", isStaff = false)
        start()
        login()
        waitForText("not a staff account")
        assertFalse(tokens.isLoggedIn.value)
        coVerify(exactly = 0) { api.adminStats(any()) }
    }

    @Test
    fun aDemotedAccountIsSentBackToTheLogin() {
        coEvery { api.me() } returns Me("staff@example.org", true, "staff", isStaff = true)
        coEvery { api.adminStats(any()) } throws
            HttpException(Response.error<Any>(403, "{}".toResponseBody()))
        start()
        login()
        waitForText("not a staff account")
        assertFalse(tokens.isLoggedIn.value)
    }

    @Test
    fun wrongCredentials() {
        coEvery { api.login(any()) } throws
            HttpException(Response.error<Any>(401, "{}".toResponseBody()))
        start()
        login()
        waitForText("Wrong e-mail address or password.")
    }

    @Test
    fun topWorksQueuesAndMissingArtworkWithRetry() {
        coEvery { api.me() } returns Me("staff@example.org", true, "staff", isStaff = true)
        coEvery { api.adminArtwork(any(), any()) } returns listOf(
            MissingArtwork("w9", "film", "Alien", 1979, "tmdb", "error", 3, "HTTP 500")
        )
        coEvery { api.retryArtwork("w9") } returns Response.success(202, Unit)
        start()
        login()
        waitForText("Most finished")
        waitForText("Dune")
        waitForText("4.5")
        waitForText("Job queues")
        // #37: versions at login.
        waitForText("Logins by Android version")
        waitForText("Logins by app version")
        waitForText("0.7.10")
        waitForText("Unknown")
        waitForText("HTTP 500")
        composeRule.onNodeWithTag("retry-w9").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            runCatching { coVerify { api.retryArtwork("w9") } }.isSuccess
        }
        waitForText("Every work has its artwork.")
    }
}
