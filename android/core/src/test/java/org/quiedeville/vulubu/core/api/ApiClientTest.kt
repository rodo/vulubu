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
            assertEquals(
                "book,film,series,video,show",
                server.takeRequest().headers["X-Vulubu-Types"]
            )
        }
    }

    @Test
    fun aShowComesWithItsPerformancesAndTheirVenues() = runTest {
        // Issue #78: the shape of WorkSerializer for a show (decision 33).
        server.enqueue(
            json(
                200,
                """{"id": "w1", "type": "show", "title": "Feu !", "source": "datatourisme",
                "details": {"kind": "theatre", "directors": ["Ana"], "duration_minutes": 90,
                  "url": "http://lequartz.com/feu", "datatourisme_uuid": "u1",
                  "datatourisme_producer": "Brest Métropole"},
                "performances": [{"id": "p1", "hall": "Grande salle", "starts_on": "2027-01-15",
                  "starts_at": "20:30:00", "ends_at": null, "timezone": "Europe/Paris",
                  "canceled": false,
                  "venue": {"id": "v1", "name": "Le Quartz", "street_address": "60 rue du Château",
                    "postal_code": "29200", "city": "Brest", "insee": "29019", "country": "FR",
                    "latitude": 48.39, "longitude": -4.49, "website": null,
                    "datatourisme_uuid": null}}],
                "attribution": {"source": "DATAtourisme", "license": "Licence Ouverte",
                  "producer": "Brest Métropole"},
                "artwork": {"status": "none"}}"""
            )
        )
        val work = api.work("w1")
        val performance = work.performances.single()
        assertEquals("20:30:00", performance.startsAt)
        assertEquals("Grande salle", performance.hall)
        assertEquals("Le Quartz", performance.venue.name)
        assertEquals(-4.49, performance.venue.longitude!!, 0.0)
        assertEquals("Brest Métropole", work.attribution?.producer)
        val details = org.quiedeville.vulubu.core.model.WorkDetails.parse(
            org.quiedeville.vulubu.core.model.WorkType.SHOW,
            work.details
        ) as org.quiedeville.vulubu.core.model.WorkDetails.Show
        assertEquals("theatre", details.kind)
        assertEquals(listOf("Ana"), details.directors)
        assertEquals(90, details.durationMinutes)
        assertEquals("http://lequartz.com/feu", details.url)
        assertEquals("u1", details.datatourismeUuid)
    }

    @Test
    fun aShowSearchSendsTheTownAndReadsTheDatatourismeResults() = runTest {
        // Issue #79: CandidateSerializer of the server for a show (OEU-14).
        server.enqueue(
            json(
                200,
                """{"local": [], "provider": "DATAtourisme", "providers_failed": false,
                "external": [{"type": "show", "provider": "datatourisme", "external_id": "u1",
                  "title": "Feu !", "original_title": null, "year": null, "people": [],
                  "details": {"kind": "theatre", "datatourisme_uuid": "u1"},
                  "artwork_url": null, "work_id": null, "synopsis": "Une pièce.",
                  "contact_name": "Le Quartz",
                  "attribution": {"source": "DATAtourisme", "license": "Licence Ouverte",
                    "producer": "Brest Métropole"},
                  "performances": [{"starts_on": "2027-01-15", "starts_at": "20:30:00",
                    "ends_at": null, "timezone": "Europe/Paris", "venue_id": "v1",
                    "place": {"street_address": "60 rue du Château", "postal_code": "29200",
                      "city": "Brest", "insee": "29019", "country": "FR",
                      "latitude": 48.39, "longitude": -4.49}}]}]}"""
            )
        )
        val result = api.lookup(type = "show", query = "Feu", city = "Brest")
        assertEquals(
            "/api/v1/works/lookup/?type=show&q=Feu&city=Brest",
            server.takeRequest().target
        )
        val candidate = result.external.single()
        assertEquals("Le Quartz", candidate.contactName)
        assertEquals("Une pièce.", candidate.synopsis)
        assertEquals("Brest Métropole", candidate.attribution?.producer)
        val performance = candidate.performances.single()
        assertEquals("v1", performance.venueId)
        assertEquals("29019", performance.place?.insee)
    }

    @Test
    fun noVenueNearbyIsA204() = runTest {
        server.enqueue(MockResponse.Builder().code(204).build())
        assertNull(api.nearbyVenue("29019", 48.39, -4.49).body())
        assertEquals(
            "/api/v1/venues/nearby/?insee=29019&lat=48.39&lon=-4.49",
            server.takeRequest().target
        )
    }

    @Test
    fun aPerformanceAddedTwiceReturnsTheExistingOne() = runTest {
        // Issue #78: 200 with `code` when the show already had it, under another id.
        server.enqueue(
            json(
                200,
                """{"id": "p0", "venue": {"id": "v1", "name": "Le Quartz"},
                "starts_on": "2027-01-15", "timezone": "Europe/Paris", "canceled": false,
                "code": "already_exists"}"""
            )
        )
        val saved = api.addPerformance("w1", PerformanceWrite("p1", "v1", startsOn = "2027-01-15"))
        val request = server.takeRequest()
        assertEquals("/api/v1/works/w1/performances/", request.url.encodedPath)
        assertEquals(
            """{"id":"p1","venue_id":"v1","starts_on":"2027-01-15","timezone":"Europe/Paris"}""",
            request.body?.utf8()
        )
        assertEquals("p0", saved.id)
        assertEquals("already_exists", saved.code)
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
