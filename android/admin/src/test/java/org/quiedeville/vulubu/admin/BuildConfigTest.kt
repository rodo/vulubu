package org.quiedeville.vulubu.admin

import org.junit.Assert.assertTrue
import org.junit.Test

class BuildConfigTest {
    @Test
    fun apiBaseUrlPointsToTheVersionedApi() {
        assertTrue(BuildConfig.API_BASE_URL.endsWith("/api/v1/"))
    }
}
