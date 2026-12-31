package org.quiedeville.vulubu.ui.entries

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import org.quiedeville.vulubu.core.model.WorkType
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
    private val types: EntryTypesStore? = null,
    /** Issue #146: the kinds of works of my vulubu; my other entries are hidden, never deleted. */
    myTypes: Flow<List<WorkType>> = flowOf(WorkType.entries.toList())
) : ViewModel() {
    private val query = MutableStateFlow(EntryQuery(types = types?.load() ?: ALL_TYPES))
    private val mine = myTypes.stateIn(viewModelScope, SharingStarted.Eagerly, WorkType.entries)

    val state: StateFlow<EntryListState> = combine(
        entries.observeAll(),
        query,
        entries.observeTags(),
        entries.observeUnsynced(),
        mine
    ) { all, q, tags, unsynced, mine ->
        val visible = all.filter { item -> mine.any { it.apiValue == item.entry.workType } }
        val shown = q.within(mine)
        EntryListState(true, visible, shown.apply(visible), shown, tags, unsynced)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EntryListState())

    /** Acts on the query as shown, among my kinds of works (issue #146). */
    fun update(transform: (EntryQuery) -> EntryQuery) {
        val before = query.value
        val after = transform(before.within(mine.value))
        query.value = after
        if (after.types != before.types) types?.save(after.types)
    }

    fun refresh() = requestSync()
}
