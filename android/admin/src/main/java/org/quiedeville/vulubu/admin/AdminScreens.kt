package org.quiedeville.vulubu.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.columnSeries
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.quiedeville.vulubu.core.api.AdminStats
import org.quiedeville.vulubu.core.api.MissingArtwork

private val TYPES = listOf("book", "film", "series", "video")
private val VISIBILITIES = listOf("private", "followers", "public")
private val JOB_STATES = listOf("todo", "doing", "failed")
private val ARTWORK_STATUSES = listOf("ok", "pending", "none", "error")

/**
 * Categorical slots 1-3 of the reference palette (validated all-pairs), light and dark steps;
 * the fourth (videos, issue #17) is a violet chosen apart from them.
 */
@Composable
private fun typeColors(): List<Color> = if (isSystemInDarkTheme()) {
    listOf(Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFA77BEA))
} else {
    listOf(Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF00B894), Color(0xFF8B5CD6))
}

@Composable
private fun typeLabel(type: String) = stringResource(
    when (type) {
        "book" -> R.string.type_books
        "film" -> R.string.type_films
        "video" -> R.string.type_videos
        else -> R.string.type_series
    }
)

@Composable
fun errorText(error: AdminError?): String? = error?.let {
    stringResource(
        when (it) {
            AdminError.NETWORK -> R.string.error_network
            AdminError.CREDENTIALS -> R.string.error_credentials
            AdminError.NOT_STAFF -> R.string.error_not_staff
            AdminError.UNKNOWN -> R.string.error_unknown
        }
    )
}

@Composable
fun AdminLoginScreen(state: AdminState, versionName: String, onLogin: (String, String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
            Text(
                stringResource(R.string.login_staff_only),
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedTextField(
                email,
                {
                    email = it
                },
                label = { Text(stringResource(R.string.field_email)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth().testTag("email")
            )
            OutlinedTextField(
                password,
                {
                    password = it
                },
                label = { Text(stringResource(R.string.field_password)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().testTag("password")
            )
            errorText(state.error)?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("error")
                )
            }
            Button(
                onClick = { onLogin(email, password) },
                enabled = !state.busy && email.isNotBlank() && password.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().testTag("login")
            ) { Text(stringResource(R.string.login_submit)) }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(
                stringResource(R.string.home_version, versionName),
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    state: AdminState,
    onPeriod: (Period) -> Unit,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    onRetryArtwork: (String) -> Unit = {}
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.dashboard_title)) },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.action_refresh))
                    }
                    IconButton(onClick = onLogout, modifier = Modifier.testTag("logout")) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout,
                            stringResource(R.string.action_logout)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(
                padding
            ).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Filters in one row above the charts.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Period.entries.forEach { p ->
                    FilterChip(
                        selected = state.period == p,
                        onClick = { onPeriod(p) },
                        label = { Text(stringResource(p.label())) },
                        modifier = Modifier.testTag("period-${p.api}")
                    )
                }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            errorText(state.error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.stats?.let { Dashboard(it) }
            if (state.stats != null) MissingArtworkCard(state.missing, state.busy, onRetryArtwork)
        }
    }
}

private fun Period.label() = when (this) {
    Period.WEEK -> R.string.period_week
    Period.MONTH -> R.string.period_month
    Period.YEAR -> R.string.period_year
}

