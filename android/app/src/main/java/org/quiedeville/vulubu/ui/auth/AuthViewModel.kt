package org.quiedeville.vulubu.ui.auth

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
    val mailSent: Boolean = false
)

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
