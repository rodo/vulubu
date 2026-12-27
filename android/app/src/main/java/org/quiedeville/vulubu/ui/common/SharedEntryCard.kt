package org.quiedeville.vulubu.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.SharedEntryDto
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.Seasons
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.ui.auth.ErrorText

/** Someone's entry in the feed, on a user page or on a work page. */
@Composable
fun SharedEntryCard(
    entry: SharedEntryDto,
    showAuthor: Boolean,
    showWork: Boolean,
    onAuthor: (String) -> Unit,
    onWork: (String) -> Unit,
    onReport: ((String) -> Unit)? = null,
    quickAdd: QuickAdd? = null
) {
    val type = WorkType.fromApiValue(entry.workType)
    val work = entry.work
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showAuthor) {
            Row(
                Modifier.clickable {
                    onAuthor(entry.author.pseudo)
                }.testTag("author-${entry.author.pseudo}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Avatar(entry.author.pseudo, entry.author.avatarUrl, 32.dp)
                Text(entry.author.pseudo, style = MaterialTheme.typography.titleSmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showWork) {
                Box(Modifier.clickable { onWork(work.id) }) {
                    WorkArtwork(
                        type,
                        work.title,
                        work.people.firstOrNull(),
                        null,
                        work.artwork.thumbnailUrl ?: work.artwork.url,
                        Modifier.width(56.dp),
                        width = 56.dp
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (showWork) {
                    Text(
                        work.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { onWork(work.id) }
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
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RatingDisplay(RatingKind.OBJECTIVE, entry.ratingObjective, 14.dp)
                    RatingDisplay(RatingKind.PERSONAL, entry.ratingPersonal, 14.dp)
                }
                val status = fromApi<EntryStatus>(entry.status) ?: EntryStatus.PLANNED
                val seasons = entry.seasonsWatched?.takeIf { it.isNotEmpty() }
                    ?.let { stringResource(R.string.detail_seasons, Seasons.format(it)) }
                Text(
                    listOfNotNull(
                        stringResource(status.label(type)),
                        entry.finishedOn,
                        seasons
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (entry.sharedNote.isNotBlank()) {
            Text(
                entry.sharedNote,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (entry.quote.isNotBlank()) Text("« ${entry.quote} »", fontStyle = FontStyle.Italic)
        if (onReport != null || quickAdd != null) {
            Row(
                Modifier.align(Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (quickAdd != null) CardQuickAdd(work, entry.id, quickAdd)
                if (onReport != null) {
                    TextButton(
                        onClick = { onReport(entry.id) },
                        modifier = Modifier.testTag("report-${entry.id}")
                    ) {
                        Icon(Icons.Outlined.Flag, null, Modifier.size(16.dp))
                        Text(
                            stringResource(R.string.action_report),
                            Modifier.padding(start = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

/** A paged list of shared entries; the next page loads near the end of the list. */
@Composable
fun SharedEntryList(
    state: Paged<SharedEntryDto>,
    emptyText: String,
    showAuthor: Boolean,
    showWork: Boolean,
    onAuthor: (String) -> Unit,
    onWork: (String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onReport: ((String) -> Unit)? = null,
    reportable: (SharedEntryDto) -> Boolean = { true },
    quickAdd: QuickAdd? = null,
    header: (LazyListScope.() -> Unit)? = null
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, state.canLoadMore) {
        if (nearEnd && state.canLoadMore) onLoadMore()
    }
    LazyColumn(
        modifier.fillMaxSize().testTag("shared-entries"),
        state = listState,
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        header?.invoke(this)
        items(state.items, key = { it.id }) { entry ->
            SharedEntryCard(
                entry,
                showAuthor,
                showWork,
                onAuthor,
                onWork,
                onReport.takeIf { reportable(entry) },
                quickAdd
            )
            HorizontalDivider()
        }
        item {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                when {
                    state.loading -> CircularProgressIndicator()
                    state.error != null -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ErrorText(state.error)
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                    state.loaded && state.items.isEmpty() -> Text(
                        emptyText,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
