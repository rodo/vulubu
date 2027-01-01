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
    private val workTypesFlow = MutableStateFlow(readWorkTypes())
    private val workTypesOrderFlow = MutableStateFlow(readList(KEY_WORK_TYPES_ORDER))

    // In memory only: a "not chosen" kept from an earlier launch may be stale (chosen elsewhere).
    private val workTypesKnownFlow = MutableStateFlow(false)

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

    /**
     * Issue #146: the kinds of works of my vulubu (API values), as the server last said or as I
     * chose here and could not send yet ([workTypesPending]); null until chosen.
     */
    val workTypes: StateFlow<List<String>?> = workTypesFlow

    /** The server told me since the app started whether I chose: the carousel waits for it. */
    val workTypesKnown: StateFlow<Boolean> = workTypesKnownFlow

    /** My choice is not on the server yet (offline): it is sent again, and wins over the server. */
    val workTypesPending: Boolean get() = prefs.getBoolean(KEY_WORK_TYPES_PENDING, false)

    /** The pending choice is the carousel's: a choice made meanwhile elsewhere wins over it. */
    val workTypesFirst: Boolean get() = prefs.getBoolean(KEY_WORK_TYPES_FIRST, false)

    /** What the server says, unless a choice made here is still to be sent. */
    fun rememberWorkTypes(fromServer: List<String>?) {
        if (workTypesPending) return
        prefs.edit {
            putString(KEY_WORK_TYPES, fromServer?.joinToString(","))
        }
        workTypesFlow.value = fromServer
        workTypesKnownFlow.value = true
    }

    /** My choice, shown at once; [pending] until the server has it; [first] from the carousel. */
    fun chooseWorkTypes(types: List<String>, pending: Boolean, first: Boolean = false) {
        prefs.edit {
            putString(KEY_WORK_TYPES, types.joinToString(","))
            putBoolean(KEY_WORK_TYPES_PENDING, pending)
            putBoolean(KEY_WORK_TYPES_FIRST, pending && first)
        }
        workTypesFlow.value = types
        workTypesKnownFlow.value = true
    }

    private fun readWorkTypes(): List<String>? = readList(KEY_WORK_TYPES)

    private fun readList(key: String): List<String>? {
        val stored = prefs.getString(key, null) ?: return null
        return stored.split(',').filter { it.isNotBlank() }.ifEmpty { null }
    }

    /**
     * Issue #166: my order of the kinds of works (API values), as the server last said or as I
     * chose here and could not send yet ([workTypesOrderPending]); null for the catalogue's.
     */
    val workTypesOrder: StateFlow<List<String>?> = workTypesOrderFlow

    /** My order is not on the server yet (offline): it is sent again, and wins over the server. */
    val workTypesOrderPending: Boolean get() = prefs.getBoolean(KEY_WORK_TYPES_ORDER_PENDING, false)

    /** What the server says, unless an order chosen here is still to be sent. */
    fun rememberWorkTypesOrder(fromServer: List<String>?) {
        if (workTypesOrderPending) return
        prefs.edit { putString(KEY_WORK_TYPES_ORDER, fromServer?.joinToString(",")) }
        workTypesOrderFlow.value = fromServer
    }

    /** My order, shown at once; [pending] until the server has it. */
    fun chooseWorkTypesOrder(order: List<String>, pending: Boolean) {
        prefs.edit {
            putString(KEY_WORK_TYPES_ORDER, order.joinToString(","))
            putBoolean(KEY_WORK_TYPES_ORDER_PENDING, pending)
        }
        workTypesOrderFlow.value = order
    }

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
        workTypesFlow.value = null
        workTypesKnownFlow.value = false
        workTypesOrderFlow.value = null
    }

    companion object {
        private const val FILE = "vulubu_session"
        private const val KEY_ACCESS = "access"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_PSEUDO = "pseudo"
        private const val KEY_VISIBILITY = "default_visibility"
        private const val KEY_WORK_TYPES = "work_types"
        private const val KEY_WORK_TYPES_FIRST = "work_types_first"
        private const val KEY_WORK_TYPES_PENDING = "work_types_pending"
        private const val KEY_WORK_TYPES_ORDER = "work_types_order"
        private const val KEY_WORK_TYPES_ORDER_PENDING = "work_types_order_pending"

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
