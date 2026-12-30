package org.quiedeville.vulubu.ui.navigation

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowToast

/** SOC-12 (issues #126 and #128): share a work outside vulubu through the system share sheet. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w411dp-h1400dp")
class ShareWorkNavTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var env: TestEnv
    private lateinit var navController: TestNavHostController
    private lateinit var context: Context
    private val book = "01940000-0000-7000-8000-000000000001"
    private val message = "« Dune » by Frank Herbert (Chilton, 1965)"

    @After
    fun tearDown() = env.close()

    private fun start(
        synced: Boolean = true,
        status: String = "planned",
        onServer: Boolean = synced
    ) {
        env = TestEnv(loggedIn = true)
        env.api.works[book] = WorkDto(
            id = book,
            type = "book",
            title = "Dune",
            year = 1965,
            details = buildJsonObject {
                put("authors", buildJsonArray { add("Frank Herbert") })
                put("publisher", "Chilton")
            }
        )
        runBlocking {
            env.db.works().upsert(env.api.works.getValue(book).toEntity())
            env.db.entries().upsert(
                EntryEntity(
                    "e1",
                    book,
                    "book",
                    null,
                    status = status,
                    review = "Private",
                    syncState = if (synced) "synced" else "pending",
                    updatedAt = if (onServer) "x" else null
                )
            )
        }
        composeRule.setContent {
            context = LocalContext.current
            navController = TestNavHostController(context).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            VulubuNavHost(env.container, "0.3.0+3", navController, BarcodeScanner { _, _, _ -> })
        }
        runBlocking { navController.navigate(Routes.entry("e1")) }
        composeRule.waitUntilAtLeastOneExists(hasTestTag("share"), 5_000)
    }

    /** The text sent to the share sheet, once the chooser has been started. */
    private fun sharedText(): String {
        var started: Intent? = null
        composeRule.waitUntil(5_000) {
            started = shadowOf(context as Activity).nextStartedActivity
            started != null
        }
        val chooser = started!!
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals("Dune", send.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(null, send.`package`) // no shortcut: the system sheet lists every app
        return send.getStringExtra(Intent.EXTRA_TEXT)!!
    }

    @Test
    fun anyStatusIsSharedWithANewPublicLinkAndNeverTheReview() {
        start(status = "planned")
        composeRule.onNodeWithTag("share").performClick()
        assertEquals("$message\nhttps://vulubu.test/s/Ab3dEf7h/", sharedText())
        assert("share:e1" in env.api.calls)
    }

    @Test
    fun anEntryNotOnTheServerYetGoesWithoutLink() {
        start(synced = false)
        composeRule.onNodeWithTag("share").performClick()
        assertEquals(message, sharedText())
        assertFalse(env.api.calls.any { it.startsWith("share:") })
        assertEquals(
            "The link to the work needs a connection: the message goes without it.",
            ShadowToast.getTextOfLatestToast()
        )
    }

    @Test
    fun editsNotSyncedYetGoWithoutLinkNotWithTheServersOlderCopy() {
        start(synced = false, onServer = true)
        composeRule.onNodeWithTag("share").performClick()
        assertEquals(message, sharedText())
        assertFalse(env.api.calls.any { it.startsWith("share:") })
    }

    @Test
    fun offlineTheMessageGoesWithoutLink() {
        start()
        env.api.shareFails = true
        composeRule.onNodeWithTag("share").performClick()
        assertEquals(message, sharedText())
    }
}
