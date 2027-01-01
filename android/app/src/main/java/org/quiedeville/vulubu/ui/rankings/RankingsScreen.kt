package org.quiedeville.vulubu.ui.rankings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.RankingRow
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.repo.EntryRepository
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.LocalMyTypes
import org.quiedeville.vulubu.ui.common.RatingDisplay
import org.quiedeville.vulubu.ui.common.RatingKind
import org.quiedeville.vulubu.ui.common.TopLevel
import org.quiedeville.vulubu.ui.common.UiError
import org.quiedeville.vulubu.ui.common.VulubuBottomBar
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.common.pluralLabel
import org.quiedeville.vulubu.ui.work.average

enum class RankingsTab { MINE, COMMUNITY }

/** Rolling windows of the community rankings (SOC-5). */
enum class RankingPeriod(val apiValue: String, @StringRes val label: Int) {
    MONTH("month", R.string.rankings_period_month),
    YEAR("year", R.string.rankings_period_year),
    ALL("all", R.string.rankings_period_all)
}

enum class RankingOrder(val apiValue: String) {
    OBJECTIVE(
        "objective"
    ),
    PERSONAL("personal"),
    COUNT("count")
}

data class RankingsOptions(
    val tab: RankingsTab = RankingsTab.MINE,
    val type: WorkType = WorkType.BOOK,
    val criterion: TopCriterion = TopCriterion.PERSONAL,
    val period: RankingPeriod = RankingPeriod.YEAR,
    val order: RankingOrder = RankingOrder.OBJECTIVE
)

data class CommunityState(
    val rows: List<RankingRow>? = null,
    val loading: Boolean = false,
    val error: UiError? = null
)

