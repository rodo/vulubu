package org.quiedeville.vulubu.ui.entries

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.TheaterComedy
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.ui.common.LocalMyTypes
import org.quiedeville.vulubu.ui.common.pluralLabel

fun WorkType.icon(): ImageVector = when (this) {
    WorkType.BOOK -> Icons.AutoMirrored.Filled.MenuBook
    WorkType.FILM -> Icons.Filled.Movie
    WorkType.SERIES -> Icons.Filled.Tv
    WorkType.VIDEO -> Icons.Filled.SmartDisplay
    WorkType.SHOW -> Icons.Filled.TheaterComedy
}

/**
 * Issue #96: one two-state button per type, in place of the tabs. Pressed: filled like
 * "Recommend"; released: outlined, same shape, icon and label (the state never rests on colour
 * alone, and is exposed as `selected`). A tap toggles, never releasing the last pressed one; a
 * long press keeps this type alone, or presses them all again. One line, scrolled on a narrow
 * screen.
 */
@Composable
fun TypeToggles(query: EntryQuery, onQuery: ((EntryQuery) -> EntryQuery) -> Unit) {
    // Issue #146: the kinds of works of my vulubu; nothing to choose with a single one.
    val mine = LocalMyTypes.current
    if (mine.size < 2) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("type-toggles"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        mine.forEach { type ->
            TypeToggle(
                type,
                pressed = type in query.types,
                onClick = { onQuery { it.toggle(type) } },
                onLongClick = { onQuery { it.only(type) } }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TypeToggle(
    type: WorkType,
    pressed: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = ButtonDefaults.shape,
        color = if (pressed) colors.primary else Color.Transparent,
        contentColor = if (pressed) colors.onPrimary else colors.primary,
        border = if (pressed) null else BorderStroke(1.dp, colors.outline),
        modifier = Modifier
            .semantics { selected = pressed }
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = stringResource(R.string.entries_type_only),
                onLongClick = onLongClick,
                onClick = onClick
            )
            .testTag("toggle-${type.apiValue}")
    ) {
        Row(
            Modifier.defaultMinSize(minHeight = ButtonDefaults.MinHeight)
                .padding(ButtonDefaults.ButtonWithIconContentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ButtonDefaults.IconSpacing)
        ) {
            Icon(type.icon(), null, Modifier.size(ButtonDefaults.IconSize))
            Text(stringResource(type.pluralLabel()), style = MaterialTheme.typography.labelLarge)
        }
    }
}
