package org.quiedeville.vulubu.ui.profile

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.ui.common.pluralLabel

/**
 * Issue #146: the kinds of works of my vulubu, the last one cannot be turned off. Issue #166:
 * listed in my [order] (every type, those turned off keep their place), changed by dragging the
 * handle or with "Move up" / "Move down".
 */
@Composable
fun WorkTypesSetting(
    order: List<WorkType>,
    mine: List<WorkType>,
    onWorkTypes: (List<WorkType>) -> Unit,
    onOrder: (List<WorkType>) -> Unit
) {
    // While dragging: the order shown, and the row under the finger with its offset.
    var dragging by remember { mutableStateOf<List<WorkType>?>(null) }
    var dragged by remember { mutableStateOf<WorkType?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableIntStateOf(1) }
    val shown = dragging ?: order

    Column {
        shown.forEachIndexed { index, type ->
            val on = type in mine
            val locked = on && mine.size == 1
            val label = stringResource(type.pluralLabel())
            val isDragged = type == dragged
            Row(
                Modifier.fillMaxWidth()
                    .onSizeChanged { rowHeight = it.height.coerceAtLeast(1) }
                    .zIndex(if (isDragged) 1f else 0f)
                    .offset { IntOffset(0, if (isDragged) offset.roundToInt() else 0) }
                    .alpha(if (isDragged) 0.7f else 1f)
                    .testTag("work-type-row-${type.apiValue}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Filled.DragHandle,
                    null,
                    Modifier.padding(4.dp).testTag("work-type-drag-${type.apiValue}")
                        .pointerInput(order) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    dragging = order
                                    dragged = type
                                    offset = 0f
                                },
                                onDragEnd = {
                                    val result = dragging
                                    dragging = null
                                    dragged = null
                                    offset = 0f
                                    if (result != null && result != order) onOrder(result)
                                },
                                onDragCancel = {
                                    dragging = null
                                    dragged = null
                                    offset = 0f
                                }
                            ) { change, dy ->
                                change.consume()
                                val list = dragging ?: return@detectVerticalDragGestures
                                offset += dy
                                val at = list.indexOf(type)
                                // Past half a row: the row takes the neighbour's place.
                                if (offset > rowHeight / 2f && at < list.lastIndex) {
                                    dragging = moved(list, at, at + 1)
                                    offset -= rowHeight
                                } else if (offset < -rowHeight / 2f && at > 0) {
                                    dragging = moved(list, at, at - 1)
                                    offset += rowHeight
                                }
                            }
                        }
                )
                Row(
                    Modifier.weight(1f)
                        .toggleable(on, enabled = !locked, role = Role.Switch) { checked ->
                            onWorkTypes(if (checked) mine + type else mine - type)
                        }
                        .padding(vertical = 4.dp)
                        .testTag("work-type-${type.apiValue}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, Modifier.weight(1f))
                    Switch(checked = on, onCheckedChange = null, enabled = !locked)
                }
                IconButton(
                    onClick = { onOrder(moved(order, index, index - 1)) },
                    enabled = dragging == null && index > 0,
                    modifier = Modifier.testTag("work-type-up-${type.apiValue}")
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        stringResource(R.string.settings_work_types_move_up, label)
                    )
                }
                IconButton(
                    onClick = { onOrder(moved(order, index, index + 1)) },
                    enabled = dragging == null && index < shown.lastIndex,
                    modifier = Modifier.testTag("work-type-down-${type.apiValue}")
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        stringResource(R.string.settings_work_types_move_down, label)
                    )
                }
            }
        }
        Text(
            stringResource(R.string.settings_work_types_order_hint),
            style = MaterialTheme.typography.bodySmall
        )
    }
}

/** [list] with the item at [from] moved to [to]. */
internal fun <T> moved(list: List<T>, from: Int, to: Int): List<T> {
    if (from !in list.indices || to !in list.indices) return list
    return list.toMutableList().apply { add(to, removeAt(from)) }
}
