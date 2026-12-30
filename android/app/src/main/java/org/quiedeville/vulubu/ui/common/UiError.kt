package org.quiedeville.vulubu.ui.common

import java.io.IOException
import org.quiedeville.vulubu.core.api.apiError
import retrofit2.HttpException

/** A failed call, as the screens show it. */
sealed interface UiError {
    data object Network : UiError

    /** A message written by the server, already in the user's language. */
    data class Server(val code: String, val message: String) : UiError

    data object Unknown : UiError

    companion object {
        fun from(e: Throwable): UiError = when (e) {
            is IOException -> Network
            is HttpException -> e.apiError()?.let { Server(it.code, it.message) } ?: Unknown
            else -> Unknown
        }
    }
}
