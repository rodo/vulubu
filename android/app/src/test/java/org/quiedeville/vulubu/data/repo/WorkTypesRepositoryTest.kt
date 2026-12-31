package org.quiedeville.vulubu.data.repo

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.auth.SecureTokenStore
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.testing.TestEnv
import org.robolectric.annotation.Config

/** Issue #146: my choice of kinds of works, between the phone and the server. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WorkTypesRepositoryTest {
    private val env = TestEnv(loggedIn = true)
    private val social get() = env.container.social

    @After
    fun tearDown() = env.close()

    @Test
    fun anOlderAnswerNeverUndoesAQuickerChoice() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        env.api.meGate = gate
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            social.chooseWorkTypes(listOf(WorkType.BOOK, WorkType.FILM))
        }
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            social.chooseWorkTypes(listOf(WorkType.BOOK))
        }
        assertEquals(listOf("book"), env.tokens.workTypes.value)
        env.api.meGate = null
        gate.complete(Unit)
        first.join()
        second.join()
        yield()
        assertEquals(listOf("book"), env.tokens.workTypes.value)
        assertEquals(listOf("book"), env.api.me.workTypes)
        assertFalse(env.tokens.workTypesPending)
    }

    @Test
    fun aChoiceMadeOfflineIsKeptThenSent() = runBlocking {
        env.api.meDown = true
        social.chooseWorkTypes(listOf(WorkType.BOOK, WorkType.FILM))
        social.chooseWorkTypes(listOf(WorkType.FILM))
        assertTrue(env.tokens.workTypesPending)
        env.api.meDown = false
        social.refreshWorkTypes()
        assertEquals(listOf("film"), env.api.me.workTypes)
        assertFalse(env.tokens.workTypesPending)
    }

    @Test
    fun theCarouselAnswerGivesWayToAChoiceMadeElsewhere() = runBlocking {
        env.api.meDown = true
        social.chooseWorkTypes(listOf(WorkType.BOOK), first = true)
        // Meanwhile, on the web app.
        env.api.me = env.api.me.copy(workTypes = listOf("film", "series"))
        env.api.meDown = false
        social.refreshWorkTypes()
        assertEquals(listOf("film", "series"), env.tokens.workTypes.value)
        assertEquals(listOf("film", "series"), env.api.me.workTypes)
        assertFalse(env.tokens.workTypesPending)
    }

    @Test
    fun notChosenIsAskedAgainAtEachLaunch() = runBlocking {
        env.api.me = env.api.me.copy(workTypes = null)
        social.refreshWorkTypes()
        assertTrue(env.tokens.workTypesKnown.value)
        // Next launch: the carousel waits for the server again.
        val prefs = env.context.getSharedPreferences("test-session", Context.MODE_PRIVATE)
        assertFalse(SecureTokenStore(prefs).workTypesKnown.value)
    }
}