@Composable
private fun Dashboard(stats: AdminStats) {
    // ADM-1: users.
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile(
            R.string.users_total,
            stats.users.total,
            Modifier.weight(1f).testTag("users-total")
        )
        StatTile(R.string.users_new, stats.users.new, Modifier.weight(1f).testTag("users-new"))
        StatTile(
            R.string.users_active,
            stats.users.active,
            Modifier.weight(1f).testTag("users-active")
        )
    }
    // ADM-1: entries created in the period, by type.
    ChartCard(R.string.entries_created) {
        Legend(stats.entries.created)
        EntriesChart(stats.entries.series)
    }
    TableCard(R.string.entries_total, listOf("") + TYPES.map { typeLabel(it) }) {
        listOf(
            listOf(stringResource(R.string.entries_label)) +
                TYPES.map { "${stats.entries.total[it] ?: 0}" }
        ) +
            listOf(
                listOf(stringResource(R.string.works_label)) +
                    TYPES.map { "${stats.works[it] ?: 0}" }
            )
    }
    // ADM-2: artwork.
    TableCard(R.string.artwork_by_type, listOf("") + ARTWORK_STATUSES.map { artworkStatus(it) }) {
        // A video's thumbnail is a link, never fetched (issue #17): no artwork row.
        TYPES.filter { it != "video" }.map { t ->
            listOf(typeLabel(t)) +
                ARTWORK_STATUSES.map { "${stats.artwork.byType[t]?.get(it) ?: 0}" }
        }
    }
    val sources = stats.artwork.bySource.toSortedMap()
    if (sources.isNotEmpty()) {
        TableCard(
            R.string.artwork_by_source,
            listOf(
                stringResource(R.string.source_label),
                artworkStatus("ok"),
                stringResource(R.string.success_rate)
            )
        ) {
            sources.map { (source, figures) ->
                val ok = figures["ok"]?.jsonPrimitive?.intOrNull ?: 0
                val rate = figures["success_rate"]?.jsonPrimitive?.content?.toDoubleOrNull()
                listOf(source, "$ok", rate?.let { "${(it * 100).toInt()} %" } ?: "–")
            }
        }
    }
    MoreFigures(stats)
}

/** ADM-4 to 6: top works, visibility of the entries, job queues; #37: versions at login. */
@Composable
private fun MoreFigures(stats: AdminStats) {
    val locale = LocalConfiguration.current.locales[0]
    TYPES.forEach { t ->
        val top = stats.topWorks[t] ?: return@forEach
        if (top.mostFinished.isNotEmpty()) {
            TableCard(
                R.string.top_finished,
                listOf(typeLabel(t), stringResource(R.string.top_count))
            ) {
                top.mostFinished.map { listOf(it.title, "${it.count}") }
            }
        }
        if (top.bestRated.isNotEmpty()) {
            TableCard(
                R.string.top_rated,
                listOf(
                    typeLabel(t),
                    stringResource(R.string.top_rating),
                    stringResource(R.string.top_count)
                )
            ) {
                top.bestRated.map {
                    listOf(
                        it.title,
                        it.ratingObjectiveAvg?.let { a ->
                            "%.1f".format(locale, a)
                        } ?: "–",
                        "${it.count}"
                    )
                }
            }
        }
    }
    TableCard(
        R.string.entries_by_visibility,
        VISIBILITIES.map { visibilityLabel(it) }
    ) {
        listOf(VISIBILITIES.map { "${stats.entries.byVisibility[it] ?: 0}" })
    }
    if (stats.queues.isNotEmpty()) {
        TableCard(R.string.job_queues, listOf("") + JOB_STATES.map { jobState(it) }) {
            stats.queues.toSortedMap().map { (queue, counts) ->
                listOf(queue) + JOB_STATES.map { "${counts[it] ?: 0}" }
            }
        }
    }
    LoginVersions(stats.versions)
}

/** #37: the versions sent by the release app at login (anonymous), most frequent first. */
@Composable
private fun LoginVersions(versions: AdminStats.VersionFigures) {
    val unknown = stringResource(R.string.version_unknown)
    val logins = stringResource(R.string.logins_count)
    if (versions.logins == 0) {
        TableCard(R.string.logins_by_android, emptyList()) {
            listOf(listOf(stringResource(R.string.logins_none)))
        }
        return
    }
    TableCard(R.string.logins_by_android, listOf(stringResource(R.string.android_api), logins)) {
        versions.androidSdk.map { listOf(it.value?.toString() ?: unknown, "${it.count}") }
    }
    TableCard(R.string.logins_by_app, listOf(stringResource(R.string.app_version), logins)) {
        versions.appVersion.map { listOf(it.value ?: unknown, "${it.count}") }
    }
}

/** ADM-3: retry the artwork of a work, from the first provider. */
@Composable
private fun MissingArtworkCard(
    missing: List<MissingArtwork>,
    busy: Boolean,
    onRetry: (String) -> Unit
) {
    ChartCard(R.string.missing_artwork) {
        if (missing.isEmpty()) {
            Text(
                stringResource(R.string.missing_artwork_none),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        missing.forEach { m ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        listOfNotNull(m.title, m.year?.toString()).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        listOfNotNull(
                            typeLabel(m.type),
                            artworkStatus(m.status),
                            m.source,
                            m.lastError
                        )
                            .joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = { onRetry(m.workId) },
                    enabled = !busy,
                    modifier = Modifier.testTag("retry-${m.workId}")
                ) { Text(stringResource(R.string.action_retry)) }
            }
        }
    }
}

