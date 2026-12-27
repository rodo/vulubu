package org.quiedeville.vulubu.ui.recommend

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.RecommendationDto
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.data.local.MyEntry
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.Avatar
import org.quiedeville.vulubu.ui.common.UiError
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.common.label

data class InboxState(
    val items: List<RecommendationDto> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: UiError? = null
)

/** SOC-10: my pending recommendations, loaded from the server when the screen opens. */
class InboxViewModel(private val social: SocialRepository) : ViewModel() {
    private val _state = MutableStateFlow(InboxState())
    val state: StateFlow<InboxState> = _state

    fun refresh() = run {
        _state.update { it.copy(loading = true, error = null) }
        try {
            val items = social.recommendations()
            _state.update { InboxState(items = items, loaded = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, error = UiError.from(e)) }
        }
    }

    fun decline(id: Long) = run {
        social.declineRecommendation(id)
        remove(id)
    }

    /** The work is already in my list: nothing to create, the recommendation is accepted. */
    fun acceptOwned(id: Long) = run {
        social.acceptRecommendation(id)
        remove(id)
    }

    fun block(pseudo: String) = run {
        social.setBlocked(pseudo, true)
        social.refreshPendingRecommendations()
        _state.update { s -> s.copy(items = s.items.filter { it.sender.pseudo != pseudo }) }
    }

    private fun remove(id: Long) = _state.update { s ->
        s.copy(items = s.items.filter { it.id != id })
    }

    private fun run(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = UiError.from(e)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    state: InboxState,
    mine: Map<String, MyEntry>,
    onAccept: (RecommendationDto) -> Unit,
    onAcceptOwned: (Long) -> Unit,
    onDecline: (Long) -> Unit,
    onReport: (Long) -> Unit,
    onBlock: (String) -> Unit,
    onWork: (String) -> Unit,
    onUser: (String) -> Unit,
    onOpenEntry: (String) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.inbox_title)) },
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
        LazyColumn(
            Modifier.padding(padding).fillMaxSize().testTag("inbox"),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item { ErrorText(state.error) }
            items(state.items, key = { it.id }) { recommendation ->
                RecommendationCard(
                    recommendation,
                    mine[recommendation.work.id],
                    onAccept = { onAccept(recommendation) },
                    onAcceptOwned = { onAcceptOwned(recommendation.id) },
                    onDecline = { onDecline(recommendation.id) },
                    onReport = { onReport(recommendation.id) },
                    onBlock = { onBlock(recommendation.sender.pseudo) },
                    onWork = onWork,
                    onUser = onUser,
                    onOpenEntry = onOpenEntry
                )
                HorizontalDivider()
            }
            item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    when {
                        state.loading -> CircularProgressIndicator()
                        state.error != null -> TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.action_retry))
                        }
                        state.loaded && state.items.isEmpty() -> Text(
                            stringResource(R.string.inbox_empty),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecommendationCard(
    recommendation: RecommendationDto,
    mine: MyEntry?,
    onAccept: () -> Unit,
    onAcceptOwned: () -> Unit,
    onDecline: () -> Unit,
    onReport: () -> Unit,
    onBlock: () -> Unit,
    onWork: (String) -> Unit,
    onUser: (String) -> Unit,
    onOpenEntry: (String) -> Unit
) {
    val work = recommendation.work
    val type = WorkType.fromApiValue(work.type)
    val sender = recommendation.sender.pseudo
    val tag = "recommendation-${recommendation.id}"
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable { onUser(sender) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Avatar(sender, recommendation.sender.avatarUrl, 32.dp)
                Column {
                    Text(sender, style = MaterialTheme.typography.titleSmall)
                    Text(
                        recommendation.createdAt.take(10),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            CardMenu(sender, tag, onReport, onBlock)
        }
        Row(
            Modifier.clickable { onWork(work.id) },
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            WorkArtwork(
                type,
                work.title,
                work.people.firstOrNull(),
                null,
                work.artwork.thumbnailUrl ?: work.artwork.url,
                Modifier.width(56.dp),
                width = 56.dp
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(work.title, style = MaterialTheme.typography.titleMedium)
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
        if (recommendation.message.isNotBlank()) {
            Text("« ${recommendation.message} »", fontStyle = FontStyle.Italic)
        }
        Row(
            Modifier.align(Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onDecline, modifier = Modifier.testTag("$tag-decline")) {
                Text(stringResource(R.string.action_decline))
            }
            if (mine != null) {
                // Already in my list: no second entry, the recommendation is simply accepted.
                val status = fromApi<EntryStatus>(mine.status) ?: EntryStatus.PLANNED
                AssistChip(
                    onClick = { onOpenEntry(mine.id) },
                    label = {
                        Text(
                            stringResource(
                                R.string.quick_add_in_list,
                                stringResource(status.label(type))
                            )
                        )
                    },
                    modifier = Modifier.testTag("$tag-mine")
                )
                FilledTonalButton(onClick = onAcceptOwned, modifier = Modifier.testTag("$tag-ok")) {
                    Text(stringResource(R.string.action_ok))
                }
            } else {
                FilledTonalButton(onClick = onAccept, modifier = Modifier.testTag("$tag-accept")) {
                    Text(stringResource(R.string.action_accept))
                }
            }
        }
    }
}

@Composable
private fun CardMenu(sender: String, tag: String, onReport: () -> Unit, onBlock: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("$tag-menu")) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_report)) },
                onClick = {
                    open = false
                    onReport()
                },
                modifier = Modifier.testTag("$tag-report")
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.block_pseudo, sender)) },
                onClick = {
                    open = false
                    onBlock()
                },
                modifier = Modifier.testTag("$tag-block")
            )
        }
    }
}
