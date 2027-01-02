package org.quiedeville.vulubu.ui.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.SharedEntryDto
import org.quiedeville.vulubu.core.model.BookFormat
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.LanguageVersion
import org.quiedeville.vulubu.core.model.Medium
import org.quiedeville.vulubu.core.model.Seasons
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.core.model.Visibility
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.Avatar
import org.quiedeville.vulubu.ui.common.BookPublishing
import org.quiedeville.vulubu.ui.common.BookshopLinks
import org.quiedeville.vulubu.ui.common.QuickAdd
import org.quiedeville.vulubu.ui.common.RatingDisplay
import org.quiedeville.vulubu.ui.common.RatingKind
import org.quiedeville.vulubu.ui.common.UiError
import org.quiedeville.vulubu.ui.common.VideoLink
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.common.WorkQuickAdd
import org.quiedeville.vulubu.ui.common.bookDetails
import org.quiedeville.vulubu.ui.common.bookshopLinks
import org.quiedeville.vulubu.ui.common.label
import org.quiedeville.vulubu.ui.common.videoDetails
import org.quiedeville.vulubu.ui.show.PerformanceLine
import org.quiedeville.vulubu.ui.show.ShowAttribution
import org.quiedeville.vulubu.ui.show.ShowBlock
import org.quiedeville.vulubu.ui.show.SourceAttribution
import org.quiedeville.vulubu.ui.show.showDetails

/** Someone's entry, opened from a list (#34): it is reported from here, not from the lists. */
class SharedEntryViewModel(private val social: SocialRepository, private val id: String) :
    ViewModel() {
    private val _entry = MutableStateFlow<SharedEntryDto?>(null)
    val entry: StateFlow<SharedEntryDto?> = _entry
    private val _error = MutableStateFlow<UiError?>(null)
    val error: StateFlow<UiError?> = _error

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            try {
                _entry.value = social.sharedEntry(id)
                _error.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = UiError.from(e)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedEntryScreen(
    entry: SharedEntryDto?,
    error: UiError?,
    me: String?,
    onAuthor: (String) -> Unit,
    onWork: (String) -> Unit,
    onReport: (String) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    quickAdd: QuickAdd? = null
) {
    // My own entries are not reported (the server refuses them too).
    val reportable = entry != null && !entry.author.pseudo.equals(me, ignoreCase = true)
    Scaffold(
        snackbarHost = { quickAdd?.let { SnackbarHost(it.snackbar) } },
        topBar = {
            TopAppBar(
                title = { Text(entry?.work?.title.orEmpty(), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (reportable) {
                        IconButton(
                            onClick = { onReport(entry.id) },
                            modifier = Modifier.testTag("report-entry")
                        ) {
                            Icon(Icons.Outlined.Flag, stringResource(R.string.action_report))
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                entry != null -> SharedEntryBody(entry, onAuthor, onWork, quickAdd)
                error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ErrorText(error)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                }
                else -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun SharedEntryBody(
    entry: SharedEntryDto,
    onAuthor: (String) -> Unit,
    onWork: (String) -> Unit,
    quickAdd: QuickAdd?
) {
    val type = WorkType.fromApiValue(entry.workType)
    val work = entry.work
    Row(
        Modifier.clickable { onAuthor(entry.author.pseudo) }
            .testTag("author-${entry.author.pseudo}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Avatar(entry.author.pseudo, entry.author.avatarUrl, 40.dp)
        Text(entry.author.pseudo, style = MaterialTheme.typography.titleMedium)
    }
    Row(
        Modifier.clickable { onWork(work.id) }.testTag("shared-work"),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        WorkArtwork(
            type,
            work.title,
            work.people.firstOrNull(),
            null,
            work.artwork.url,
            Modifier.width(if (type == WorkType.VIDEO) 160.dp else 110.dp),
            if (type == WorkType.VIDEO) 160.dp else 110.dp
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(work.title, style = MaterialTheme.typography.titleLarge)
            Text(
                listOfNotNull(
                    stringResource(type.label()),
                    work.people.firstOrNull(),
                    work.year?.toString()
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
    if (quickAdd != null) WorkQuickAdd(work, quickAdd)
    work.bookDetails()?.let { BookPublishing(it) }
    // Issue #88: « Source : BnF » for a book taken from its catalogue.
    if (work.showDetails() == null) work.attribution?.let { SourceAttribution(it) }
    // Issue #80: the show, with the performance this person saw.
    work.showDetails()?.let { show ->
        ShowBlock(show, work.performances.map(PerformanceLine::of), seen = entry.performanceId)
        if (work.attribution != null || show.datatourismeUuid != null) {
            ShowAttribution(work.attribution?.producer ?: show.datatourismeProducer)
        }
    }
    BookshopLinks(work.bookshopLinks())
    VideoLink(work.videoDetails())
    val status = fromApi<EntryStatus>(entry.status) ?: EntryStatus.PLANNED
    Text(
        listOfNotNull(stringResource(status.label(type)), entry.finishedOn).joinToString(" · "),
        style = MaterialTheme.typography.titleSmall
    )
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column {
            Text(
                stringResource(R.string.rating_objective),
                style = MaterialTheme.typography.labelMedium
            )
            RatingDisplay(RatingKind.OBJECTIVE, entry.ratingObjective, 22.dp)
        }
        Column {
            Text(
                stringResource(R.string.rating_personal),
                style = MaterialTheme.typography.labelMedium
            )
            RatingDisplay(RatingKind.PERSONAL, entry.ratingPersonal, 22.dp)
        }
    }
    val facts = buildList {
        fromApi<BookFormat>(entry.bookFormat)?.let { add(stringResource(it.label())) }
        fromApi<Medium>(entry.medium)?.let { add(stringResource(it.label())) }
        // Issue #139: where the author watched it.
        fromApi<StreamingPlatform>(entry.latestViewing)?.let { add(it.label()) }
        fromApi<LanguageVersion>(entry.languageVersion)?.let { add(stringResource(it.label())) }
        entry.seasonsWatched?.takeIf { it.isNotEmpty() }?.let {
            add(stringResource(R.string.detail_seasons, Seasons.format(it)))
        }
        fromApi<Visibility>(entry.visibility)?.let { add(stringResource(it.label())) }
    }
    if (facts.isNotEmpty()) {
        Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
    }
    if (entry.sharedNote.isNotBlank()) {
        Text(
            stringResource(R.string.form_shared_note),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            entry.sharedNote,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag("shared-note")
        )
    }
    if (entry.quote.isNotBlank()) Text("« ${entry.quote} »", fontStyle = FontStyle.Italic)
}
