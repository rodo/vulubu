package org.quiedeville.vulubu.ui.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.SharedEntryDto
import org.quiedeville.vulubu.core.api.ViewingDto
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.repo.EntryRepository
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.BookPublishing
import org.quiedeville.vulubu.ui.common.BookshopLinks
import org.quiedeville.vulubu.ui.common.Paged
import org.quiedeville.vulubu.ui.common.Pager
import org.quiedeville.vulubu.ui.common.QuickAdd
import org.quiedeville.vulubu.ui.common.SharedEntryList
import org.quiedeville.vulubu.ui.common.UiError
import org.quiedeville.vulubu.ui.common.VideoLink
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.common.WorkQuickAdd
import org.quiedeville.vulubu.ui.common.bookDetails
import org.quiedeville.vulubu.ui.common.bookshopLinks
import org.quiedeville.vulubu.ui.common.label
import org.quiedeville.vulubu.ui.common.videoDetails
import org.quiedeville.vulubu.ui.common.videoFacts
import org.quiedeville.vulubu.ui.show.PerformanceLine
import org.quiedeville.vulubu.ui.show.ShowAttribution
import org.quiedeville.vulubu.ui.show.ShowBlock
import org.quiedeville.vulubu.ui.show.SourceAttribution
import org.quiedeville.vulubu.ui.show.showDetails

/** SOC-3: a work, its averages and the reviews I may read; SOC-13: its latest viewings. */
class WorkViewModel(
    private val social: SocialRepository,
    private val workId: String,
    private val entries: EntryRepository? = null
) : ViewModel() {
    private val _work = MutableStateFlow<WorkDto?>(null)
    val work: StateFlow<WorkDto?> = _work
    private val _error = MutableStateFlow<UiError?>(null)
    val error: StateFlow<UiError?> = _error
    val pager =
        Pager(viewModelScope) { cursor ->
            social.workEntries(workId, cursor).let {
                it.results to
                    it.next
            }
        }

    private val remoteViewings = MutableStateFlow<List<ViewingDto>>(emptyList())
    private val localViewings = entries?.observeViewings(workId) ?: flowOf(emptyList())

    /** Issue #139: the latest viewing of each person I may see, mine first (with my pending one). */
    val viewings: StateFlow<List<ViewingLine>> =
        combine(remoteViewings, localViewings, ViewingLine::merge)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        refresh()
        // A viewing sent or deleted by the sync leaves Room: read the server's list again.
        viewModelScope.launch { localViewings.drop(1).collect { refreshViewings() } }
    }

    fun addViewing(platform: StreamingPlatform) {
        val entries = entries ?: return
        viewModelScope.launch { entries.addViewing(workId, platform) }
    }

    fun deleteViewing(line: ViewingLine) {
        val entries = entries ?: return
        viewModelScope.launch { entries.deleteViewing(line.id, workId) }
    }

    private suspend fun refreshViewings() {
        val type = _work.value?.let { WorkType.fromApiValue(it.type) }
        if (type !in StreamingPlatform.TYPES) return
        try {
            remoteViewings.value = social.workViewings(workId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline: my pending viewings still show; the others come back with the network.
        }
    }

    fun refresh() {
        viewModelScope.launch {
            try {
                _work.value = social.work(workId)
                _error.value = null
                refreshViewings()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = UiError.from(e)
            }
        }
        pager.refresh()
    }
}

