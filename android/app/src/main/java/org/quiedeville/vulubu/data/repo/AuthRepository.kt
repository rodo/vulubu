package org.quiedeville.vulubu.data.repo

import org.quiedeville.vulubu.core.api.EmailRequest
import org.quiedeville.vulubu.core.api.LoginRequest
import org.quiedeville.vulubu.core.api.RefreshRequest
import org.quiedeville.vulubu.core.api.RegisterRequest
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.data.auth.SecureTokenStore

/** CPT-1 to CPT-3: register, log in and out, forgotten password. */
class AuthRepository(
    private val api: VulubuApi,
    private val tokens: SecureTokenStore,
    /** Called with the account's e-mail address after each login. */
    private val onLoggedIn: suspend (String) -> Unit,
    private val onLoggedOut: suspend () -> Unit
) {
    val isLoggedIn = tokens.isLoggedIn

    suspend fun login(email: String, password: String) {
        tokens.save(api.login(LoginRequest(email.trim(), password)))
        val me = runCatching { api.me() }.getOrNull()
        if (me != null) {
            tokens.pseudo = me.pseudo
            tokens.defaultVisibility = me.defaultVisibility
        }
        onLoggedIn((me?.email ?: email).trim().lowercase())
    }

    suspend fun register(email: String, password: String, pseudo: String, language: String) {
        api.register(RegisterRequest(email.trim(), password, pseudo.trim(), language))
    }

    suspend fun resetPassword(email: String) {
        api.resetPassword(EmailRequest(email.trim()))
    }

    suspend fun resendVerification(email: String) {
        api.resendVerification(EmailRequest(email.trim()))
    }

    /** Blacklist the refresh token if the network allows, then forget everything local. */
    suspend fun logout() {
        tokens.refresh?.let { runCatching { api.logout(RefreshRequest(it)) } }
        tokens.clear()
        onLoggedOut()
    }
}
