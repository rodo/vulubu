package org.quiedeville.vulubu.ui.entries

import android.content.SharedPreferences
import androidx.core.content.edit
import org.quiedeville.vulubu.core.model.WorkType

/**
 * Issue #96: the type buttons pressed in "My entries", kept on the phone (not on the server)
 * across restarts. All of them the first time, and whenever nothing valid is stored.
 */
class EntryTypesStore(private val prefs: SharedPreferences) {
    fun load(): Set<WorkType> {
        val stored = prefs.getString(KEY, null) ?: return ALL_TYPES
        val types = stored.split(',').mapNotNull { value ->
            WorkType.entries.firstOrNull { it.apiValue == value }
        }.toSet()
        return types.ifEmpty { ALL_TYPES }
    }

    fun save(types: Set<WorkType>) {
        prefs.edit { putString(KEY, types.joinToString(",") { it.apiValue }) }
    }

    companion object {
        const val FILE = "vulubu_ui"
        private const val KEY = "entry_types"
    }
}
