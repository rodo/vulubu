package org.quiedeville.vulubu.ui.show

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.AttributionDto
import org.quiedeville.vulubu.core.api.PerformanceDto
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.ShowKind
import org.quiedeville.vulubu.core.model.ShowRole
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.PerformanceWithVenue

/** A performance as screens 5, 6 and 11 show it, from the server or from Room. */
data class PerformanceLine(
    val id: String,
    val venue: String,
    val city: String?,
    val hall: String?,
    val date: LocalDate?,
    val startsAt: LocalTime?,
    val endsAt: LocalTime?,
    val canceled: Boolean
) {
    companion object {
        fun of(p: PerformanceDto) = PerformanceLine(
            p.id,
            p.venue.name,
            p.venue.city,
            p.hall,
            parseDate(p.startsOn),
            parseTime(p.startsAt),
            parseTime(p.endsAt),
            p.canceled
        )

        fun of(p: PerformanceWithVenue) = PerformanceLine(
            p.performance.id,
            p.venue.name,
            p.venue.city,
            p.performance.hall,
            parseDate(p.performance.startsOn),
            parseTime(p.performance.startsAt),
            parseTime(p.performance.endsAt),
            p.performance.canceled
        )

        /** Upcoming first (soonest first), then the past ones (latest first), then the undated. */
        fun ordered(
            lines: List<PerformanceLine>,
            today: LocalDate = LocalDate.now()
        ): List<PerformanceLine> {
            val (dated, undated) = lines.partition { it.date != null }
            val (upcoming, past) = dated.partition { !it.date!!.isBefore(today) }
            return upcoming.sortedWith(compareBy({ it.date }, { it.startsAt })) +
                past.sortedWith(
                    compareByDescending<PerformanceLine> {
                        it.date
                    }.thenByDescending { it.startsAt }
                ) +
                undated
        }
    }
}

fun WorkDto.showDetails(): WorkDetails.Show? = if (type ==
    WorkType.SHOW.apiValue
) {
    WorkDetails.parse(WorkType.SHOW, details) as WorkDetails.Show
} else {
    null
}

/** The names of a role, as stored in the details. */
fun WorkDetails.Show.names(role: ShowRole): List<String> = when (role) {
    ShowRole.PLAYWRIGHTS -> playwrights
    ShowRole.DIRECTORS -> directors
    ShowRole.CAST -> cast
    ShowRole.PERFORMERS -> performers
    ShowRole.OPENING_ACTS -> openingActs
}

/** OEU-18: what a reader may still fill: the empty roles of the kind, the company, the URL. */
fun WorkDetails.Show.missing(): Boolean {
    val kind = ShowKind.fromApiValue(kind)
    return ShowRole.entries.any { it.allowedFor(kind) && names(it).isEmpty() } ||
        company.isNullOrBlank() ||
        url.isNullOrBlank()
}

/**
 * Screens 5, 6 and 11 (issue #80): kind, people with their labels, company, duration, the link
 * to the show's page, then the performances, upcoming first. [seen] marks the entry's.
 * [onComplete] adds a pencil while something is missing; [onAddPerformance] the OEU-18 button.
 */
@Composable
fun ShowBlock(
    show: WorkDetails.Show,
    performances: List<PerformanceLine>,
    modifier: Modifier = Modifier,
    seen: String? = null,
    onComplete: (() -> Unit)? = null,
    onAddPerformance: (() -> Unit)? = null
) {
    val uri = LocalUriHandler.current
    Column(modifier.testTag("show-block"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val facts = listOfNotNull(
                    ShowKind.fromApiValue(show.kind)?.let { stringResource(it.label()) },
                    show.durationMinutes?.let { stringResource(R.string.detail_minutes, it) }
                )
                if (facts.isNotEmpty()) {
                    Text(
                        facts.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                ShowRole.entries.forEach { role ->
                    val names = show.names(role)
                    if (names.isNotEmpty()) {
                        Text(
                            stringResource(role.creditLabel(), names.joinToString(", ")),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("credit-${role.field}")
                        )
                    }
                }
                show.company?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        stringResource(R.string.credit_company, it),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            if (onComplete != null && show.missing()) {
                IconButton(onClick = onComplete, modifier = Modifier.testTag("complete-show")) {
                    Icon(Icons.Filled.Edit, stringResource(R.string.show_details_title))
                }
            }
        }
        show.url?.takeIf { it.isNotBlank() }?.let { url ->
            TextButton(onClick = {
                runCatching { uri.openUri(url) }
            }, modifier = Modifier.testTag("show-url")) {
                Text(stringResource(R.string.show_page_link))
            }
        }
        Text(
            stringResource(R.string.performances_title),
            style = MaterialTheme.typography.titleSmall
        )
        val lines = PerformanceLine.ordered(performances)
        if (lines.isEmpty()) {
            Text(
                stringResource(R.string.form_performance_none),
                style = MaterialTheme.typography.bodySmall
            )
        }
        lines.forEach { p ->
            val text = listOfNotNull(
                placeText(p.venue, p.city, p.hall),
                whenText(p.date, p.startsAt, p.endsAt),
                stringResource(R.string.performance_canceled).takeIf { p.canceled }
            ).joinToString(" · ")
            Text(
                if (p.id == seen) stringResource(R.string.performance_seen, text) else text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (p.id == seen) FontWeight.Bold else null,
                color = with(MaterialTheme.colorScheme) {
                    if (p.canceled) onSurfaceVariant else onSurface
                },
                modifier = Modifier.testTag("show-performance-${p.id}")
            )
        }
        if (onAddPerformance != null) {
            OutlinedButton(
                onClick = onAddPerformance,
                modifier = Modifier.testTag("add-performance")
            ) {
                Text(stringResource(R.string.performance_add))
            }
        }
    }
}

/** § 7 (issue #88): data reused under an open licence credit their source, e.g. the BnF. */
@Composable
fun SourceAttribution(attribution: AttributionDto, modifier: Modifier = Modifier) {
    Text(
        listOfNotNull(
            stringResource(R.string.source_attribution, attribution.source),
            attribution.producer,
            attribution.license
        )
            .joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.testTag("source-attribution")
    )
}

/** § 7: a show taken from DATAtourisme credits its source and producer (Licence Ouverte). */
@Composable
fun ShowAttribution(producer: String?, modifier: Modifier = Modifier) {
    Text(
        listOfNotNull(
            stringResource(R.string.datatourisme_source),
            producer,
            stringResource(R.string.datatourisme_license)
        )
            .joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.testTag("show-attribution")
    )
}
