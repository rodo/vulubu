package org.quiedeville.vulubu.ui.entries

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.model.BookKind
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.Rating
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.ui.common.BookKindPicker
import org.quiedeville.vulubu.ui.common.PlatformBadge
import org.quiedeville.vulubu.ui.common.RatingDisplay
import org.quiedeville.vulubu.ui.common.RatingKind
import org.quiedeville.vulubu.ui.common.TopLevel
import org.quiedeville.vulubu.ui.common.VulubuBottomBar
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.common.label
import org.quiedeville.vulubu.ui.common.pluralLabel
import org.quiedeville.vulubu.ui.common.typeAccent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryListScreen(
    state: EntryListState,
    onQuery: ((EntryQuery) -> EntryQuery) -> Unit,
    onAdd: (WorkType?) -> Unit,
    onOpen: (String) -> Unit,
    onSync: () -> Unit,
    onNavigate: (TopLevel) -> Unit = {}
) {
    var sortMenu by remember { mutableStateOf(false) }
    var filters by remember { mutableStateOf(false) }
    val query = state.query

    Scaffold(
        bottomBar = { VulubuBottomBar(TopLevel.ENTRIES, onNavigate) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.entries_title)) },
                actions = {
                    IconButton(onClick = onSync) {
                        BadgedBox(badge = {
                            if (state.unsynced >
                                0
                            ) {
                                Badge { Text("${state.unsynced}") }
                            }
                        }) {
                            Icon(Icons.Filled.Sync, stringResource(R.string.action_sync))
                        }
                    }
                    Box {
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(
                                Icons.AutoMirrored.Filled.Sort,
                                stringResource(R.string.action_sort)
                            )
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            EntrySort.entries.forEach { sort ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(sort.label())) },
                                    leadingIcon = {
                                        RadioButton(selected = query.sort == sort, onClick = null)
                                    },
                                    onClick = {
                                        onQuery { it.copy(sort = sort) }
                                        sortMenu = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = { filters = true }) {
                        BadgedBox(badge = {
                            if (query.filterCount >
                                0
                            ) {
                                Badge { Text("${query.filterCount}") }
                            }
                        }) {
                            Icon(Icons.Filled.FilterList, stringResource(R.string.action_filter))
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                onAdd(query.type)
            }, modifier = Modifier.testTag("add-entry")) {
                Icon(Icons.Filled.Add, stringResource(R.string.action_add_entry))
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val tabs = listOf<WorkType?>(null) + WorkType.entries
            PrimaryTabRow(selectedTabIndex = tabs.indexOf(query.type)) {
                tabs.forEach { type ->
                    Tab(
                        selected = query.type == type,
                        // A book form filter only makes sense with books in the list.
                        onClick = {
                            onQuery {
                                it.copy(
                                    type = type,
                                    bookKind = it.bookKind.takeIf {
                                        type == null ||
                                            type == WorkType.BOOK
                                    }
                                )
                            }
                        },
                        text = { Text(stringResource(type?.pluralLabel() ?: R.string.type_all)) }
                    )
                }
            }
            QuickStatus(query, onQuery)
            when {
                !state.loaded -> Unit
                state.all.isEmpty() -> EmptyState(stringResource(R.string.entries_empty))
                state.shown.isEmpty() -> EmptyState(stringResource(R.string.entries_none_match))
                else -> LazyColumn(
                    contentPadding = PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = 4.dp,
                        bottom = 88.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("entry-list")
                ) {
                    items(state.shown, key = { it.entry.id }) { item ->
                        EntryRow(item, onClick = { onOpen(item.entry.id) })
                    }
                }
            }
        }
    }

    if (filters) {
        ModalBottomSheet(onDismissRequest = { filters = false }) {
            FilterSheet(
                query,
                EntryQuery.years(state.all),
                state.tags,
                EntryQuery.bookKinds(state.all),
                onQuery
            )
        }
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun EntryRow(item: EntryWithWork, onClick: () -> Unit) {
    val type = WorkType.fromApiValue(item.entry.workType)
    val work = item.work
    // Framed on four sides, as thick as the divider it replaces, in the colour of the type.
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth()
            .clip(shape)
            .border(DividerDefaults.Thickness, typeAccent(type, dark), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            WorkArtwork(
                type,
                work.title,
                work.people.firstOrNull(),
                work.localArtwork,
                work.thumbnailUrl ?: work.artworkUrl,
                Modifier.width(56.dp),
                width = 56.dp
            )
            if (type == WorkType.VIDEO) {
                val platform = remember(work.detailsJson) { platformOf(work.detailsJson) }
                // Below the thumbnail, never taller than the row: it takes no height of its own.
                PlatformBadge(platform, Modifier.withoutHeight().padding(top = 6.dp))
            }
        }
        Column(Modifier.weight(1f)) {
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
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RatingDisplay(RatingKind.OBJECTIVE, item.entry.ratingObjective, 14.dp)
                RatingDisplay(RatingKind.PERSONAL, item.entry.ratingPersonal, 14.dp)
            }
            val status = fromApi<EntryStatus>(item.entry.status) ?: EntryStatus.PLANNED
            Text(
                listOfNotNull(
                    stringResource(status.label(type)),
                    item.entry.finishedOn
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (item.entry.syncState != "synced") {
            Icon(
                Icons.Filled.CloudOff,
                stringResource(
                    if (item.entry.syncError !=
                        null
                    ) {
                        R.string.sync_refused
                    } else {
                        R.string.sync_pending
                    }
                ),
                tint = if (item.entry.syncError !=
                    null
                ) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.outline
                }
            )
        }
    }
}

fun EntrySort.label(): Int = when (this) {
    EntrySort.DATE -> R.string.sort_date
    EntrySort.RATING_OBJECTIVE -> R.string.sort_rating_objective
    EntrySort.RATING_PERSONAL -> R.string.sort_rating_personal
    EntrySort.TITLE -> R.string.sort_title
    EntrySort.PERSON -> R.string.sort_person
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    query: EntryQuery,
    years: List<Int>,
    tags: List<String>,
    bookKinds: List<BookKind>,
    onQuery: ((EntryQuery) -> EntryQuery) -> Unit
) {
    Column(
        Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.action_filter),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = {
                    onQuery { EntryQuery(type = it.type, sort = it.sort) }
                },
                enabled =
                query.filterCount > 0
            ) {
                Text(stringResource(R.string.filter_clear))
            }
        }
        if (years.isNotEmpty()) {
            Text(stringResource(R.string.filter_year), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                years.forEach { year ->
                    FilterChip(query.year == year, {
                        onQuery {
                            it.copy(
                                year = if (it.year ==
                                    year
                                ) {
                                    null
                                } else {
                                    year
                                }
                            )
                        }
                    }, { Text("$year") })
                }
            }
        }
        Text(stringResource(R.string.filter_status), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EntryStatus.entries.forEach { status ->
                FilterChip(
                    query.status == status,
                    { onQuery { it.copy(status = if (it.status == status) null else status) } },
                    {
                        Text(
                            stringResource(
                                query.type?.let { status.label(it) } ?: status.neutralLabel()
                            )
                        )
                    }
                )
            }
        }
        if (tags.isNotEmpty()) {
            Text(stringResource(R.string.filter_tag), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEach { tag ->
                    val selected = query.tag.equals(tag, ignoreCase = true)
                    FilterChip(selected, {
                        onQuery { it.copy(tag = if (selected) null else tag) }
                    }, { Text(tag) })
                }
            }
        }
        // Issue #24: the forms of my books, for the books tab and "All".
        if (bookKinds.isNotEmpty() && (query.type == null || query.type == WorkType.BOOK)) {
            Text(
                stringResource(R.string.filter_book_kind),
                style = MaterialTheme.typography.titleSmall
            )
            BookKindPicker(query.bookKind, { kind ->
                onQuery { it.copy(bookKind = kind) }
            }, kinds = bookKinds)
        }
        MinRating(RatingKind.OBJECTIVE, query.minObjective) { v ->
            onQuery { it.copy(minObjective = v) }
        }
        MinRating(RatingKind.PERSONAL, query.minPersonal) { v ->
            onQuery { it.copy(minPersonal = v) }
        }
    }
}

