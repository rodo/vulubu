package org.quiedeville.vulubu.ui.show

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.VenueDto
import org.quiedeville.vulubu.core.model.ShowKind
import org.quiedeville.vulubu.core.model.ShowRole

/**
 * Screen 15 (OEU-15): title, kind, synopsis, duration, URL; the people of the kind with
 * predictive input; the performances, at least one, each with its venue. A screen, not a dialog.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ShowFormScreen(
    state: ShowFormState,
    onEdit: ((ShowForm) -> ShowForm) -> Unit,
    onEditPerformance: (String, (PerformanceForm) -> PerformanceForm) -> Unit,
    onEditVenue: (VenueChoice) -> Unit,
    onAddPerformance: () -> Unit,
    onRemovePerformance: (String) -> Unit,
    suggestNames: suspend (String, String) -> List<String>,
    searchVenues: suspend (String) -> List<VenueDto>,
    onSave: () -> Unit,
    onBack: () -> Unit
) {
    val form = state.form
    val problems = if (state.showProblems) form.problems else emptySet()
    fun error(problem: ShowProblem, text: Int): Int? = text.takeIf { problem in problems }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.show_form_title)) },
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
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (form.datatourismeUuid != null) DatatourismeBanner(form.producer)
            Field(
                form.title,
                { v -> onEdit { it.copy(title = v.take(MAX_TITLE)) } },
                stringResource(R.string.field_title) + " *",
                "show-title",
                error(ShowProblem.TITLE, R.string.show_problem_title)
            )
            Text(stringResource(R.string.field_kind), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShowKind.entries.forEach { kind ->
                    FilterChip(
                        selected = form.kind == kind,
                        onClick = {
                            onEdit {
                                it.copy(
                                    kind = if (it.kind ==
                                        kind
                                    ) {
                                        null
                                    } else {
                                        kind
                                    }
                                )
                            }
                        },
                        label = { Text(stringResource(kind.label())) },
                        modifier = Modifier.testTag("kind-${kind.apiValue}")
                    )
                }
            }
            OutlinedTextField(
                form.synopsis,
                { v -> onEdit { it.copy(synopsis = v.take(MAX_SYNOPSIS)) } },
                label = { Text(stringResource(R.string.field_synopsis)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth().testTag("show-synopsis")
            )
            Field(
                form.duration,
                { v -> onEdit { it.copy(duration = v.filter(Char::isDigit).take(5)) } },
                stringResource(R.string.field_duration),
                "show-duration",
                error(ShowProblem.DURATION, R.string.show_problem_duration),
                KeyboardType.Number
            )
            Field(
                form.url,
                { v -> onEdit { it.copy(url = v.take(MAX_URL)) } },
                stringResource(R.string.field_show_url),
                "show-url",
                error(ShowProblem.URL, R.string.show_problem_url),
                KeyboardType.Uri
            )

            // The people of the kind: all of them while no kind is chosen (decision 33).
            form.roles.forEach { role ->
                NameListField(
                    label = stringResource(role.label()),
                    role = role,
                    names = form.names[role].orEmpty(),
                    onChange = { names -> onEdit { it.copy(names = it.names + (role to names)) } },
                    fetch = suggestNames
                )
            }
            SuggestField(
                value = form.company,
                onValueChange = { v -> onEdit { it.copy(company = v.take(MAX_TEXT)) } },
                label = stringResource(R.string.field_company),
                tag = "show-company",
                fetch = { suggestNames(ShowRole.COMPANY, it) },
                itemText = { it },
                onPick = { v -> onEdit { it.copy(company = v) } }
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                stringResource(R.string.performances_title) + " *",
                style = MaterialTheme.typography.titleMedium
            )
            if (ShowProblem.PERFORMANCE_MISSING in problems) {
                ErrorText(R.string.show_problem_performance)
            }
            form.performances.forEachIndexed { index, performance ->
                if (performance.fromDatatourisme && !performance.included) {
                    // A DATAtourisme date not kept: one line, checked to keep it (issue #79).
                    DateToCheck(index, performance) {
                        onEditPerformance(performance.id) { it.copy(included = true) }
                    }
                } else {
                    PerformanceCard(
                        index = index,
                        performance = performance,
                        problems = if (state.showProblems) performance.problems else emptySet(),
                        removable = !performance.fromDatatourisme && form.kept.size > 1,
                        onEdit = { transform -> onEditPerformance(performance.id, transform) },
                        onEditVenue = onEditVenue,
                        onRemove = { onRemovePerformance(performance.id) },
                        searchVenues = searchVenues,
                        contactName = form.contactName
                    )
                }
            }
            OutlinedButton(
                onClick = onAddPerformance,
                modifier = Modifier.testTag("performance-add")
            ) {
                Text(stringResource(R.string.performance_add))
            }

            if (problems.isNotEmpty()) ErrorText(R.string.show_problem_summary)
            Button(
                onClick = onSave,
                enabled = !state.saving,
                modifier = Modifier.fillMaxWidth().testTag("show-save")
            ) { Text(stringResource(R.string.action_next)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PerformanceCard(
    index: Int,
    performance: PerformanceForm,
    problems: Set<ShowProblem>,
    removable: Boolean,
    onEdit: ((PerformanceForm) -> PerformanceForm) -> Unit,
    onEditVenue: (VenueChoice) -> Unit,
    onRemove: () -> Unit,
    searchVenues: suspend (String) -> List<VenueDto>,
    contactName: String? = null
) {
    var datePicker by rememberSaveable { mutableStateOf(false) }
    var timePicker by rememberSaveable { mutableStateOf<String?>(null) }
    Card(Modifier.fillMaxWidth().testTag("performance-$index")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (performance.fromDatatourisme) {
                    Checkbox(
                        checked = true,
                        onCheckedChange = { onEdit { it.copy(included = false) } },
                        modifier = Modifier.testTag("performance-$index-include")
                    )
                }
                Text(
                    stringResource(R.string.performance_number, index + 1),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                if (removable) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.testTag("performance-$index-remove")
                    ) {
                        Icon(Icons.Filled.Delete, stringResource(R.string.performance_remove))
                    }
                }
            }
            VenueEditor(
                index = index,
                venue = performance.venue,
                problems = problems,
                onChoose = { venue -> onEdit { it.copy(venue = venue) } },
                onEditVenue = onEditVenue,
                searchVenues = searchVenues,
                contactName = contactName
            )
            Field(
                performance.hall,
                { v -> onEdit { it.copy(hall = v.take(MAX_TEXT)) } },
                stringResource(R.string.field_hall),
                "performance-$index-hall",
                null
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    datePicker = true
                }, modifier = Modifier.testTag("performance-$index-date")) {
                    Text(
                        performance.date?.let(::formatDate)
                            ?: stringResource(R.string.performance_no_date)
                    )
                }
                if (performance.date != null) {
                    TextButton(onClick = {
                        onEdit { it.copy(date = null, startsAt = null, endsAt = null) }
                    }) {
                        Text(stringResource(R.string.rating_clear))
                    }
                }
            }
            // A time needs a date, an end a start (decision 33): offered in that order.
            if (performance.date != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        timePicker = "start"
                    }, modifier = Modifier.testTag("performance-$index-start")) {
                        Text(
                            stringResource(
                                R.string.performance_starts,
                                performance.startsAt?.let(::formatTime) ?: "–"
                            )
                        )
                    }
                    if (performance.startsAt != null) {
                        OutlinedButton(onClick = {
                            timePicker = "end"
                        }, modifier = Modifier.testTag("performance-$index-end")) {
                            Text(
                                stringResource(
                                    R.string.performance_ends,
                                    performance.endsAt?.let(::formatTime) ?: "–"
                                )
                            )
                        }
                    }
                }
            }
            if (ShowProblem.TIME_NEEDS_DATE in
                problems
            ) {
                ErrorText(R.string.show_problem_time_needs_date)
            }
            if (ShowProblem.END_NEEDS_START in
                problems
            ) {
                ErrorText(R.string.show_problem_end_needs_start)
            }
        }
    }
    if (datePicker) {
        val initial = performance.date ?: LocalDate.now()
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay().toInstant(
                ZoneOffset.UTC
            ).toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { datePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { millis ->
                        val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        onEdit { it.copy(date = date) }
                    }
                    datePicker = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    datePicker = false
                }) { Text(stringResource(R.string.action_cancel)) }
            }
        ) { DatePicker(picker) }
    }
    timePicker?.let { which ->
        val current = if (which == "start") performance.startsAt else performance.endsAt
        val picker = rememberTimePickerState(
            initialHour = current?.hour ?: 20,
            initialMinute = current?.minute ?: 0,
            is24Hour = DateFormat.is24HourFormat(LocalContext.current)
        )
        AlertDialog(
            onDismissRequest = { timePicker = null },
            confirmButton = {
                TextButton(onClick = {
                    val time = LocalTime.of(picker.hour, picker.minute)
                    onEdit {
                        if (which ==
                            "start"
                        ) {
                            it.copy(startsAt = time)
                        } else {
                            it.copy(endsAt = time)
                        }
                    }
                    timePicker = null
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                Row {
                    if (current != null) {
                        TextButton(onClick = {
                            // Without a start, no end either.
                            onEdit {
                                if (which ==
                                    "start"
                                ) {
                                    it.copy(startsAt = null, endsAt = null)
                                } else {
                                    it.copy(endsAt = null)
                                }
                            }
                            timePicker = null
                        }) { Text(stringResource(R.string.rating_clear)) }
                    }
                    TextButton(onClick = {
                        timePicker = null
                    }) { Text(stringResource(R.string.action_cancel)) }
                }
            },
            text = { TimePicker(picker) }
        )
    }
}

/** OEU-17: a known venue picked by its name, or a new one typed here. */
@Composable
private fun VenueEditor(
    index: Int,
    venue: VenueChoice?,
    problems: Set<ShowProblem>,
    onChoose: (VenueChoice?) -> Unit,
    onEditVenue: (VenueChoice) -> Unit,
    searchVenues: suspend (String) -> List<VenueDto>,
    contactName: String? = null
) {
    if (venue == null) {
        var query by rememberSaveable(index) { mutableStateOf("") }
        SuggestField(
            value = query,
            onValueChange = { query = it.take(MAX_TEXT) },
            label = stringResource(R.string.venue_field) + " *",
            tag = "performance-$index-venue",
            fetch = searchVenues,
            itemText = { listOfNotNull(it.name, it.city).joinToString(", ") },
            onPick = { onChoose(VenueChoice.known(it)) },
            error = if (ShowProblem.VENUE_MISSING in
                problems
            ) {
                stringResource(R.string.show_problem_venue)
            } else {
                null
            },
            footer = {
                if (query.isNotBlank()) {
                    TextButton(
                        onClick = { onChoose(VenueChoice.new(query)) },
                        modifier = Modifier.testTag("performance-$index-venue-new")
                    ) { Text(stringResource(R.string.venue_new, query.trim())) }
                }
            }
        )
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.venue_field), style = MaterialTheme.typography.labelMedium)
            Text(
                listOfNotNull(
                    venue.name.ifBlank {
                        null
                    },
                    venue.city.ifBlank { null }
                ).joinToString(", ")
                    .ifEmpty { stringResource(R.string.venue_new_unnamed) },
                style = MaterialTheme.typography.bodyLarge
            )
        }
        TextButton(onClick = {
            onChoose(null)
        }, modifier = Modifier.testTag("performance-$index-venue-change")) {
            Text(stringResource(R.string.venue_change))
        }
    }
    if (!venue.known) {
        // A new venue: only the name is required (OEU-17); kept in every performance using it.
        Field(
            venue.name,
            { onEditVenue(venue.copy(name = it.take(MAX_TEXT))) },
            stringResource(R.string.venue_name) + " *",
            "performance-$index-venue-name",
            R.string.show_problem_venue_name.takeIf { ShowProblem.VENUE_NAME in problems }
        )
        // OEU-17: DATAtourisme gives no venue name; its contact is often the venue.
        if (venue.name.isBlank() && contactName != null) {
            AssistChip(
                onClick = { onEditVenue(venue.copy(name = contactName.take(MAX_TEXT))) },
                label = { Text(stringResource(R.string.venue_use_contact, contactName)) },
                modifier = Modifier.testTag("performance-$index-venue-contact")
            )
        }
        Field(venue.city, {
            onEditVenue(venue.copy(city = it.take(MAX_TEXT)))
        }, stringResource(R.string.venue_city), "performance-$index-venue-city", null)
        Field(
            venue.streetAddress,
            { onEditVenue(venue.copy(streetAddress = it.take(MAX_ADDRESS))) },
            stringResource(R.string.venue_address),
            "performance-$index-venue-address",
            null
        )
        Field(
            venue.postalCode,
            { onEditVenue(venue.copy(postalCode = it.take(10))) },
            stringResource(R.string.venue_postal_code),
            "performance-$index-venue-postal-code",
            R.string.show_problem_postal_code.takeIf { ShowProblem.VENUE_POSTAL_CODE in problems }
        )
        Field(
            venue.website,
            { onEditVenue(venue.copy(website = it.take(MAX_URL))) },
            stringResource(R.string.venue_website),
            "performance-$index-venue-website",
            R.string.show_problem_venue_website.takeIf { ShowProblem.VENUE_WEBSITE in problems },
            KeyboardType.Uri
        )
    }
}

