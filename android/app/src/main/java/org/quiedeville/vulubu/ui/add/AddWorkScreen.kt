package org.quiedeville.vulubu.ui.add

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.common.label

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWorkScreen(
    state: AddWorkState,
    onType: (WorkType?) -> Unit,
    onSearch: (String, String) -> Unit,
    onIsbn: (String) -> Unit,
    onScan: () -> Unit,
    onPickWork: (WorkDto) -> Unit,
    onPickCandidate: (CandidateDto) -> Unit,
    onManual: (WorkType) -> Unit,
    onBack: () -> Unit,
    onVideoUrl: (String) -> Unit = {}
) {
    val type = state.type
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (type ==
                                null
                            ) {
                                R.string.add_title
                            } else {
                                R.string.add_title_type
                            },
                            type?.let { stringResource(it.label()) } ?: ""
                        )
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { if (type == null) onBack() else onType(null) }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (type ==
                null
            ) {
                TypeChoice(onType)
            } else if (type == WorkType.VIDEO) {
                VideoPane(state, onVideoUrl, onPickWork, onPickCandidate)
            } else if (type == WorkType.SHOW) {
                // Issue #79: typed by hand (screen 15); the search by title and town comes next.
                OutlinedButton(onClick = {
                    onManual(WorkType.SHOW)
                }, modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("manual")) {
                    Icon(Icons.Filled.Edit, null)
                    Text(stringResource(R.string.action_manual), Modifier.padding(start = 8.dp))
                }
            } else {
                SearchPane(
                    state,
                    type,
                    onSearch,
                    onIsbn,
                    onScan,
                    onPickWork,
                    onPickCandidate,
                    onManual
                )
            }
        }
    }
}

@Composable
private fun TypeChoice(onType: (WorkType) -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.add_choose_type), style = MaterialTheme.typography.titleMedium)
        WorkType.entries.forEach { type ->
            Card(
                Modifier.fillMaxWidth().clickable {
                    onType(type)
                }.testTag("type-${type.apiValue}")
            ) {
                Text(
                    stringResource(type.label()),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(24.dp)
                )
            }
        }
    }
}