/** CLA-1: one tap between my list to read or watch, in progress and finished. */
@Composable
private fun QuickStatus(query: EntryQuery, onQuery: ((EntryQuery) -> EntryQuery) -> Unit) {
    val quick = listOf(null, EntryStatus.PLANNED, EntryStatus.IN_PROGRESS, EntryStatus.FINISHED)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        quick.forEach { status ->
            val label = when {
                status == null -> R.string.filter_status_all
                query.type != null -> status.label(query.type)
                else -> status.neutralLabel()
            }
            FilterChip(
                query.status == status,
                { onQuery { it.copy(status = status) } },
                { Text(stringResource(label)) },
                modifier = Modifier.testTag("quick-${status?.apiValue ?: "all"}")
            )
        }
    }
}

private fun EntryStatus.neutralLabel(): Int = when (this) {
    EntryStatus.PLANNED -> R.string.status_planned
    EntryStatus.FINISHED -> R.string.status_finished
    EntryStatus.ABANDONED -> R.string.status_abandoned
    EntryStatus.IN_PROGRESS -> R.string.status_in_progress
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MinRating(kind: RatingKind, value: Int, onChange: (Int) -> Unit) {
    Text(
        stringResource(R.string.filter_min_rating, stringResource(kind.label)),
        style = MaterialTheme.typography.titleSmall
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (0..Rating.MAX).forEach { v ->
            FilterChip(value == v, { onChange(v) }, {
                Text(
                    if (v ==
                        0
                    ) {
                        stringResource(R.string.filter_any)
                    } else {
                        "≥ $v"
                    }
                )
            })
        }
    }
}

/** The platform of a video, read from its stored details. */
private fun platformOf(detailsJson: String): String? = runCatching {
    VulubuJson.parseToJsonElement(detailsJson).jsonObject["platform"]?.jsonPrimitive?.contentOrNull
}.getOrNull()

/** Lays the content out normally, but tells the parent it is 0 high (it draws below). */
private fun Modifier.withoutHeight(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0))
    layout(placeable.width, 0) { placeable.place(0, 0) }
}
