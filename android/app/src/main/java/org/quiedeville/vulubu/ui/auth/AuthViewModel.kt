package org.quiedeville.vulubu.ui.auth

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.data.repo.AuthRepository
import org.quiedeville.vulubu.ui.common.UiError

data class AuthState(
    val busy: Boolean = false,
    val error: UiError? = null,
    /** The login was refused because the e-mail address is not verified yet. */
    val needsVerification: Boolean = false,
    /** Something was sent by e-mail (verification link or password reset). */
    val mailSent: Boolean = false,
    /** CPT-5: a new Google account, waiting for its pseudo (the ID token is kept meanwhile). */
    val googleToken: String? = null,
    /** CPT-5: Credential Manager could not give a Google account. */
    val googleUnavailable: Boolean = false
)

private const val TAG = "VulubuAuth"

class AuthViewModel(private val auth: AuthRepository) : ViewModel() {
    private val _state = MutableStateFlow(AuthState())
    val state: StateFlow<AuthState> = _state

    fun reset() {
        _state.value = AuthState()
    }

    fun login(email: String, password: String) = run {
        try {
            auth.login(email, password)
        } catch (e: Exception) {
            val error = UiError.from(e)
            _state.update {
                it.copy(
                    needsVerification =
                    (error as? UiError.Server)?.code == "email_not_verified"
                )
            }
            throw e
        }
    }

    /** CPT-5: get a Google ID token, then log in; a new account asks for a pseudo first. */
    fun google(fetchToken: suspend () -> String?) = run {
        _state.update { it.copy(googleUnavailable = false, googleToken = null) }
        val token = try {
            fetchToken()
        } catch (e: GoogleSignInUnavailable) {
            Log.w(TAG, "Credential Manager gave no Google token", e)
            _state.update { it.copy(googleUnavailable = true) }
            return@run
        } ?: return@run.also { Log.i(TAG, "Google sign-in cancelled") }
        // Never log the token itself.
        Log.i(TAG, "Google token received, calling the API")
        try {
            auth.googleSignIn(token)
        } catch (e: Exception) {
            val error = UiError.from(e)
            if ((error as? UiError.Server)?.code == "pseudo_required") {
                Log.i(TAG, "New Google account: asking for a pseudo")
                _state.update { it.copy(googleToken = token) }
                return@run
            }
            Log.w(TAG, "API refused the Google sign-in: $error", e)
            throw e
        }
    }

    fun googleCreate(pseudo: String, language: String) = run {
        val token = _state.value.googleToken ?: return@run
        auth.googleSignIn(token, pseudo, language)
        _state.update { it.copy(googleToken = null) }
    }

    fun googleCancel() {
        _state.update { it.copy(googleToken = null, error = null) }
    }

    fun register(email: String, password: String, pseudo: String, language: String) = run {
        auth.register(email, password, pseudo, language)
        _state.update { it.copy(mailSent = true) }
    }

    fun resetPassword(email: String) = run {
        auth.resetPassword(email)
        _state.update { it.copy(mailSent = true) }
    }

    fun resendVerification(email: String) = run {
        auth.resendVerification(email)
        _state.update { it.copy(mailSent = true, needsVerification = false) }
    }

    private fun run(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, mailSent = false) }
        viewModelScope.launch {
            try {
                block()
                _state.update { it.copy(busy = false) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update { it.copy(busy = false, error = UiError.from(e)) }
            }
        }
    }
}
