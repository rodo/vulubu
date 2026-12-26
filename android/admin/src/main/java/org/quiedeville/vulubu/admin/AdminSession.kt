package org.quiedeville.vulubu.admin

import kotlinx.coroutines.flow.StateFlow
import org.quiedeville.vulubu.core.api.AdminStats
import org.quiedeville.vulubu.core.api.LoginRequest
import org.quiedeville.vulubu.core.api.RefreshRequest
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.auth.SecureTokenStore

/** Raised when a valid account is not staff: the admin app is for them only (specifications.md § 6.4). */
class NotStaffException : Exception("not staff")

class AdminSession(private val api: VulubuApi, private val tokens: SecureTokenStore) {
    val isLoggedIn: StateFlow<Boolean> = tokens.isLoggedIn

    suspend fun login(email: String, password: String) {
        tokens.save(api.login(LoginRequest(email.trim(), password)))
        val me = try {
            api.me()
        } catch (e: Exception) {
            logout()
            throw e
        }
        if (!me.isStaff) {
            logout()
            throw NotStaffException()
        }
        tokens.pseudo = me.pseudo
    }

    suspend fun logout() {
        tokens.refresh?.let { runCatching { api.logout(RefreshRequest(it)) } }
        tokens.clear()
    }

    suspend fun stats(period: String): AdminStats = api.adminStats(period)
}
