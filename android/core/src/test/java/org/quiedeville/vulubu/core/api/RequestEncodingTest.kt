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
}