@Composable
private fun SearchPane(
    state: AddWorkState,
    type: WorkType,
    onSearch: (String, String) -> Unit,
    onIsbn: (String) -> Unit,
    onScan: () -> Unit,
    onPickWork: (WorkDto) -> Unit,
    onPickCandidate: (CandidateDto) -> Unit,
    onManual: (WorkType) -> Unit
) {
    var title by rememberSaveable(type) { mutableStateOf("") }
    var author by rememberSaveable(type) { mutableStateOf("") }
    var isbn by rememberSaveable(type) { mutableStateOf("") }
    val search = { onSearch(title, author) }

    LazyColumn(Modifier.fillMaxSize().testTag("search-results")) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    title,
                    { title = it },
                    label = { Text(stringResource(R.string.field_title)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.fillMaxWidth().testTag("query")
                )
                if (type == WorkType.BOOK) {
                    OutlinedTextField(
                        author,
                        { author = it },
                        label = { Text(stringResource(R.string.field_author)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Button(
                    onClick = search,
                    enabled = title.isNotBlank() && !state.busy,
                    modifier = Modifier.fillMaxWidth().testTag("search")
                ) {
                    Icon(Icons.Filled.Search, null)
                    Text(stringResource(R.string.action_search), Modifier.padding(start = 8.dp))
                }
                if (type == WorkType.BOOK) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            isbn,
                            { isbn = it },
                            label = { Text(stringResource(R.string.field_isbn)) },
                            singleLine = true,
                            isError = state.invalidIsbn,
                            supportingText = if (state.invalidIsbn) {
                                (
                                    {
                                        Text(stringResource(R.string.isbn_invalid))
                                    }
                                    )
                            } else {
                                null
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Search
                            ),
                            keyboardActions = KeyboardActions(onSearch = { onIsbn(isbn) }),
                            modifier = Modifier.weight(1f).testTag("isbn")
                        )
                        IconButton(
                            onClick = { onIsbn(isbn) },
                            enabled =
                            isbn.isNotBlank() && !state.busy
                        ) {
                            Icon(Icons.Filled.Search, stringResource(R.string.action_search_isbn))
                        }
                    }
                    OutlinedButton(
                        onClick = onScan,
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().testTag("scan")
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, null)
                        Text(stringResource(R.string.action_scan), Modifier.padding(start = 8.dp))
                    }
                    if (state.notABook) {
                        Text(
                            stringResource(R.string.scan_not_a_book),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                ErrorText(state.error)
                if (state.result?.providersFailed == true) {
                    Text(
                        stringResource(R.string.lookup_providers_failed),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        val result = state.result
        if (result != null) {
            items(result.local, key = { "w-" + it.id }) { work ->
                ResultRow(
                    type,
                    work.title,
                    work.people.firstOrNull(),
                    work.year,
                    work.artwork.thumbnailUrl,
                    catalogued = true
                ) {
                    onPickWork(work)
                }
                HorizontalDivider()
            }
            items(result.external.filter { c -> result.local.none { it.id == c.workId } }, key = {
                "c-" +
                    it.provider +
                    it.externalId
            }) { c ->
                ResultRow(
                    type,
                    c.title,
                    c.people.firstOrNull(),
                    c.year,
                    c.artworkUrl,
                    catalogued =
                    c.workId != null
                ) { onPickCandidate(c) }
                HorizontalDivider()
            }
            if (result.local.isEmpty() && result.external.isEmpty()) {
                item { Text(stringResource(R.string.lookup_no_result), Modifier.padding(16.dp)) }
            }
        }
        item {
            OutlinedButton(onClick = {
                onManual(type)
            }, modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("manual")) {
                Icon(Icons.Filled.Edit, null)
                Text(stringResource(R.string.action_manual), Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** Issue #17: a video is found by its URL only (pasted, or shared from the platform's app). */
@Composable
private fun VideoPane(
    state: AddWorkState,
    onVideoUrl: (String) -> Unit,
    onPickWork: (WorkDto) -> Unit,
    onPickCandidate: (CandidateDto) -> Unit
) {
    var url by rememberSaveable(state.videoUrl) { mutableStateOf(state.videoUrl) }
    LazyColumn(Modifier.fillMaxSize().testTag("search-results")) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    url,
                    { url = it },
                    label = { Text(stringResource(R.string.field_video_url)) },
                    supportingText = { Text(stringResource(R.string.video_url_help)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Search
                    ),
                    keyboardActions = KeyboardActions(onSearch = { onVideoUrl(url) }),
                    modifier = Modifier.fillMaxWidth().testTag("video-url")
                )
                Button(
                    onClick = { onVideoUrl(url) },
                    enabled = url.isNotBlank() && !state.busy,
                    modifier = Modifier.fillMaxWidth().testTag("find-video")
                ) {
                    Icon(Icons.Filled.Search, null)
                    Text(stringResource(R.string.action_find_video), Modifier.padding(start = 8.dp))
                }
                ErrorText(state.error)
                if (state.result?.providersFailed == true) {
                    Text(
                        stringResource(R.string.lookup_providers_failed),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
        val result = state.result ?: return@LazyColumn
        items(result.local, key = { "w-" + it.id }) { work ->
            ResultRow(
                WorkType.VIDEO,
                work.title,
                work.people.firstOrNull(),
                work.year,
                work.artwork.thumbnailUrl,
                catalogued = true
            ) { onPickWork(work) }
            HorizontalDivider()
        }
        items(result.external, key = { "c-" + it.provider + it.externalId }) { c ->
            ResultRow(
                WorkType.VIDEO,
                c.title,
                c.people.firstOrNull(),
                c.year,
                c.artworkUrl,
                catalogued = c.workId != null
            ) { onPickCandidate(c) }
            HorizontalDivider()
        }
        if (result.local.isEmpty() && result.external.isEmpty() && !result.providersFailed) {
            item {
                Text(
                    stringResource(R.string.video_not_found),
                    Modifier.padding(16.dp).testTag("video-not-found")
                )
            }
        }
    }
}

@Composable
private fun ResultRow(
    type: WorkType,
    title: String,
    person: String?,
    year: Int?,
    image: String?,
    catalogued: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(
            onClick = onClick
        ).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WorkArtwork(type, title, person, null, image, Modifier.width(48.dp), width = 48.dp)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            // OEU-6: year and director or creator tell homonyms and remakes apart.
            val subtitle = listOfNotNull(person, year?.toString()).joinToString(" · ")
            if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            if (catalogued) {
                Text(
                    stringResource(R.string.lookup_in_catalogue),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