/** Screen 8: my top (from my entries, offline) and the community rankings, one type at a time. */
class RankingsViewModel(
    private val entries: EntryRepository,
    private val social: SocialRepository,
    /** Issue #166: the first kind of works of my order. */
    firstType: WorkType = WorkType.BOOK
) : ViewModel() {
    private val _options = MutableStateFlow(RankingsOptions(type = firstType))
    val options: StateFlow<RankingsOptions> = _options
    private val _community = MutableStateFlow(CommunityState())
    val community: StateFlow<CommunityState> = _community
    private var loading: Job? = null

    val mine: StateFlow<List<TopItem>> = combine(entries.observeAll(), _options) { all, o ->
        MyTop.build(all, o.type, o.criterion)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun update(transform: (RankingsOptions) -> RankingsOptions) {
        val before = _options.value
        val after = transform(before)
        _options.value = after
        val communityChanged = before.type != after.type ||
            before.period != after.period ||
            before.order != after.order ||
            before.tab != after.tab
        if (after.tab == RankingsTab.COMMUNITY && communityChanged) refresh()
    }

    fun refresh() {
        val o = _options.value
        loading?.cancel()
        _community.update { it.copy(loading = true, error = null) }
        loading = viewModelScope.launch {
            _community.value = try {
                CommunityState(
                    rows = social.rankings(o.type.apiValue, o.period.apiValue, o.order.apiValue)
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                CommunityState(error = UiError.from(e))
            }
        }
    }

    fun move(index: Int, up: Boolean) {
        val ids = MyTop.move(mine.value, index, up)
        if (ids.isNotEmpty()) viewModelScope.launch { entries.setTopRanks(ids) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RankingsScreen(
    options: RankingsOptions,
    mine: List<TopItem>,
    community: CommunityState,
    locale: Locale,
    onOptions: ((RankingsOptions) -> RankingsOptions) -> Unit,
    onMove: (Int, Boolean) -> Unit,
    onRetry: () -> Unit,
    onEntry: (String) -> Unit,
    onWork: (String) -> Unit,
    onNavigate: (TopLevel) -> Unit
) {
    // Issue #146: a kind of work I turned off is not selected any more.
    val myTypes = LocalMyTypes.current
    LaunchedEffect(myTypes, options.type) {
        if (options.type !in myTypes) onOptions { it.copy(type = myTypes.first()) }
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.rankings_title)) }) },
        bottomBar = { VulubuBottomBar(TopLevel.RANKINGS, onNavigate) }
    ) { padding ->
        Column(Modifier.padding(padding)) {
            PrimaryTabRow(selectedTabIndex = options.tab.ordinal) {
                RankingsTab.entries.forEach { tab ->
                    Tab(
                        selected = options.tab == tab,
                        onClick = { onOptions { it.copy(tab = tab) } },
                        text = {
                            Text(
                                stringResource(
                                    if (tab ==
                                        RankingsTab.MINE
                                    ) {
                                        R.string.rankings_mine
                                    } else {
                                        R.string.rankings_community
                                    }
                                )
                            )
                        },
                        modifier = Modifier.testTag("tab-${tab.name.lowercase()}")
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                // Never a book against a film: one type at a time.
                // Issue #146: the kinds of works of my vulubu.
                myTypes.forEach { t ->
                    FilterChip(
                        options.type == t,
                        { onOptions { it.copy(type = t) } },
                        { Text(stringResource(t.pluralLabel())) },
                        modifier = Modifier.testTag("rank-type-${t.apiValue}")
                    )
                }
            }
            if (options.tab == RankingsTab.MINE) {
                MyTopList(options, mine, onOptions, onMove, onEntry)
            } else {
                CommunityList(options, community, locale, onOptions, onRetry, onWork)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyTopList(
    options: RankingsOptions,
    top: List<TopItem>,
    onOptions: ((RankingsOptions) -> RankingsOptions) -> Unit,
    onMove: (Int, Boolean) -> Unit,
    onEntry: (String) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp)
    ) {
        TopCriterion.entries.forEach { c ->
            FilterChip(
                options.criterion == c,
                { onOptions { it.copy(criterion = c) } },
                {
                    Text(
                        stringResource(
                            if (c ==
                                TopCriterion.PERSONAL
                            ) {
                                R.string.rating_personal
                            } else {
                                R.string.rating_objective
                            }
                        )
                    )
                },
                modifier = Modifier.testTag("criterion-${c.name.lowercase()}")
            )
        }
    }
    if (top.isEmpty()) {
        Empty(stringResource(R.string.rankings_mine_empty))
        return
    }
    Text(
        stringResource(R.string.rankings_mine_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    )
    val kind = if (options.criterion ==
        TopCriterion.PERSONAL
    ) {
        RatingKind.PERSONAL
    } else {
        RatingKind.OBJECTIVE
    }
    LazyColumn(Modifier.fillMaxSize().testTag("my-top")) {
        itemsIndexed(top, key = { _, t -> t.item.entry.id }) { index, t ->
            val work = t.item.work
            val type = WorkType.fromApiValue(work.type)
            RankRow(
                position = t.position,
                type = type,
                title = work.title,
                person = work.people.firstOrNull(),
                localArtwork = work.localArtwork,
                artworkUrl = work.thumbnailUrl ?: work.artworkUrl,
                onClick = { onEntry(t.item.entry.id) }
            ) {
                RatingDisplay(kind, t.rating, 14.dp)
            }
            if (t.canMoveUp || t.canMoveDown) {
                Row(Modifier.padding(start = 56.dp)) {
                    val up = stringResource(R.string.rankings_move_up, work.title)
                    val down = stringResource(R.string.rankings_move_down, work.title)
                    IconButton(
                        onClick = { onMove(index, true) },
                        enabled = t.canMoveUp,
                        modifier = Modifier.testTag("up-${t.position}")
                    ) { Icon(Icons.Filled.KeyboardArrowUp, up) }
                    IconButton(
                        onClick = { onMove(index, false) },
                        enabled = t.canMoveDown,
                        modifier = Modifier.testTag("down-${t.position}")
                    ) { Icon(Icons.Filled.KeyboardArrowDown, down) }
                }
            }
            HorizontalDivider()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CommunityList(
    options: RankingsOptions,
    state: CommunityState,
    locale: Locale,
    onOptions: ((RankingsOptions) -> RankingsOptions) -> Unit,
    onRetry: () -> Unit,
    onWork: (String) -> Unit
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(horizontal = 16.dp)
    ) {
        RankingOrder.entries.forEach { o ->
            FilterChip(
                options.order == o,
                { onOptions { it.copy(order = o) } },
                { Text(stringResource(o.label(options.type))) },
                modifier = Modifier.testTag("order-${o.apiValue}")
            )
        }
        RankingPeriod.entries.forEach { p ->
            FilterChip(
                options.period == p,
                { onOptions { it.copy(period = p) } },
                { Text(stringResource(p.label)) },
                modifier = Modifier.testTag("period-${p.apiValue}")
            )
        }
    }
    when {
        state.loading -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
            CircularProgressIndicator()
        }
        state.error != null -> Column(Modifier.padding(16.dp)) {
            ErrorText(state.error)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
        }
        state.rows.isNullOrEmpty() -> Empty(stringResource(R.string.rankings_community_empty))
        else -> LazyColumn(Modifier.fillMaxSize().testTag("community-top")) {
            itemsIndexed(state.rows, key = { _, row -> row.work.id }) { index, row ->
                val type = WorkType.fromApiValue(row.work.type)
                RankRow(
                    position = index + 1,
                    type = type,
                    title = row.work.title,
                    person = row.work.people.firstOrNull(),
                    localArtwork = null,
                    artworkUrl = row.work.artwork.thumbnailUrl ?: row.work.artwork.url,
                    onClick = { onWork(row.work.id) }
                ) {
                    Text(
                        listOf(
                            stringResource(
                                R.string.work_avg_objective,
                                average(row.ratingObjectiveAvg, locale)
                            ),
                            stringResource(
                                R.string.work_avg_personal,
                                average(row.ratingPersonalAvg, locale)
                            ),
                            pluralStringResource(type.countLabel(), row.count, row.count)
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun RankRow(
    position: Int,
    type: WorkType,
    title: String,
    person: String?,
    localArtwork: String?,
    artworkUrl: String?,
    onClick: () -> Unit,
    figures: @Composable () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(
            onClick = onClick
        ).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "$position",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.width(28.dp)
        )
        WorkArtwork(
            type,
            title,
            person,
            localArtwork,
            artworkUrl,
            Modifier.width(40.dp),
            width = 40.dp
        )
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (person != null) {
                Text(person, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            figures()
        }
    }
}

@Composable
private fun Empty(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(24.dp).testTag("rankings-empty")
    )
}

@StringRes
private fun RankingOrder.label(type: WorkType): Int = when (this) {
    RankingOrder.OBJECTIVE -> R.string.rating_objective
    RankingOrder.PERSONAL -> R.string.rating_personal
    RankingOrder.COUNT -> if (type ==
        WorkType.BOOK
    ) {
        R.string.rankings_most_read
    } else {
        R.string.rankings_most_watched
    }
}

/** "3 readers" for a book, "3 viewers" for a film or a series. */
private fun WorkType.countLabel(): Int =
    if (this == WorkType.BOOK) R.plurals.rankings_readers else R.plurals.rankings_viewers
