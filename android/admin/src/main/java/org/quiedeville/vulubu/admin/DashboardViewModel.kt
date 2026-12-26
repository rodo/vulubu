package org.quiedeville.vulubu.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.core.api.AdminStats
import org.quiedeville.vulubu.core.api.MissingArtwork
import retrofit2.HttpException

enum class Period(val api: String) { WEEK("7d"), MONTH("30d"), YEAR("365d") }

enum class AdminError { NETWORK, CREDENTIALS, NOT_STAFF, UNKNOWN }

data class AdminState(
    val busy: Boolean = false,
    val error: AdminError? = null,
    val period: Period = Period.MONTH,
    val stats: AdminStats? = null,
    /** ADM-3: missing or failed artwork; a retried work leaves the list. */
    val missing: List<MissingArtwork> = emptyList()
)

fun adminError(e: Throwable): AdminError = when {
    e is NotStaffException -> AdminError.NOT_STAFF
    e is IOException -> AdminError.NETWORK
    e is HttpException && e.code() == 403 -> AdminError.NOT_STAFF
    e is HttpException && e.code() in setOf(400, 401) -> AdminError.CREDENTIALS
    else -> AdminError.UNKNOWN
}

class AdminViewModel(private val session: AdminSession) : ViewModel() {
    private val _state = MutableStateFlow(AdminState())
    val state: StateFlow<AdminState> = _state
    val isLoggedIn = session.isLoggedIn

    fun login(email: String, password: String) = run {
        session.login(email, password)
        load()
    }

    fun logout() = run {
        session.logout()
        _state.update { AdminState() }
    }

    fun setPeriod(period: Period) {
        _state.update { it.copy(period = period) }
        refresh()
    }

    fun refresh() = run { load() }

    fun retryArtwork(workId: String) = run {
        session.retryArtwork(workId)
        _state.update { s -> s.copy(missing = s.missing.filter { it.workId != workId }) }
    }

    private suspend fun load() {
        val stats = session.stats(_state.value.period.api)
        val missing = session.missingArtwork()
        _state.update { it.copy(stats = stats, missing = missing) }
    }

    private fun run(block: suspend () -> Unit) {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
                _state.update { it.copy(busy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = adminError(e)
                // A demoted account loses the dashboard at once.
                if (error == AdminError.NOT_STAFF) runCatching { session.logout() }
                _state.update { it.copy(busy = false, error = error) }
            }
        }
    }
}
