package org.quiedeville.vulubu.admin

import android.app.Application
import org.quiedeville.vulubu.core.api.ApiClient
import org.quiedeville.vulubu.core.auth.SecureTokenStore

class AdminApp : Application() {
    /** Settable by tests, which bring a fake API and plain preferences. */
    var session: AdminSession? = null

    fun session(): AdminSession = session ?: run {
        val tokens = SecureTokenStore.create(this)
        val http = ApiClient.okHttp(tokens, BuildConfig.API_BASE_URL)
        AdminSession(ApiClient.create(BuildConfig.API_BASE_URL, http), tokens).also { session = it }
    }
}
