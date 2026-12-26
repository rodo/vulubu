package org.quiedeville.vulubu

import org.junit.Assert.assertTrue
import org.junit.Test

class BuildConfigTest {
    @Test
    fun apiBaseUrlPointsToTheVersionedApi() {
        assertTrue(BuildConfig.API_BASE_URL.endsWith("/api/v1/"))
    }

    @Test
    fun fullVersionCarriesTheBuildNumber() {
        assertTrue(BuildConfig.VERSION_FULL.matches(Regex("""\d+\.\d+\.\d+\+\d+""")))
    }
}
