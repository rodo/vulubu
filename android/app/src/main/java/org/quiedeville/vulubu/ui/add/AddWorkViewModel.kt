package org.quiedeville.vulubu.ui.add

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.LookupResult
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.Isbn
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.repo.CatalogRepository
import org.quiedeville.vulubu.data.repo.ManualWork
import org.quiedeville.vulubu.data.repo.ShowRepository
import org.quiedeville.vulubu.ui.common.UiError

data class AddWorkState(
    val type: WorkType? = null,
    val busy: Boolean = false,
    val result: LookupResult? = null,
    val error: UiError? = null,
    val invalidIsbn: Boolean = false,
    /** A scanned barcode that is not a book (OEU-3, rule 3). */
    val notABook: Boolean = false,
    /** The work to write an entry for; the screen navigates, then calls [AddWorkViewModel.consumePicked]. */
    val picked: String? = null,
    val isbn13: String? = null,
    /** Issue #17: the video was shared from another app; its only result is picked at once. */
    val autoPick: Boolean = false,
    val videoUrl: String = "",
    /** OEU-14: a DATAtourisme result was prepared; the screen opens screen 15 on it. */
    val showFormReady: Boolean = false
)

/** OEU-1 to OEU-6: choose a type, search, scan, pick a result or type the work. */
class AddWorkViewModel(
    private val catalog: CatalogRepository,
    initialType: WorkType?,
    sharedUrl: String? = null,
    private val shows: ShowRepository? = null
) : ViewModel() {
    private val _state = MutableStateFlow(
        AddWorkState(type = if (sharedUrl != null) WorkType.VIDEO else initialType)
    )
    val state: StateFlow<AddWorkState> = _state

    init {
        if (sharedUrl != null) searchVideo(sharedUrl, autoPick = true)
    }

    fun chooseType(type: WorkType?) {
        _state.value = AddWorkState(type = type)
    }

    fun search(title: String, author: String) {
        val type = _state.value.type ?: return
        if (title.isBlank()) return
        lookup(type, title, author, null)
    }

    /** Issue #17: a video is found by its URL only. */
    fun searchVideo(url: String, autoPick: Boolean = false) {
        if (url.isBlank()) return
        _state.update {
            it.copy(
                invalidIsbn = false,
                notABook = false,
                isbn13 = null,
                autoPick = autoPick,
                videoUrl = url
            )
        }
        run {
            val result = catalog.lookupVideo(url)
            val single = (result.local.size + result.external.size) == 1
            if (autoPick && single) {
                val picked = result.local.firstOrNull()?.let { catalog.keep(it) }
                    ?: catalog.pick(result.external.first(), null)
                _state.update { it.copy(result = result, picked = picked) }
            } else {
                _state.update { it.copy(result = result) }
            }
        }
    }

    /** OEU-14: a show by a part of its title (2 characters at least) and a town. */
    fun searchShow(title: String, city: String) {
        if (title.trim().length < 2 || city.isBlank()) return
        _state.update { it.copy(invalidIsbn = false, notABook = false, isbn13 = null) }
        run {
            val result = catalog.lookupShow(title, city)
            _state.update { it.copy(result = result) }
        }
    }

    /**
     * A show result: one already in the catalogue opens the entry form; a DATAtourisme one
     * prefills screen 15, checked and completed before saving.
     */
    fun pickShow(candidate: CandidateDto) = run {
        val existing = candidate.workId
        if (existing != null) {
            _state.update { it.copy(picked = catalog.keep(catalog.work(existing))) }
        } else {
            shows?.offer(shows.prepare(candidate))
            _state.update { it.copy(showFormReady = true) }
        }
    }

    fun consumeShowForm() {
        _state.update { it.copy(showFormReady = false) }
    }

    fun searchIsbn(text: String) {
        val isbn = Isbn.toIsbn13(text)
        if (isbn == null) {
            _state.update { it.copy(invalidIsbn = true, notABook = false) }
            return
        }
        lookup(WorkType.BOOK, null, null, isbn)
    }

    fun scanned(code: String) {
        val isbn = Isbn.fromBarcode(code)
        if (isbn == null) {
            _state.update { it.copy(notABook = true, invalidIsbn = false) }
            return
        }
        lookup(WorkType.BOOK, null, null, isbn)
    }

    fun pick(work: WorkDto) = run { _state.update { it.copy(picked = catalog.keep(work)) } }

    fun pick(candidate: CandidateDto) = run {
        _state.update { it.copy(picked = catalog.pick(candidate, it.isbn13)) }
    }

    fun createManual(work: ManualWork) = run {
        _state.update { it.copy(picked = catalog.createManual(work)) }
    }

    fun consumePicked() {
        _state.update { it.copy(picked = null) }
    }

    private fun lookup(type: WorkType, title: String?, author: String?, isbn13: String?) {
        _state.update { it.copy(invalidIsbn = false, notABook = false, isbn13 = isbn13) }
        run {
            val result = catalog.lookup(type, title, author, isbn13)
            _state.update { it.copy(result = result) }
        }
    }

    private fun run(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
                _state.update { it.copy(busy = false) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _state.update { it.copy(busy = false, error = UiError.from(e)) }
            }
        }
    }
}
