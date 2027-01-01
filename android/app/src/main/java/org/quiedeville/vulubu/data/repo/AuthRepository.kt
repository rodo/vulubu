package org.quiedeville.vulubu.data.repo

import org.quiedeville.vulubu.core.api.EmailRequest
import org.quiedeville.vulubu.core.api.GoogleSignInRequest
import org.quiedeville.vulubu.core.api.LoginRequest
import org.quiedeville.vulubu.core.api.Me
import org.quiedeville.vulubu.core.api.RefreshRequest
import org.quiedeville.vulubu.core.api.RegisterRequest
import org.quiedeville.vulubu.core.api.TokenPair
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.auth.SecureTokenStore

/** CPT-1 to CPT-3 and CPT-5: register, log in (password or Google) and out, forgotten password. */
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
        loggedIn(email)
    }

    /**
     * CPT-5: log in with a Google ID token. A new Google account first gets the error
     * `pseudo_required`; the same token is then sent again with the chosen pseudo.
     */
    suspend fun googleSignIn(idToken: String, pseudo: String? = null, language: String = "fr") {
        val result = api.googleSignIn(GoogleSignInRequest(idToken, pseudo?.trim(), language))
        tokens.save(TokenPair(result.access, result.refresh))
        // The e-mail address names the owner of the local data: without it, no login.
        val me = try {
            api.me()
        } catch (e: Exception) {
            tokens.clear()
            throw e
        }
        remember(me)
        onLoggedIn(me.email.trim().lowercase())
    }

    private suspend fun loggedIn(email: String) {
        val me = runCatching { api.me() }.getOrNull()
        if (me != null) remember(me)
        onLoggedIn((me?.email ?: email).trim().lowercase())
    }

    private fun remember(me: Me) {
        tokens.pseudo = me.pseudo
        tokens.defaultVisibility = me.defaultVisibility
        tokens.rememberWorkTypes(me.workTypes)
        tokens.rememberWorkTypesOrder(me.workTypesOrder)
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
