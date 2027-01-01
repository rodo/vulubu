package org.quiedeville.vulubu.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.repo.EntryRepository
import org.quiedeville.vulubu.ui.common.LocalMyTypes
import org.quiedeville.vulubu.ui.common.pluralLabel
import org.quiedeville.vulubu.ui.work.average

/** CLA-4: my statistics, per type, from my own entries (offline). */
class StatsViewModel(
    entries: EntryRepository,
    /** Issue #166: the first kind of works of my order. */
    firstType: WorkType = WorkType.BOOK
) : ViewModel() {
    private val _type = MutableStateFlow(firstType)
    val type: StateFlow<WorkType> = _type
    val stats: StateFlow<PersonalStats?> = combine(entries.observeAll(), _type) { all, t ->
        PersonalStats.compute(all, t)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setType(type: WorkType) {
        _type.value = type
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    type: WorkType,
    stats: PersonalStats?,
    locale: Locale,
    onType: (WorkType) -> Unit,
    onBack: () -> Unit
) {
    // Issue #146: a kind of work I turned off is not selected any more.
    val myTypes = LocalMyTypes.current
    LaunchedEffect(myTypes, type) { if (type !in myTypes) onType(myTypes.first()) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title)) },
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
        Column(Modifier.padding(padding)) {
            // Issue #146: the kinds of works of my vulubu.
            val mine = LocalMyTypes.current
            PrimaryTabRow(selectedTabIndex = mine.indexOf(type).coerceAtLeast(0)) {
                mine.forEach { t ->
                    Tab(
                        selected = type == t,
                        onClick = { onType(t) },
                        text = { Text(stringResource(t.pluralLabel())) },
                        modifier = Modifier.testTag("stats-type-${t.apiValue}")
                    )
                }
            }
            if (stats != null) StatsBody(type, stats, locale)
        }
    }
}

@Composable
private fun StatsBody(type: WorkType, stats: PersonalStats, locale: Locale) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            pluralStringResource(
                if (type ==
                    WorkType.BOOK
                ) {
                    R.plurals.stats_finished_book
                } else {
                    R.plurals.stats_finished_screen
                },
                stats.finished,
                stats.finished
            ),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.testTag("stats-finished")
        )
        Text(
            if (type == WorkType.BOOK) {
                pluralStringResource(R.plurals.stats_pages, stats.pages, stats.pages)
            } else {
                val hours = stats.minutes / 60
                pluralStringResource(R.plurals.stats_hours, hours, hours)
            },
            modifier = Modifier.testTag("stats-size")
        )

        Section(stringResource(R.string.stats_by_month))
        MonthBars(stats.byMonth, locale)

        Section(stringResource(R.string.stats_by_year))
        if (stats.byYear.isEmpty()) {
            Muted(stringResource(R.string.stats_nothing))
        } else {
            stats.byYear.forEach { (year, count) ->
                Row(Modifier.fillMaxWidth()) {
                    Text("$year", Modifier.weight(1f))
                    Text("$count")
                }
            }
        }

        Section(stringResource(R.string.stats_ratings))
        Text(stringResource(R.string.work_avg_objective, average(stats.objectiveAvg, locale)))
        Text(stringResource(R.string.work_avg_personal, average(stats.personalAvg, locale)))
        Text(
            stringResource(R.string.stats_gap, stats.gapAvg?.let { signed(it, locale) } ?: "–"),
            modifier = Modifier.testTag("stats-gap")
        )
        Muted(stringResource(R.string.stats_gap_help))

        Section(
            stringResource(
                if (type ==
                    WorkType.BOOK
                ) {
                    R.string.stats_top_authors
                } else {
                    R.string.stats_top_people
                }
            )
        )
        if (stats.topPeople.isEmpty()) {
            Muted(stringResource(R.string.stats_nothing))
        } else {
            stats.topPeople.forEach { (name, count) ->
                Row(Modifier.fillMaxWidth()) {
                    Text(name, Modifier.weight(1f))
                    Text("$count")
                }
            }
        }
    }
}

/**
 * Works finished per month, the last 12: one series, so one colour and no
 * legend; only the busiest month carries its value, every bar has its own
 * description for screen readers, and the yearly list below is the table view.
 */
@Composable
private fun MonthBars(months: List<Pair<YearMonth, Int>>, locale: Locale) {
    val max = months.maxOfOrNull { it.second } ?: 0
    if (max == 0) {
        Muted(stringResource(R.string.stats_nothing))
        return
    }
    val peak = months.indexOfLast { it.second == max }
    Row(
        Modifier.fillMaxWidth().height(140.dp).testTag("stats-months"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        months.forEachIndexed { index, (month, count) ->
            val name = month.month.getDisplayName(TextStyle.SHORT, locale)
            val description =
                stringResource(R.string.stats_month_value, "$name ${month.year}", count)
            Column(
                Modifier.weight(1f).fillMaxHeight().semantics(mergeDescendants = true) {
                    contentDescription = description
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                if (index == peak) Text("$count", style = MaterialTheme.typography.labelSmall)
                Box(Modifier.weight(1f, fill = false))
                val fraction = count.toFloat() / max
                if (count > 0) {
                    Box(
                        Modifier.fillMaxWidth(0.6f)
                            .fillMaxHeight(fraction * 0.8f)
                            .background(
                                MaterialTheme.colorScheme.primary,
                                RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                            )
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(name.take(1).uppercase(locale), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun Section(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun Muted(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private fun signed(value: Double, locale: Locale): String = String.format(locale, "%+.1f", value)