/** What comes from DATAtourisme, what is left to fill, and the credit its licence asks for. */
@Composable
private fun DatatourismeBanner(producer: String?) {
    Card(Modifier.fillMaxWidth().testTag("datatourisme-banner")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.show_from_datatourisme),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                listOfNotNull(
                    stringResource(R.string.datatourisme_source),
                    producer,
                    stringResource(R.string.datatourisme_license)
                )
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/** A DATAtourisme date left out: its date and place, and a box to keep it. */
@Composable
private fun DateToCheck(index: Int, performance: PerformanceForm, onCheck: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = false, onCheckedChange = {
            onCheck()
        }, modifier = Modifier.testTag("performance-$index-include"))
        Text(
            listOfNotNull(
                whenText(performance.date, performance.startsAt, performance.endsAt)
                    ?: stringResource(R.string.performance_no_date),
                performance.venue?.let { v ->
                    listOf(v.name, v.city).filter { it.isNotBlank() }.joinToString(", ")
                }
                    ?.takeIf { it.isNotEmpty() }
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    tag: String,
    error: Int?,
    keyboard: KeyboardType = KeyboardType.Text
) {
    OutlinedTextField(
        value,
        onChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = error?.let { { Text(stringResource(it)) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth().testTag(tag)
    )
}

@Composable
private fun ErrorText(text: Int) {
    Text(
        stringResource(text),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall
    )
}
