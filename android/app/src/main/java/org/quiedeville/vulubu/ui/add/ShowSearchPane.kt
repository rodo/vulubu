package org.quiedeville.vulubu.ui.add

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.ShowKind
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.show.formatDate
import org.quiedeville.vulubu.ui.show.label
import org.quiedeville.vulubu.ui.show.parseDate
import org.quiedeville.vulubu.ui.show.placeText

/** Dates shown under a result: the next ones. */
private const val NEXT_DATES = 3

/**
 * Screen 3 for a show (OEU-14): a part of the title and the town, both required; results with
 * kind, place and next dates; "can't find it? enter it by hand" opens screen 15.
 */
@Composable
internal fun ShowSearchPane(
    state: AddWorkState,
    onSearch: (String, String) -> Unit,
    onPickWork: (WorkDto) -> Unit,
    onPickCandidate: (CandidateDto) -> Unit,
    onManual: () -> Unit
) {
    var title by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("") }
    val canSearch = title.trim().length >= 2 && city.isNotBlank() && !state.busy
    LazyColumn(Modifier.fillMaxSize().testTag("search-results")) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    title,
                    { title = it.take(200) },
                    label = { Text(stringResource(R.string.field_title) + " *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth().testTag("show-search-title")
                )
                OutlinedTextField(
                    city,
                    { city = it.take(200) },
                    label = { Text(stringResource(R.string.field_town) + " *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (canSearch) onSearch(title, city)
                    }),
                    modifier = Modifier.fillMaxWidth().testTag("show-search-city")
                )
                Button(
                    onClick = { onSearch(title, city) },
                    enabled = canSearch,
                    modifier = Modifier.fillMaxWidth().testTag("show-search")
                ) {
                    Icon(Icons.Filled.Search, null)
                    Text(stringResource(R.string.action_search), Modifier.padding(start = 8.dp))
                }
                ErrorText(state.error)
                if (state.result?.providersFailed == true) {
                    // The local results answer alone (issue #77).
                    Text(
                        stringResource(R.string.show_datatourisme_down),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("datatourisme-down")
                    )
                }
            }
        }
        val result = state.result
        if (result != null) {
            items(result.local, key = { "w-" + it.id }) { work ->
                val next = work.performances.filter { upcoming(it.startsOn) }
                ShowResult(
                    title = work.title,
                    kind = kindOf(work.details),
                    place = (next.firstOrNull() ?: work.performances.firstOrNull())?.let {
                        placeText(it.venue.name, it.venue.city, null)
                    },
                    dates = next.mapNotNull { parseDate(it.startsOn) },
                    catalogued = true,
                    tag = "show-result-${work.id}"
                ) { onPickWork(work) }
                HorizontalDivider()
            }
            items(result.external, key = { "c-" + it.provider + it.externalId }) { c ->
                val next = c.performances.filter { upcoming(it.startsOn) }
                ShowResult(
                    title = c.title,
                    kind = kindOf(c.details),
                    place = (next.firstOrNull() ?: c.performances.firstOrNull())?.place?.let {
                        listOfNotNull(it.streetAddress, it.city).joinToString(", ")
                    },
                    dates = next.mapNotNull { parseDate(it.startsOn) },
                    catalogued = c.workId != null,
                    tag = "show-result-${c.externalId}"
                ) { onPickCandidate(c) }
                HorizontalDivider()
            }
            if (result.local.isEmpty() && result.external.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.show_not_found),
                        Modifier.padding(16.dp).testTag("show-not-found")
                    )
                }
            }
        }
        item {
            OutlinedButton(
                onClick = onManual,
                modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("manual")
            ) {
                Icon(Icons.Filled.Edit, null)
                Text(stringResource(R.string.action_manual), Modifier.padding(start = 8.dp))
            }
        }
    }
}

private fun upcoming(startsOn: String?): Boolean =
    parseDate(startsOn)?.let { !it.isBefore(LocalDate.now()) } ?: false

private fun kindOf(details: JsonObject): ShowKind? =
    ShowKind.fromApiValue((details["kind"] as? JsonPrimitive)?.contentOrNull)

@Composable
private fun ShowResult(
    title: String,
    kind: ShowKind?,
    place: String?,
    dates: List<LocalDate>,
    catalogued: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().clickable(
            onClick = onClick
        ).padding(horizontal = 16.dp, vertical = 8.dp).testTag(tag)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        val subtitle = listOfNotNull(
            kind?.let {
                stringResource(it.label())
            },
            place?.takeIf { it.isNotBlank() }
        )
            .joinToString(" · ")
        if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium)
        Text(
            if (dates.isEmpty()) {
                stringResource(R.string.show_no_next_date)
            } else {
                dates.take(NEXT_DATES).joinToString(", ") { formatDate(it) } +
                    if (dates.size > NEXT_DATES) " (+${dates.size - NEXT_DATES})" else ""
            },
            style = MaterialTheme.typography.bodySmall
        )
        if (catalogued) {
            Text(
                stringResource(R.string.lookup_in_catalogue),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
