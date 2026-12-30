package org.quiedeville.vulubu.ui.entries

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.data.repo.EntryRepository

data class EntryListState(
    val loaded: Boolean = false,
    val all: List<EntryWithWork> = emptyList(),
    val shown: List<EntryWithWork> = emptyList(),
    val query: EntryQuery = EntryQuery(),
    val tags: List<String> = emptyList(),
    val unsynced: Int = 0
)

class EntryListViewModel(
    private val entries: EntryRepository,
    private val requestSync: () -> Unit,
    /** Issue #96: the pressed type buttons, kept on the phone; none in some tests. */
    private val types: EntryTypesStore? = null
) : ViewModel() {
    private val query = MutableStateFlow(EntryQuery(types = types?.load() ?: ALL_TYPES))

    val state: StateFlow<EntryListState> = combine(
        entries.observeAll(),
        query,
        entries.observeTags(),
        entries.observeUnsynced()
    ) { all, q, tags, unsynced ->
        EntryListState(true, all, q.apply(all), q, tags, unsynced)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EntryListState())

    fun update(transform: (EntryQuery) -> EntryQuery) {
        val before = query.value
        val after = transform(before)
        query.value = after
        if (after.types != before.types) types?.save(after.types)
    }

    fun refresh() = requestSync()
}
