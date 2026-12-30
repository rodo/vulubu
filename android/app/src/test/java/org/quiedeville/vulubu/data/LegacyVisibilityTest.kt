package org.quiedeville.vulubu.data

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.auth.SecureTokenStore
import org.robolectric.annotation.Config

/** Decision 34: a default visibility stored as "followers" is read as "friends". */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LegacyVisibilityTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("legacy-visibility", Context.MODE_PRIVATE)
        .also { it.edit(commit = true) { clear() } }
    private val tokens = SecureTokenStore(prefs)

    @Test
    fun privateWhenNothingIsStored() = assertEquals("private", tokens.defaultVisibility)

    @Test
    fun followersStoredBeforeIsReadAsFriends() {
        prefs.edit(commit = true) { putString("default_visibility", "followers") }
        assertEquals("friends", tokens.defaultVisibility)
        tokens.defaultVisibility = "public"
        assertEquals("public", tokens.defaultVisibility)
    }
}
