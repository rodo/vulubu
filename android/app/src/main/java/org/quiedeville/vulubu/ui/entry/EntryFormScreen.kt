package org.quiedeville.vulubu.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.BookFormat
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.LanguageVersion
import org.quiedeville.vulubu.core.model.Medium
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.core.model.Visibility
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.ui.common.RatingInput
import org.quiedeville.vulubu.ui.common.RatingKind
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.common.label
import org.quiedeville.vulubu.ui.show.formatDate
import org.quiedeville.vulubu.ui.show.parseDate
import org.quiedeville.vulubu.ui.show.text

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EntryFormScreen(
    state: EntryFormState,
    isNew: Boolean,
    onEdit: ((EntryForm) -> EntryForm) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit
) {
    val work = state.work
    val type = state.type
    val form = state.form
    var datePicker by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (isNew) R.string.form_title_new else R.string.form_title_edit
                        )
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, stringResource(R.string.action_cancel))
                    }
                },
                actions = {
                    TextButton(
                        onClick = onSave,
                        enabled = state.canSave,
                        modifier = Modifier.testTag("save")
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            )
        }
    ) { padding ->
        if (work == null || type == null) return@Scaffold
        Column(
            Modifier.padding(
                padding
            ).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WorkArtwork(
                    type,
                    work.title,
                    work.people.firstOrNull(),
                    work.localArtwork,
                    work.thumbnailUrl ?: work.artworkUrl,
                    Modifier.width(56.dp),
                    width = 56.dp
                )
                Column {
                    Text(
                        work.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = listOfNotNull(
                        work.people.firstOrNull(),
                        work.year?.toString()
                    ).joinToString(" · ")
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            Section(stringResource(R.string.form_status)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EntryStatus.entries.forEach { s ->
                        FilterChip(form.status == s, {
                            onEdit { it.copy(status = s) }
                        }, { Text(stringResource(s.label(type))) })
                    }
                }
            }

            // No end date while the work is still to read or watch; optional otherwise.
            if (form.status != EntryStatus.PLANNED) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = {
                        datePicker = true
                    }, modifier = Modifier.testTag("date")) {
                        Icon(Icons.Filled.DateRange, null)
                        Text(
                            form.finishedOn?.let {
                                stringResource(R.string.form_finished_on, it.toString())
                            }
                                ?: stringResource(R.string.form_no_date),
                            Modifier.padding(start = 8.dp)
                        )
                    }
                    if (form.finishedOn != null) {
                        TextButton(
                            onClick = { onEdit { it.copy(finishedOn = null) } },
                            modifier = Modifier.testTag("clear-date")
                        ) { Text(stringResource(R.string.rating_clear)) }
                    }
                }
            }

            Section(stringResource(R.string.rating_objective)) {
                RatingInput(RatingKind.OBJECTIVE, form.ratingObjective) { v ->
                    onEdit { it.copy(ratingObjective = v) }
                }
                RatingHelp(R.string.rating_objective_help)
            }
            Section(stringResource(R.string.rating_personal)) {
                RatingInput(RatingKind.PERSONAL, form.ratingPersonal) { v ->
                    onEdit { it.copy(ratingPersonal = v) }
                }
                RatingHelp(R.string.rating_personal_help)
            }

            when (type) {
                WorkType.BOOK -> Section(stringResource(R.string.form_format)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BookFormat.entries.forEach { f ->
                            FilterChip(form.bookFormat == f, {
                                onEdit {
                                    it.copy(
                                        bookFormat = if (it.bookFormat ==
                                            f
                                        ) {
                                            null
                                        } else {
                                            f
                                        }
                                    )
                                }
                            }, { Text(stringResource(f.label())) })
                        }
                    }
                }
                // No type-specific field for a video (issue #17).
                WorkType.VIDEO -> Unit
                WorkType.SHOW -> PerformanceSection(state, onEdit)
                WorkType.FILM, WorkType.SERIES -> {
                    Section(stringResource(R.string.form_medium)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Medium.forType(type).forEach { m ->
                                FilterChip(form.medium == m, {
                                    onEdit {
                                        it.copy(
                                            medium = if (it.medium ==
                                                m
                                            ) {
                                                null
                                            } else {
                                                m
                                            }
                                        )
                                    }
                                }, { Text(stringResource(m.label())) })
                            }
                        }
                    }
                    // Issue #139: where I watched it, a new viewing of the work on save.
                    if (form.medium == Medium.STREAMING) {
                        Section(stringResource(R.string.form_platform)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StreamingPlatform.entries.forEach { p ->
                                    FilterChip(
                                        form.platform == p,
                                        {
                                            onEdit {
                                                it.copy(
                                                    platform = if (it.platform ==
                                                        p
                                                    ) {
                                                        null
                                                    } else {
                                                        p
                                                    }
                                                )
                                            }
                                        },
                                        { Text(p.label()) },
                                        Modifier.testTag("platform-${p.apiValue}")
                                    )
                                }
                            }
                            Text(
                                stringResource(R.string.form_platform_help),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Section(stringResource(R.string.form_version)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LanguageVersion.entries.forEach { v ->
                                FilterChip(
                                    form.languageVersion == v,
                                    {
                                        onEdit {
                                            it.copy(
                                                languageVersion = if (it.languageVersion ==
                                                    v
                                                ) {
                                                    null
                                                } else {
                                                    v
                                                }
                                            )
                                        }
                                    },
                                    { Text(stringResource(v.label())) }
                                )
                            }
                        }
                    }
                }
            }
            if (type == WorkType.SERIES) {
                OutlinedTextField(
                    form.seasons,
                    { v -> onEdit { it.copy(seasons = v) } },
                    label = { Text(stringResource(R.string.form_seasons)) },
                    supportingText = {
                        Text(
                            if (!state.seasonsValid) {
                                stringResource(R.string.form_seasons_invalid)
                            } else {
                                state.seasonCount?.let {
                                    stringResource(R.string.form_seasons_help_count, it)
                                }
                                    ?: stringResource(R.string.form_seasons_help)
                            }
                        )
                    },
                    isError = !state.seasonsValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("seasons")
                )
            }

            OutlinedTextField(
                form.review,
                { v -> onEdit { it.copy(review = v) } },
                label = { Text(stringResource(R.string.form_review)) },
                supportingText = {
                    Text(
                        stringResource(R.string.form_review_help) +
                            " · ${form.review.length} / ${EntryFormState.MAX_REVIEW}"
                    )
                },
                isError = form.review.length > EntryFormState.MAX_REVIEW,
                minLines = 3,
                modifier = Modifier.fillMaxWidth().testTag("review")
            )
            // Decision 20: what others see of the entry, when its visibility lets them.
            OutlinedTextField(
                form.sharedNote,
                { v -> onEdit { it.copy(sharedNote = v) } },
                label = { Text(stringResource(R.string.form_shared_note)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (form.visibility == Visibility.PRIVATE) {
                                R.string.form_shared_note_private
                            } else {
                                R.string.form_shared_note_help
                            }
                        ) + " · ${form.sharedNote.length} / ${EntryFormState.MAX_REVIEW}"
                    )
                },
                isError = form.sharedNote.length > EntryFormState.MAX_REVIEW,
                minLines = 2,
                modifier = Modifier.fillMaxWidth().testTag("shared-note")
            )
            OutlinedTextField(
                form.quote,
                { v -> onEdit { it.copy(quote = v) } },
                label = { Text(stringResource(R.string.form_quote)) },
                supportingText = { Text("${form.quote.length} / ${EntryFormState.MAX_QUOTE}") },
                isError = form.quote.length > EntryFormState.MAX_QUOTE,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                form.tags,
                { v -> onEdit { it.copy(tags = v) } },
                label = { Text(stringResource(R.string.form_tags)) },
                supportingText = {
                    Text(
                        stringResource(
                            if (state.tagsValid) {
                                R.string.field_comma_separated
                            } else {
                                R.string.form_tags_invalid
                            }
                        )
                    )
                },
                isError = !state.tagsValid,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("tags")
            )
            val current = form.tagList().map { it.lowercase() }.toSet()
            val suggestions = state.existingTags.filter { it.lowercase() !in current }
            if (suggestions.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestions.take(12).forEach { tag ->
                        FilterChip(false, {
                            onEdit { it.copy(tags = (it.tagList() + tag).joinToString(", ")) }
                        }, { Text(tag) })
                    }
                }
            }

            Section(stringResource(R.string.form_visibility)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Visibility.entries.forEach { v ->
                        FilterChip(form.visibility == v, {
                            onEdit { it.copy(visibility = v) }
                        }, { Text(stringResource(v.label())) })
                    }
                }
            }

            Button(onClick = onSave, enabled = state.canSave, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_save))
            }
        }
    }

    if (datePicker) {
        val today = LocalDate.now()
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = (form.finishedOn ?: today).atStartOfDay(
                ZoneOffset.UTC
            ).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = !Instant.ofEpochMilli(
                    utcTimeMillis
                ).atZone(ZoneOffset.UTC).toLocalDate().isAfter(today)

                override fun isSelectableYear(year: Int) = year <= today.year
            }
        )
        DatePickerDialog(
            onDismissRequest = { datePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { ms ->
                        val date = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        onEdit { it.copy(finishedOn = date) }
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
}

/**
 * Issue #79: the performance I saw, among the show's. A past dated one proposes its date as
 * the end date, without forcing it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PerformanceSection(state: EntryFormState, onEdit: ((EntryForm) -> EntryForm) -> Unit) {
    val form = state.form
    Section(stringResource(R.string.form_performance)) {
        if (state.performances.isEmpty()) {
            Text(
                stringResource(R.string.form_performance_none),
                style = MaterialTheme.typography.bodySmall
            )
        }
        state.performances.forEach { item ->
            val id = item.performance.id
            FilterChip(
                selected = form.performanceId == id,
                onClick = {
                    onEdit {
                        it.copy(
                            performanceId = if (it.performanceId ==
                                id
                            ) {
                                null
                            } else {
                                id
                            }
                        )
                    }
                },
                label = {
                    Text(
                        item.text() + if (item.performance.canceled) {
                            " · " + stringResource(R.string.performance_canceled)
                        } else {
                            ""
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth().testTag("performance-$id")
            )
        }
        val date = state.performances.firstOrNull { it.performance.id == form.performanceId }
            ?.performance?.startsOn?.let(::parseDate)
        if (date != null && !date.isAfter(LocalDate.now()) && form.finishedOn != date) {
            AssistChip(
                onClick = {
                    onEdit {
                        it.copy(
                            status = if (it.status ==
                                EntryStatus.PLANNED
                            ) {
                                EntryStatus.FINISHED
                            } else {
                                it.status
                            },
                            finishedOn = date
                        )
                    }
                },
                label = {
                    Text(stringResource(R.string.form_performance_use_date, formatDate(date)))
                },
                modifier = Modifier.testTag("performance-use-date")
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        content()
    }
}

/** One line under each rating row: what this rating is about (§ 3.5). */
@Composable
private fun RatingHelp(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
