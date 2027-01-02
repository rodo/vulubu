package org.quiedeville.vulubu.ui.entry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.FriendDto
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.model.BookFormat
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.LanguageVersion
import org.quiedeville.vulubu.core.model.Medium
import org.quiedeville.vulubu.core.model.Seasons
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.core.model.Visibility
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.data.local.BorrowedLoanEntity
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.data.local.LoanEntity
import org.quiedeville.vulubu.data.local.PerformanceWithVenue
import org.quiedeville.vulubu.ui.common.BookPublishing
import org.quiedeville.vulubu.ui.common.BookshopLinks
import org.quiedeville.vulubu.ui.common.RatingDisplay
import org.quiedeville.vulubu.ui.common.RatingKind
import org.quiedeville.vulubu.ui.common.VideoLink
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.common.bookshopLinks
import org.quiedeville.vulubu.ui.common.label
import org.quiedeville.vulubu.ui.common.videoFacts
import org.quiedeville.vulubu.ui.show.PerformanceLine
import org.quiedeville.vulubu.ui.show.ShowAttribution
import org.quiedeville.vulubu.ui.show.ShowBlock

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EntryDetailScreen(
    item: EntryWithWork?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
    onWork: ((String) -> Unit)? = null,
    onRecommend: ((id: String, title: String) -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onCompleteBook: ((workId: String) -> Unit)? = null,
    performances: List<PerformanceWithVenue> = emptyList(),
    onCompleteShow: ((workId: String) -> Unit)? = null,
    onAddPerformance: ((workId: String) -> Unit)? = null,
    loans: List<LoanEntity> = emptyList(),
    loadFriends: (suspend () -> List<FriendDto>)? = null,
    onLend: ((FriendDto) -> Unit)? = null,
    onGetBack: (() -> Unit)? = null,
    borrowed: BorrowedLoanEntity? = null,
    /** Issue #139: the platform of my latest viewing of the work not sent yet. */
    pendingViewing: String? = null
) {
    var confirm by remember { mutableStateOf(false) }
    var lending by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(item?.work?.title.orEmpty(), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (item != null && onWork != null) {
                        IconButton(onClick = {
                            onWork(item.work.id)
                        }, modifier = Modifier.testTag("work-page")) {
                            Icon(Icons.Filled.Groups, stringResource(R.string.action_work_page))
                        }
                    }
                    if (item != null) {
                        IconButton(onClick = onEdit, modifier = Modifier.testTag("edit")) {
                            Icon(Icons.Filled.Edit, stringResource(R.string.action_edit))
                        }
                        IconButton(onClick = {
                            confirm = true
                        }, modifier = Modifier.testTag("delete")) {
                            Icon(Icons.Filled.Delete, stringResource(R.string.action_delete))
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (item != null) {
                // Issue #42: the bookshop links, just above Recommend.
                val workDetails = remember(item.work.detailsJson, item.work.type) {
                    WorkDetails.parse(
                        WorkType.fromApiValue(item.work.type),
                        VulubuJson.decodeFromString(JsonObject.serializer(), item.work.detailsJson)
                    )
                }
                val links = workDetails.bookshopLinks()
                // SOC-10: not for a work typed in offline that the server does not know yet.
                val recommend = onRecommend != null && item.work.syncState == "synced"
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BookshopLinks(links)
                    // Issue #17: watch it on its platform, just above Recommend too.
                    VideoLink(workDetails as? WorkDetails.Video)
                    if (recommend) {
                        Button(
                            onClick = { onRecommend?.invoke(item.work.id, item.work.title) },
                            modifier = Modifier.fillMaxWidth().testTag("recommend")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, null)
                            Text(
                                stringResource(R.string.action_recommend),
                                Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                    // SOC-12: outside vulubu, through the system share sheet; any status.
                    if (onShare != null) {
                        OutlinedButton(
                            onClick = onShare,
                            modifier = Modifier.fillMaxWidth().testTag("share")
                        ) {
                            Icon(Icons.Filled.Share, null)
                            Text(
                                stringResource(R.string.action_share_work),
                                Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (item == null) return@Scaffold
        val entry = item.entry
        val work = item.work
        val type = WorkType.fromApiValue(entry.workType)
        val details = WorkDetails.parse(
            type,
            VulubuJson.decodeFromString(JsonObject.serializer(), work.detailsJson)
        )
        Column(
            Modifier.padding(
                padding
            ).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                WorkArtwork(
                    type,
                    work.title,
                    work.people.firstOrNull(),
                    work.localArtwork,
                    work.artworkUrl,
                    Modifier.width(if (type == WorkType.VIDEO) 160.dp else 120.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(work.title, style = MaterialTheme.typography.titleLarge)
                    work.originalTitle?.takeIf {
                        it != work.title
                    }?.let { Text(it, fontStyle = FontStyle.Italic) }
                    if (work.people.isNotEmpty()) Text(work.people.take(3).joinToString(", "))
                    Text(
                        listOfNotNull(
                            stringResource(type.label()),
                            work.year?.toString()
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall
                    )
                    DetailsLine(details)
                }
            }
            // Issue #39: not for a book typed in offline that the server does not know yet.
            (details as? WorkDetails.Book)?.let { book ->
                BookPublishing(
                    book,
                    onComplete = onCompleteBook?.takeIf {
                        work.syncState == "synced"
                    }?.let { { it(work.id) } }
                )
            }
            // Issue #80: online additions need the show on the server first.
            (details as? WorkDetails.Show)?.let { show ->
                val synced = work.syncState == "synced"
                ShowBlock(
                    show,
                    performances.map(PerformanceLine::of),
                    seen = entry.performanceId,
                    onComplete = onCompleteShow?.takeIf { synced }?.let { { it(work.id) } },
                    onAddPerformance = onAddPerformance?.takeIf { synced }?.let { { it(work.id) } }
                )
                if (show.datatourismeUuid != null) ShowAttribution(show.datatourismeProducer)
            }
            val status = fromApi<EntryStatus>(entry.status) ?: EntryStatus.PLANNED
            // No end date (decision 16, quick-add): the status alone.
            Text(
                listOfNotNull(
                    stringResource(status.label(type)),
                    entry.finishedOn
                ).joinToString(" · "),
                Modifier.testTag("entry-status"),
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
                // Issue #139: where I watched it, my pending viewing first.
                fromApi<StreamingPlatform>(pendingViewing ?: entry.latestViewing)?.let {
                    add(it.label())
                }
                fromApi<LanguageVersion>(entry.languageVersion)?.let {
                    add(stringResource(it.label()))
                }
                if (type == WorkType.SERIES) {
                    val seasons = entry.seasonsWatched.orEmpty()
                    add(
                        if (seasons.isEmpty()) {
                            stringResource(
                                R.string.detail_all_seasons
                            )
                        } else {
                            stringResource(R.string.detail_seasons, Seasons.format(seasons))
                        }
                    )
                }
                fromApi<Visibility>(entry.visibility)?.let { add(stringResource(it.label())) }
            }
            Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            if (entry.review.isNotBlank()) {
                Text(
                    stringResource(R.string.detail_review),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    entry.review,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag("detail-review")
                )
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
                    modifier = Modifier.testTag("detail-shared-note")
                )
            }
            if (entry.quote.isNotBlank()) Text("« ${entry.quote} »", fontStyle = FontStyle.Italic)
            // Issue #170: a friend lent me this book (read only: they end the loan).
            if (type == WorkType.BOOK && borrowed != null) BorrowedNote(borrowed)
            // FIC-8: only a book is lent.
            if (type == WorkType.BOOK && onLend != null && onGetBack != null) {
                LoanSection(loans, onLend = { lending = true }, onGetBack = onGetBack)
            }
            if (item.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item.tags.forEach { AssistChip(onClick = {}, label = { Text(it.label) }) }
                }
            }
            when {
                entry.syncError != null -> Text(
                    stringResource(R.string.sync_refused_detail, entry.syncError),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth()
                )
                entry.syncState != "synced" -> Text(
                    stringResource(R.string.sync_pending),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
    if (lending && loadFriends != null && onLend != null) {
        LendDialog(
            loadFriends,
            onPick = {
                lending = false
                onLend(it)
            },
            onDismiss = { lending = false }
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onDelete()
                }, modifier = Modifier.testTag("confirm-delete")) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirm = false
                }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun DetailsLine(details: WorkDetails) {
    val text = when (details) {
        is WorkDetails.Book -> listOfNotNull(
            details.pageCount?.let { pluralStringResource(R.plurals.detail_pages, it, it) },
            details.isbn13
        )
        is WorkDetails.Film -> listOfNotNull(
            details.runtimeMinutes?.let { stringResource(R.string.detail_minutes, it) },
            details.countries.takeIf { it.isNotEmpty() }?.joinToString(", ")
        )
        is WorkDetails.Series -> listOfNotNull(
            details.network,
            details.seasonCount?.let { pluralStringResource(R.plurals.detail_season_count, it, it) }
        )
        is WorkDetails.Video -> videoFacts(details)
        is WorkDetails.Show -> listOfNotNull(
            details.company,
            details.durationMinutes?.let { stringResource(R.string.detail_minutes, it) }
        )
    }.joinToString(" · ")
    if (text.isNotEmpty()) Text(text, style = MaterialTheme.typography.bodySmall)
}
