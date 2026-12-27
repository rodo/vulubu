package org.quiedeville.vulubu.ui.show

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.core.api.VenueDto
import org.quiedeville.vulubu.data.repo.ShowRepository

data class ShowFormState(
    val form: ShowForm = ShowForm(),
    /** Problems are shown once the user tried to save. */
    val showProblems: Boolean = false,
    val saving: Boolean = false,
    /** The show created; the screen opens a new entry on it. */
    val saved: String? = null
)

/** Screen 15 (OEU-15 to OEU-17): a show typed by hand, saved offline too. */
class ShowFormViewModel(private val shows: ShowRepository, draft: ShowForm? = null) : ViewModel() {
    private val _state = MutableStateFlow(ShowFormState(form = draft ?: ShowForm()))
    val state: StateFlow<ShowFormState> = _state

    fun edit(transform: (ShowForm) -> ShowForm) {
        _state.update { it.copy(form = transform(it.form)) }
    }

    fun editPerformance(id: String, transform: (PerformanceForm) -> PerformanceForm) =
        edit { form ->
            form.copy(
                performances = form.performances.map {
                    if (it.id ==
                        id
                    ) {
                        transform(it)
                    } else {
                        it
                    }
                }
            )
        }

    /** Another performance, in the venue of the last one: a show often plays several nights. */
    fun addPerformance() = edit { form ->
        form.copy(
            performances =
            form.performances + PerformanceForm(venue = form.performances.lastOrNull()?.venue)
        )
    }

    /** A new venue's fields, the same in every performance that uses it. */
    fun editVenue(venue: VenueChoice) = edit { form ->
        form.copy(
            performances = form.performances.map {
                if (it.venue?.id ==
                    venue.id
                ) {
                    it.copy(venue = venue)
                } else {
                    it
                }
            }
        )
    }

    fun removePerformance(id: String) = edit { form ->
        form.copy(performances = form.performances.filterNot { it.id == id })
    }

    suspend fun suggestNames(role: String, query: String): List<String> =
        shows.suggestNames(role, query)

    suspend fun searchVenues(query: String): List<VenueDto> = shows.searchVenues(query)

    fun save() {
        val state = _state.value
        if (state.saving) return
        if (!state.form.valid) {
            _state.update { it.copy(showProblems = true) }
            return
        }
        _state.update { it.copy(saving = true, showProblems = true) }
        viewModelScope.launch {
            val id = shows.create(state.form)
            _state.update { it.copy(saving = false, saved = id) }
        }
    }
}
