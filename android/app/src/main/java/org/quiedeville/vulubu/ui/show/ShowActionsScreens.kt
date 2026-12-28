package org.quiedeville.vulubu.ui.show

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.VenueDto
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.ShowKind
import org.quiedeville.vulubu.core.model.ShowRole
import org.quiedeville.vulubu.data.repo.CatalogRepository
import org.quiedeville.vulubu.data.repo.ShowRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.UiError

/* OEU-18 (issue #80): what a reader adds to a show already in the catalogue, online only. */

data class AddPerformanceState(
    val form: PerformanceForm = PerformanceForm(),
    val showProblems: Boolean = false,
    val busy: Boolean = false,
    val error: UiError? = null,
    val done: Boolean = false
)

class AddPerformanceViewModel(private val shows: ShowRepository, private val workId: String) :
    ViewModel() {
    private val _state = MutableStateFlow(AddPerformanceState())
    val state: StateFlow<AddPerformanceState> = _state

    fun edit(transform: (PerformanceForm) -> PerformanceForm) =
        _state.update { it.copy(form = transform(it.form)) }

    fun editVenue(venue: VenueChoice) = edit { it.copy(venue = venue) }

    suspend fun searchVenues(query: String): List<VenueDto> = shows.searchVenues(query)

    fun save() {
        val state = _state.value
        if (state.busy) return
        if (state.form.problems.isNotEmpty()) {
            _state.update { it.copy(showProblems = true) }
            return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                // A duplicate (the same night, venue and time) answers with the existing one.
                shows.addPerformance(workId, state.form)
                _state.update { it.copy(busy = false, done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = UiError.from(e)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPerformanceScreen(
    state: AddPerformanceState,
    onEdit: ((PerformanceForm) -> PerformanceForm) -> Unit,
    onEditVenue: (VenueChoice) -> Unit,
    searchVenues: suspend (String) -> List<VenueDto>,
    onSave: () -> Unit,
    onBack: () -> Unit
) {
    ActionScaffold(R.string.performance_add, onBack) {
        Text(
            stringResource(R.string.performance_add_rule),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PerformanceCard(
            index = 0,
            performance = state.form,
            problems = if (state.showProblems) state.form.problems else emptySet(),
            removable = false,
            onEdit = onEdit,
            onEditVenue = onEditVenue,
            onRemove = {},
            searchVenues = searchVenues
        )
        ErrorText(state.error)
        Button(
            onClick = onSave,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().testTag("performance-save")
        ) { Text(stringResource(R.string.action_save)) }
    }
}

data class ShowDetailsState(
    val work: WorkDto? = null,
    val busy: Boolean = false,
    val saved: Boolean = false,
    val error: UiError? = null
) {
    val show get() = work?.showDetails()
}

class ShowDetailsViewModel(
    private val catalog: CatalogRepository,
    private val shows: ShowRepository,
    private val workId: String
) : ViewModel() {
    private val _state = MutableStateFlow(ShowDetailsState())
    val state: StateFlow<ShowDetailsState> = _state

    init {
        load()
    }

    fun load() = launch { _state.update { it.copy(work = catalog.work(workId), busy = false) } }

    fun save(names: Map<ShowRole, List<String>>, company: String, url: String) = launch {
        val work = shows.fillDetails(workId, names, company, url)
        _state.update { it.copy(work = work, busy = false, saved = true) }
    }

    suspend fun suggestNames(role: String, query: String): List<String> =
        shows.suggestNames(role, query)

    private fun launch(action: suspend () -> Unit) {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = UiError.from(e)) }
            }
        }
    }
}

/**
 * OEU-18: complete a show in my list, like screen 14 for a book: only the empty fields are
 * editable (the roles of its kind, the company, the page's URL); a filled one is for the moderators.
 */
@Composable
fun ShowDetailsScreen(
    state: ShowDetailsState,
    suggestNames: suspend (String, String) -> List<String>,
    onSave: (Map<ShowRole, List<String>>, String, String) -> Unit,
    onReport: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    var names by rememberSaveable { mutableStateOf(mapOf<ShowRole, List<String>>()) }
    var company by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    val show = state.show
    ActionScaffold(R.string.show_details_title, onBack) {
        ErrorText(state.error)
        if (show == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                if (state.busy) {
                    CircularProgressIndicator()
                } else {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                }
            }
            return@ActionScaffold
        }
        Text(state.work?.title.orEmpty(), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.show_details_rule),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val kind = ShowKind.fromApiValue(show.kind)
        ShowRole.entries.filter { it.allowedFor(kind) }.forEach { role ->
            val current = show.names(role)
            if (current.isNotEmpty()) {
                Filled(
                    stringResource(role.label()),
                    current.joinToString(", "),
                    "fill-${role.field}-filled"
                )
            } else {
                NameListField(
                    label = stringResource(role.label()),
                    role = role,
                    names = names[role].orEmpty(),
                    onChange = { names = names + (role to it) },
                    fetch = suggestNames
                )
            }
        }
        if (!show.company.isNullOrBlank()) {
            Filled(stringResource(R.string.field_company), show.company!!, "fill-company-filled")
        } else {
            OutlinedTextField(
                company,
                { company = it.take(MAX_TEXT) },
                label = { Text(stringResource(R.string.field_company)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("fill-company")
            )
        }
        val badUrl = url.isNotBlank() && !ShowForm.WEB_URL.matches(url.trim())
        if (!show.url.isNullOrBlank()) {
            Filled(stringResource(R.string.field_show_url), show.url!!, "fill-url-filled")
        } else {
            OutlinedTextField(
                url,
                { url = it.take(MAX_URL) },
                label = { Text(stringResource(R.string.field_show_url)) },
                singleLine = true,
                isError = badUrl,
                supportingText = if (badUrl) {
                    { Text(stringResource(R.string.show_problem_url)) }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth().testTag("fill-url")
            )
        }
        val anything =
            names.values.any { it.isNotEmpty() } || company.isNotBlank() || url.isNotBlank()
        Button(
            onClick = { onSave(names, company, url) },
            enabled = !state.busy && anything && !badUrl,
            modifier = Modifier.fillMaxWidth().testTag("fill-save")
        ) { Text(stringResource(R.string.action_save)) }
        TextButton(onClick = onReport, modifier = Modifier.testTag("report-work-info")) {
            Text(stringResource(R.string.action_report_wrong_info))
        }
    }
}

@Composable
private fun Filled(label: String, value: String, tag: String) {
    OutlinedTextField(
        value,
        {},
        readOnly = true,
        enabled = false,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth().testTag(tag)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionScaffold(title: Int, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(
                padding
            ).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) { content() }
    }
}
