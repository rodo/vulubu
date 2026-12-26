package org.quiedeville.vulubu.ui.entries

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.data.repo.AuthRepository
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
    private val auth: AuthRepository,
    private val requestSync: () -> Unit
) : ViewModel() {
    private val query = MutableStateFlow(EntryQuery())

    val state: StateFlow<EntryListState> = combine(
        entries.observeAll(),
        query,
        entries.observeTags(),
        entries.observeUnsynced()
    ) { all, q, tags, unsynced ->
        EntryListState(true, all, q.apply(all), q, tags, unsynced)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EntryListState())

    fun update(transform: (EntryQuery) -> EntryQuery) {
        query.value = transform(query.value)
    }

    fun refresh() = requestSync()

    fun logout() {
        viewModelScope.launch { auth.logout() }
    }
}
