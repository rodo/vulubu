package org.quiedeville.vulubu.core.api

import org.junit.Assert.assertEquals
import org.junit.Test

/** The JSON really sent: the fake API of the app tests does not validate it. */
class RequestEncodingTest {
    @Test
    fun aPartialProfileUpdateSendsOnlyItsFields() {
        assertEquals(
            """{"default_visibility":"public"}""",
            VulubuJson.encodeToString(MePatch.serializer(), MePatch(defaultVisibility = "public"))
        )
    }

    @Test
    fun anExternalWorkWithoutIsbnSendsNull() {
        // Accepted by the server since the fix of the null ISBN.
        assertEquals(
            """{"type":"film","provider":"tmdb","external_id":"438631","isbn":null}""",
            VulubuJson.encodeToString(
                ExternalWorkRequest.serializer(),
                ExternalWorkRequest("film", "tmdb", "438631")
            )
        )
    }

    @Test
    fun aVenueSendsOnlyWhatIsKnown() {
        // Issue #78: the server checks each field it receives; an unknown one is left out.
        assertEquals(
            """{"id":"v1","name":"Le Quartz","city":"Brest"}""",
            VulubuJson.encodeToString(
                VenueWrite.serializer(),
                VenueWrite("v1", "Le Quartz", city = "Brest")
            )
        )
    }

    @Test
    fun aManualWorkSendsPerformancesOnlyForAShow() {
        assertEquals(
            """{"id":"w1","type":"book","title":"Dune","original_title":null,"year":null,"details":{}}""",
            VulubuJson.encodeToString(
                ManualWorkRequest.serializer(),
                ManualWorkRequest("w1", "book", "Dune")
            )
        )
        val show = ManualWorkRequest(
            "w2",
            "show",
            "Feu !",
            performances = listOf(PerformanceWrite("p1", "v1"))
        )
        assertEquals(
            """{"id":"w2","type":"show","title":"Feu !","original_title":null,"year":null,""" +
                """"details":{},"performances":[{"id":"p1","venue_id":"v1","timezone":"Europe/Paris"}]}""",
            VulubuJson.encodeToString(ManualWorkRequest.serializer(), show)
        )
    }

    @Test
    fun anEntrySendsItsPerformanceEvenWhenNull() {
        val write = EntryWrite(
            workId = "w1",
            finishedOn = null,
            status = "planned",
            ratingObjective = null,
            ratingPersonal = null,
            review = "",
            quote = "",
            visibility = "private",
            performanceId = "p1"
        )
        val json = VulubuJson.encodeToString(EntryWrite.serializer(), write)
        assert(json.contains(""""performance_id":"p1"""")) { json }
    }
}