/** An average with one decimal (SOC-3), or a dash when nobody shared an entry. */
fun average(value: Double?, locale: Locale): String =
    value?.let { String.format(locale, "%.1f", it) } ?: "–"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkScreen(
    work: WorkDto?,
    error: UiError?,
    reviews: Paged<SharedEntryDto>,
    locale: Locale,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onAuthor: (String) -> Unit,
    onBack: () -> Unit,
    onOpen: ((SharedEntryDto) -> Unit)? = null,
    quickAdd: QuickAdd? = null,
    onRecommend: (() -> Unit)? = null,
    onCompleteBook: (() -> Unit)? = null,
    onReportInfo: (() -> Unit)? = null,
    onCompleteShow: (() -> Unit)? = null,
    onAddPerformance: (() -> Unit)? = null,
    viewings: List<ViewingLine> = emptyList(),
    onAddViewing: ((StreamingPlatform) -> Unit)? = null,
    onDeleteViewing: (ViewingLine) -> Unit = {}
) {
    Scaffold(
        snackbarHost = { quickAdd?.let { SnackbarHost(it.snackbar) } },
        topBar = {
            TopAppBar(
                title = { Text(work?.title.orEmpty()) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (work != null && onRecommend != null) {
                        IconButton(
                            onClick = onRecommend,
                            modifier = Modifier.testTag("recommend")
                        ) {
                            Icon(Icons.Filled.Share, stringResource(R.string.action_recommend))
                        }
                    }
                }
            )
        }
    ) { padding ->
        SharedEntryList(
            reviews,
            emptyText = stringResource(R.string.work_no_reviews),
            showAuthor = true,
            showWork = false,
            onAuthor = onAuthor,
            onWork = {},
            onLoadMore = onLoadMore,
            onRetry = onRetry,
            modifier = Modifier.padding(padding),
            onOpen = onOpen,
            header = {
                item {
                    ErrorText(error)
                    if (work !=
                        null
                    ) {
                        WorkHeader(
                            work,
                            locale,
                            quickAdd,
                            onCompleteBook,
                            onReportInfo,
                            onCompleteShow,
                            onAddPerformance
                        )
                        // Issue #139: where people watched this film or series.
                        if (onAddViewing != null &&
                            WorkType.fromApiValue(work.type) in StreamingPlatform.TYPES
                        ) {
                            ViewingsSection(
                                viewings,
                                onAddViewing,
                                onDeleteViewing,
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
        )
    }
}

@Composable
private fun WorkHeader(
    work: WorkDto,
    locale: Locale,
    quickAdd: QuickAdd?,
    onCompleteBook: (() -> Unit)?,
    onReportInfo: (() -> Unit)?,
    onCompleteShow: (() -> Unit)?,
    onAddPerformance: (() -> Unit)?
) {
    val type = WorkType.fromApiValue(work.type)
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        WorkArtwork(
            type,
            work.title,
            work.people.firstOrNull(),
            null,
            work.artwork.url,
            Modifier.width(if (type == WorkType.VIDEO) 160.dp else 110.dp),
            110.dp
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(work.title, style = MaterialTheme.typography.titleLarge)
            Text(
                (
                    listOfNotNull(
                        stringResource(type.label()),
                        work.people.firstOrNull(),
                        work.year?.toString()
                    ) + work.videoDetails()?.let(::videoFacts).orEmpty()
                    ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium
            )
            val stats = work.stats
            val count = stats?.entryCount ?: 0
            Text(
                pluralStringResource(R.plurals.work_readers, count, count),
                Modifier.testTag("work-readers"),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                stringResource(
                    R.string.work_avg_objective,
                    average(stats?.ratingObjectiveAvg, locale)
                ),
                Modifier.testTag("work-avg-objective")
            )
            Text(
                stringResource(
                    R.string.work_avg_personal,
                    average(stats?.ratingPersonalAvg, locale)
                )
            )
        }
    }
    // SOC-9: the header carries the quick-add; the reviews below are all about this work.
    if (quickAdd != null) WorkQuickAdd(work, quickAdd, Modifier.padding(horizontal = 16.dp))
    // Issue #39: only a reader (the book is in my list) completes what is missing.
    work.bookDetails()?.let { book ->
        val inMyList = quickAdd?.mine?.containsKey(work.id) == true
        BookPublishing(
            book,
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            onComplete = onCompleteBook?.takeIf { inMyList }
        )
        if (onReportInfo != null) {
            TextButton(
                onClick = onReportInfo,
                modifier = Modifier.padding(horizontal = 8.dp).testTag("report-work-info")
            ) { Text(stringResource(R.string.action_report_wrong_info)) }
        }
    }
    // Issue #80: credits, performances (upcoming first) and OEU-18's additions.
    val show = work.showDetails()
    if (show != null) {
        val inMyList = quickAdd?.mine?.containsKey(work.id) == true
        ShowBlock(
            show,
            work.performances.map(PerformanceLine::of),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            onComplete = onCompleteShow?.takeIf { inMyList },
            onAddPerformance = onAddPerformance
        )
        if (onReportInfo != null) {
            TextButton(
                onClick = onReportInfo,
                modifier = Modifier.padding(horizontal = 8.dp).testTag("report-work-info")
            ) { Text(stringResource(R.string.action_report_wrong_info)) }
        }
    }
    BookshopLinks(work.bookshopLinks(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    VideoLink(work.videoDetails(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    if (work.synopsis.isNotBlank()) {
        Text(
            work.synopsis,
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium
        )
    }
    // Issue #88: a book taken from the BnF credits it (Licence Ouverte).
    if (show == null && work.attribution != null) {
        SourceAttribution(work.attribution!!, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
    if (show != null && (work.attribution != null || show.datatourismeUuid != null)) {
        ShowAttribution(
            work.attribution?.producer ?: show.datatourismeProducer,
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}
