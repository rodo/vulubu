package org.quiedeville.vulubu.ui.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A list loaded page by page with an opaque cursor (feed, user page, reviews). */
data class Paged<T>(
    val items: List<T> = emptyList(),
    val next: String? = null,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: UiError? = null
) {
    val canLoadMore: Boolean get() = loaded && next != null && !loading
}

class Pager<T>(
    private val scope: CoroutineScope,
    private val fetch: suspend (cursor: String?) -> Pair<List<T>, String?>
) {
    private val _state = MutableStateFlow(Paged<T>())
    val state: StateFlow<Paged<T>> = _state
    private var job: Job? = null

    /** Starts again from the first page. */
    fun refresh() {
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = scope.launch { load(null, replace = true) }
    }

    fun loadMore() {
        val current = _state.value
        if (!current.canLoadMore) return
        _state.update { it.copy(loading = true, error = null) }
        job = scope.launch { load(current.next, replace = false) }
    }

    fun update(transform: (T) -> T) {
        _state.update { it.copy(items = it.items.map(transform)) }
    }

    private suspend fun load(cursor: String?, replace: Boolean) {
        try {
            val (items, next) = fetch(cursor)
            _state.update {
                Paged(
                    items = if (replace) items else it.items + items,
                    next = next,
                    loading = false,
                    loaded = true
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, loaded = true, error = UiError.from(e)) }
        }
    }
}
