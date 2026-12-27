package org.quiedeville.vulubu.core.api

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException

class ApiClientTest {
    private val server = MockWebServer()
    private val tokens = MemoryTokens()
    private var loggedOut = false
    private lateinit var api: VulubuApi

    class MemoryTokens : TokenStore {
        override var access: String? = null
        override var refresh: String? = null

        override fun save(tokens: TokenPair) {
            access = tokens.access
            refresh = tokens.refresh
        }

        override fun clear() {
            access = null
            refresh = null
        }
    }

    @Before
    fun setUp() {
        server.start()
        val base = server.url("/api/v1/").toString()
        api = ApiClient.create(base, ApiClient.okHttp(tokens, base) { loggedOut = true })
    }

    @After
    fun tearDown() = server.close()

    private fun json(code: Int, body: String) = MockResponse.Builder().code(
        code
    ).body(body).addHeader("Content-Type", "application/json").build()

    private val me = """{"email": "a@example.org", "pseudo": "alice", "unknown_field": 1}"""

    @Test
    fun theReleaseAppSendsItsVersionsOnLoginCallsOnly() = runTest {
        val base = server.url("/api/v1/").toString()
        val versioned = ApiClient.create(
            base,
            ApiClient.okHttp(tokens, base, clientVersion = ClientVersion("0.7.10", 34))
        )
        server.enqueue(json(200, """{"access": "A1", "refresh": "R1"}"""))
        server.enqueue(json(200, """{"access": "A1", "refresh": "R1", "created": false}"""))
        server.enqueue(json(200, me))
        versioned.login(LoginRequest("a@example.org", "secret"))
        versioned.googleSignIn(GoogleSignInRequest("token"))
        versioned.me()
        repeat(2) {
            val login = server.takeRequest()
            assertEquals("0.7.10", login.headers["X-Vulubu-Version"])
            assertEquals("34", login.headers["X-Android-Sdk"])
            // Never in the User-Agent, which web server logs keep next to the IP.
            assertFalse(login.headers["User-Agent"].orEmpty().contains("0.7.10"))
        }
        val other = server.takeRequest()
        assertNull(other.headers["X-Vulubu-Version"])
        assertNull(other.headers["X-Android-Sdk"])
    }

    @Test
    fun everyCallSaysWhichWorkTypesTheAppKnows() = runTest {
        // Issue #17: without this header the server hides videos, which older apps cannot read.
        server.enqueue(json(200, """{"access": "A1", "refresh": "R1"}"""))
        server.enqueue(json(200, me))
        api.login(LoginRequest("a@example.org", "secret"))
        api.me()
        repeat(2) {
            assertEquals("book,film,series,video", server.takeRequest().headers["X-Vulubu-Types"])
        }
    }

    @Test
    fun withoutAClientVersionNothingIsSent() = runTest {
        server.enqueue(json(200, """{"access": "A1", "refresh": "R1"}"""))
        api.login(LoginRequest("a@example.org", "secret"))
        val login = server.takeRequest()
        assertNull(login.headers["X-Vulubu-Version"])
        assertNull(login.headers["X-Android-Sdk"])
    }

    @Test
    fun sendsTheAccessToken() = runTest {
        tokens.save(TokenPair("A1", "R1"))
        server.enqueue(json(200, me))
        assertEquals("alice", api.me().pseudo)
        assertEquals("Bearer A1", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun refreshesOnceOn401AndReplays() = runTest {
        tokens.save(TokenPair("old", "R1"))
        server.enqueue(json(401, """{"detail": "expired", "code": "token_not_valid"}"""))
        server.enqueue(json(200, """{"access": "A2", "refresh": "R2"}"""))
        server.enqueue(json(200, me))
        assertEquals("alice", api.me().pseudo)
        server.takeRequest()
        val refresh = server.takeRequest()
        assertEquals("/api/v1/auth/token/refresh/", refresh.url.encodedPath)
        assertTrue(refresh.body!!.utf8().contains("R1"))
        assertEquals("Bearer A2", server.takeRequest().headers["Authorization"])
        assertEquals("R2", tokens.refresh) // rotated
    }

    @Test
    fun refusedRefreshLogsOut() = runTest {
        tokens.save(TokenPair("old", "R1"))
        server.enqueue(json(401, """{"detail": "expired", "code": "token_not_valid"}"""))
        server.enqueue(json(401, """{"detail": "blacklisted", "code": "token_not_valid"}"""))
        val error = runCatching { api.me() }.exceptionOrNull()
        assertEquals(401, (error as HttpException).code())
        assertNull(tokens.refresh)
        assertTrue(loggedOut)
    }

    @Test
    fun loginErrorsAreNotRefreshed() = runTest {
        server.enqueue(
            json(
                403,
                """{"detail": "Verify your e-mail address first.", "code": "email_not_verified"}"""
            )
        )
        val error = runCatching {
            api.login(LoginRequest("a@example.org", "x"))
        }.exceptionOrNull()!!
        assertEquals("email_not_verified", error.apiError()?.code)
        // The body is read once, the result kept.
        assertEquals("email_not_verified", error.apiError()?.code)
        assertEquals(1, server.requestCount)
    }
}