@Composable
private fun visibilityLabel(v: String) = stringResource(
    when (v) {
        "public" -> R.string.visibility_public
        "followers" -> R.string.visibility_followers
        else -> R.string.visibility_private
    }
)

@Composable
private fun jobState(s: String) = stringResource(
    when (s) {
        "todo" -> R.string.job_todo
        "doing" -> R.string.job_doing
        else -> R.string.job_failed
    }
)

@Composable
private fun artworkStatus(status: String) = stringResource(
    when (status) {
        "ok" -> R.string.artwork_ok
        "pending" -> R.string.artwork_pending
        "none" -> R.string.artwork_none
        else -> R.string.artwork_error
    }
)

@Composable
private fun StatTile(label: Int, value: Int, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "$value",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                stringResource(label),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ChartCard(title: Int, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** Identity never by color alone: each swatch carries the type's name and its count. */
@Composable
private fun Legend(created: Map<String, Int>) {
    val colors = typeColors()
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        TYPES.forEachIndexed { i, t ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(10.dp).background(colors[i], RoundedCornerShape(2.dp)))
                Text(
                    "${typeLabel(t)} · ${created[t] ?: 0}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("created-$t")
                )
            }
        }
    }
}

@Composable
private fun EntriesChart(series: List<JsonObject>) {
    if (series.isEmpty()) return
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(series) {
        producer.runTransaction {
            columnSeries {
                TYPES.forEach { t -> series(series.map { it[t]?.jsonPrimitive?.intOrNull ?: 0 }) }
            }
        }
    }
    val dates = series.map { it["date"]?.jsonPrimitive?.content.orEmpty() }
    val xFormatter = CartesianValueFormatter { _, value, _ -> axisDateLabel(dates, value) }
    val yFormatter = CartesianValueFormatter { _, value, _ -> value.toInt().toString() }
    val colors = typeColors()
    CartesianChartHost(
        chart = rememberCartesianChart(
            rememberColumnCartesianLayer(
                columnProvider = ColumnCartesianLayer.ColumnProvider.series(
                    colors.map { rememberLineComponent(fill = Fill(it), thickness = 8.dp) }
                ),
                mergeMode = { ColumnCartesianLayer.MergeMode.Stacked }
            ),
            startAxis = VerticalAxis.rememberStart(valueFormatter = yFormatter),
            bottomAxis = HorizontalAxis.rememberBottom(
                valueFormatter = xFormatter,
                itemPlacer = HorizontalAxis.ItemPlacer.aligned(spacing = {
                    maxOf(1, dates.size / 6)
                })
            )
        ),
        modelProducer = producer,
        modifier = Modifier.fillMaxWidth().height(220.dp).testTag("entries-chart")
    )
}

/**
 * Label of the x-axis: the bucket's date as MM-DD. Vico refuses a blank label,
 * and may ask for a position with no bucket (edges of the axis): the position
 * itself then.
 */
fun axisDateLabel(dates: List<String>, value: Double): String {
    val date = dates.getOrNull(value.toInt())
    return when {
        date.isNullOrBlank() -> value.toInt().toString()
        date.length >= 10 -> date.substring(5, 10)
        else -> date
    }
}

/** Counts as a table: also the table view of the chart's totals. */
@Composable
private fun TableCard(
    title: Int,
    header: List<String>,
    rows: @Composable () -> List<List<String>>
) {
    ChartCard(title) {
        val body = rows()
        Row(Modifier.fillMaxWidth()) {
            header.forEach {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
        }
        body.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEachIndexed { i, cell ->
                    Text(
                        cell,
                        Modifier.weight(1f),
                        style = if (i ==
                            0
                        ) {
                            MaterialTheme.typography.labelMedium
                        } else {
                            MaterialTheme.typography.bodyMedium
                        }
                    )
                }
            }
        }
    }
}
