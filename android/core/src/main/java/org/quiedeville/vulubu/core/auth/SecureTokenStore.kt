package org.quiedeville.vulubu.core.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.quiedeville.vulubu.core.api.TokenPair
import org.quiedeville.vulubu.core.api.TokenStore

/**
 * JWT pair and session values, encrypted with a key of the Android Keystore
 * (specifications.md § 6.1). Never in the backup (allowBackup=false).
 */
class SecureTokenStore(private val prefs: SharedPreferences) : TokenStore {
    private val loggedIn = MutableStateFlow(prefs.getString(KEY_REFRESH, null) != null)

    /** True while a refresh token is stored. */
    val isLoggedIn: StateFlow<Boolean> = loggedIn

    override val access: String? get() = prefs.getString(KEY_ACCESS, null)
    override val refresh: String? get() = prefs.getString(KEY_REFRESH, null)

    var pseudo: String?
        get() = prefs.getString(KEY_PSEUDO, null)
        set(value) = prefs.edit { putString(KEY_PSEUDO, value) }

    /** Visibility of a new entry: the profile's default (private by default). */
    var defaultVisibility: String
        // "followers" was stored before decision 34: the same level, now "friends".
        get() = when (val stored = prefs.getString(KEY_VISIBILITY, null)) {
            null -> "private"
            "followers" -> "friends"
            else -> stored
        }
        set(value) = prefs.edit { putString(KEY_VISIBILITY, value) }

    override fun save(tokens: TokenPair) {
        prefs.edit {
            putString(KEY_ACCESS, tokens.access)
            putString(KEY_REFRESH, tokens.refresh)
        }
        loggedIn.value = true
    }

    override fun clear() {
        prefs.edit { clear() }
        loggedIn.value = false
    }

    companion object {
        private const val FILE = "vulubu_session"
        private const val KEY_ACCESS = "access"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_PSEUDO = "pseudo"
        private const val KEY_VISIBILITY = "default_visibility"

        fun create(context: Context): SecureTokenStore {
            val key = MasterKey.Builder(
                context
            ).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            val prefs = EncryptedSharedPreferences.create(
                context,
                FILE,
                key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            return SecureTokenStore(prefs)
        }
    }
}
