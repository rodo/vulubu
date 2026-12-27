package org.quiedeville.vulubu.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.data.local.MyEntry
import org.quiedeville.vulubu.data.repo.EntryRepository

/**
 * SOC-9: add a work I am looking at to my own list in one tap.
 * [mine] is my latest entry of each work, read from Room so it works offline
 * and shows a quick-add at once.
 */
@Stable
class QuickAdd(
    val mine: Map<String, MyEntry>,
    val snackbar: SnackbarHostState,
    val onAdd: (WorkDto, EntryStatus) -> Unit,
    /** Opens one of my entries, by its id. */
    val onOpen: (String) -> Unit
)

/** The two statuses a quick-add offers. */
val QuickAddStatuses = listOf(EntryStatus.PLANNED, EntryStatus.FINISHED)

/**
 * Writes the entry in Room (synced like any other), then shows a snackbar
 * whose action edits the new entry.
 */
@Composable
fun rememberQuickAdd(
    entries: EntryRepository,
    defaultVisibility: () -> String,
    onEdit: (String) -> Unit,
    onOpen: (String) -> Unit
): QuickAdd {
    val flow = remember(entries) { entries.observeMine() }
    val mine by flow.collectAsState(initial = emptyMap())
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    return QuickAdd(mine, snackbar, onAdd = { work, status ->
        scope.launch {
            val id = entries.quickAdd(work, status, defaultVisibility())
            val label = resources.getString(status.label(WorkType.fromApiValue(work.type)))
            val result = snackbar.showSnackbar(
                resources.getString(R.string.quick_add_done, label),
                actionLabel = resources.getString(R.string.action_edit),
                withDismissAction = true
            )
            if (result == SnackbarResult.ActionPerformed) onEdit(id)
        }
    }, onOpen = onOpen)
}

/** On the work page: two buttons, or "In your list: <status>" once I have an entry. */
@Composable
fun WorkQuickAdd(work: WorkDto, quickAdd: QuickAdd, modifier: Modifier = Modifier) {
    val type = WorkType.fromApiValue(work.type)
    val mine = quickAdd.mine[work.id]
    if (mine != null) {
        MyEntryChip(mine, type, quickAdd.onOpen, modifier.testTag("work-my-entry"))
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { quickAdd.onAdd(work, EntryStatus.PLANNED) },
                modifier = Modifier.testTag("work-add-planned")
            ) {
                Icon(Icons.Filled.Add, null)
                Text(
                    stringResource(EntryStatus.PLANNED.label(type)),
                    Modifier.padding(start = 4.dp)
                )
            }
            OutlinedButton(
                onClick = { quickAdd.onAdd(work, EntryStatus.FINISHED) },
                modifier = Modifier.testTag("work-add-finished")
            ) {
                Icon(Icons.Filled.Check, null)
                Text(
                    stringResource(EntryStatus.FINISHED.label(type)),
                    Modifier.padding(start = 4.dp)
                )
            }
        }
    }
}

/**
 * On a shared entry card: a split button. Its main part adds the work as
 * "to read / to watch" in one tap; its arrow opens the other choice ("read / watched").
 * Once I have an entry, my status takes its place.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CardQuickAdd(work: WorkDto, cardId: String, quickAdd: QuickAdd) {
    val type = WorkType.fromApiValue(work.type)
    val mine = quickAdd.mine[work.id]
    if (mine != null) {
        MyEntryChip(mine, type, quickAdd.onOpen, Modifier.testTag("my-entry-$cardId"))
        return
    }
    var open by remember { mutableStateOf(false) }
    val height = SplitButtonDefaults.ExtraSmallContainerHeight
    val more = stringResource(R.string.quick_add_more)
    Box {
        SplitButtonLayout(
            leadingButton = {
                SplitButtonDefaults.OutlinedLeadingButton(
                    onClick = { quickAdd.onAdd(work, EntryStatus.PLANNED) },
                    modifier = Modifier.heightIn(min = height).testTag("quick-add-$cardId"),
                    shapes = SplitButtonDefaults.leadingButtonShapesFor(height),
                    contentPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(height)
                ) {
                    Icon(
                        Icons.Filled.Add,
                        null,
                        Modifier.size(SplitButtonDefaults.leadingButtonIconSizeFor(height))
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(EntryStatus.PLANNED.label(type)))
                }
            },
            trailingButton = {
                SplitButtonDefaults.OutlinedTrailingButton(
                    checked = open,
                    onCheckedChange = { open = it },
                    modifier = Modifier.heightIn(min = height)
                        .semantics { contentDescription = more }
                        .testTag("quick-add-more-$cardId"),
                    shapes = SplitButtonDefaults.trailingButtonShapesFor(height),
                    contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(height)
                ) {
                    val rotation by animateFloatAsState(if (open) 180f else 0f)
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        null,
                        Modifier.size(SplitButtonDefaults.trailingButtonIconSizeFor(height))
                            .graphicsLayer { rotationZ = rotation }
                    )
                }
            }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            QuickAddStatuses.filter { it != EntryStatus.PLANNED }.forEach { status ->
                DropdownMenuItem(
                    text = { Text(stringResource(status.label(type))) },
                    onClick = {
                        open = false
                        quickAdd.onAdd(work, status)
                    },
                    leadingIcon = { Icon(Icons.Filled.Check, null) },
                    modifier = Modifier.testTag("quick-add-${status.apiValue}")
                )
            }
        }
    }
}

@Composable
private fun MyEntryChip(
    mine: MyEntry,
    type: WorkType,
    onOpen: (String) -> Unit,
    modifier: Modifier
) {
    val status = fromApi<EntryStatus>(mine.status) ?: EntryStatus.PLANNED
    AssistChip(
        onClick = { onOpen(mine.id) },
        label = {
            Text(stringResource(R.string.quick_add_in_list, stringResource(status.label(type))))
        },
        modifier = modifier
    )
}
