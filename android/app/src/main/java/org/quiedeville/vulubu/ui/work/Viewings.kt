package org.quiedeville.vulubu.ui.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.ViewingDto
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.data.local.ViewingEntity
import org.quiedeville.vulubu.ui.common.Avatar
import org.quiedeville.vulubu.ui.common.label
import org.quiedeville.vulubu.ui.show.formatDate

/** Issue #139: one person's latest viewing of a work, as the work page shows it. */
data class ViewingLine(
    val id: String,
    /** null: mine. */
    val pseudo: String?,
    val avatarUrl: String?,
    val platform: StreamingPlatform?,
    val createdAt: String,
    /** Added on this phone, not sent yet. */
    val pending: Boolean = false
) {
    val isMine: Boolean get() = pseudo == null

    companion object {
        /**
         * The server's latest viewings, with mine waiting on this phone: my latest pending one
         * takes my place at the top, one waiting for deletion is hidden. The server sends mine first.
         */
        fun merge(remote: List<ViewingDto>, local: List<ViewingEntity>): List<ViewingLine> {
            val deleting = local.filter {
                it.syncState == SyncState.DELETING.value
            }.map { it.id }.toSet()
            val pending = local.filter {
                it.syncState == SyncState.PENDING.value
            }.maxByOrNull { it.createdAt }
            val others = remote.filter { !it.isMine }.map {
                ViewingLine(
                    it.id,
                    it.author.pseudo,
                    it.author.avatarUrl,
                    fromApi(it.platform),
                    it.createdAt
                )
            }
            val mine = if (pending != null) {
                ViewingLine(
                    pending.id,
                    null,
                    null,
                    fromApi(pending.platform),
                    pending.createdAt,
                    pending = true
                )
            } else {
                remote.firstOrNull { it.isMine && it.id !in deleting }
                    ?.let {
                        ViewingLine(
                            it.id,
                            null,
                            it.author.avatarUrl,
                            fromApi(it.platform),
                            it.createdAt
                        )
                    }
            }
            return listOfNotNull(mine) + others
        }
    }
}

/** Issue #139: "Watched on…" and the latest viewing of each person I may see. */
@Composable
fun ViewingsSection(
    lines: List<ViewingLine>,
    onAdd: (StreamingPlatform) -> Unit,
    onDelete: (ViewingLine) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.testTag("viewings"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.viewings_title), style = MaterialTheme.typography.titleMedium)
        var open by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("viewing-add")) {
                Text(stringResource(R.string.viewing_add))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                StreamingPlatform.entries.forEach { platform ->
                    DropdownMenuItem(
                        text = { Text(platform.label()) },
                        onClick = {
                            open = false
                            onAdd(platform)
                        },
                        modifier = Modifier.testTag("viewing-platform-${platform.apiValue}")
                    )
                }
            }
        }
        if (lines.isEmpty()) {
            Text(
                stringResource(R.string.viewings_empty),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        lines.forEach { line -> ViewingRow(line, onDelete) }
    }
}

@Composable
private fun ViewingRow(line: ViewingLine, onDelete: (ViewingLine) -> Unit) {
    val who = line.pseudo ?: stringResource(R.string.viewing_me)
    Row(
        Modifier.fillMaxWidth().testTag("viewing-${line.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Avatar(who, line.avatarUrl, size = 28.dp)
        val parts = listOfNotNull(
            who,
            line.platform?.label(),
            runCatching {
                formatDate(
                    Instant.parse(line.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
                )
            }.getOrNull()
        )
        Column(Modifier.weight(1f)) {
            Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            if (line.pending) {
                Text(
                    stringResource(R.string.viewing_pending),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        if (line.isMine) {
            IconButton(onClick = {
                onDelete(line)
            }, modifier = Modifier.testTag("viewing-delete")) {
                Icon(Icons.Filled.Delete, stringResource(R.string.viewing_delete))
            }
        }
    }
}
