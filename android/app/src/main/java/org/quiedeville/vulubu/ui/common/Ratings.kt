package org.quiedeville.vulubu.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.Rating

/** The two ratings (§ 3.5): stars for the objective one, hearts for the personal one. */
enum class RatingKind(val full: ImageVector, val empty: ImageVector, val label: Int) {
    OBJECTIVE(Icons.Filled.Star, Icons.Filled.StarBorder, R.string.rating_objective),
    PERSONAL(Icons.Filled.Favorite, Icons.Filled.FavoriteBorder, R.string.rating_personal)
}

/** A rating, or "not rated" (null), which is not 0 (specifications.md § 3.5). */
@Composable
fun RatingDisplay(kind: RatingKind, value: Int?, size: Dp = 16.dp) {
    if (value == null) {
        val description = stringResource(R.string.rating_none, stringResource(kind.label))
        Row(
            Modifier.semantics(mergeDescendants = true) { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                kind.empty,
                null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(size)
            )
            Text(
                stringResource(R.string.rating_not_rated),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp)
            )
        }
        return
    }
    val description =
        stringResource(R.string.rating_value, stringResource(kind.label), value, Rating.MAX)
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = description }) {
        for (i in 1..Rating.MAX) {
            Icon(
                if (i <= value) kind.full else kind.empty,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(size)
            )
        }
    }
}

/**
 * 0 to 5, or not rated (null, the start of a new entry). Tapping a symbol
 * gives its rating; tapping the first one when it is already the rating goes
 * back to 0; "clear" goes back to not rated (specifications.md § 3.5).
 */
@Composable
fun RatingInput(kind: RatingKind, value: Int?, onChange: (Int?) -> Unit) {
    val label = stringResource(kind.label)
    Row(
        Modifier.testTag("rating-${kind.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 1..Rating.MAX) {
            val description = stringResource(R.string.rating_set, label, i)
            IconButton(
                onClick = { onChange(if (i == 1 && value == 1) 0 else i) },
                modifier = Modifier.semantics { contentDescription = description }
            ) {
                Icon(
                    if (value != null && i <= value) kind.full else kind.empty,
                    contentDescription = null,
                    tint = if (value ==
                        null
                    ) {
                        MaterialTheme.colorScheme.outline
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }
        }
        if (value != null) {
            TextButton(
                onClick = { onChange(null) },
                modifier = Modifier.testTag("clear-${kind.name.lowercase()}")
            ) { Text(stringResource(R.string.rating_clear)) }
        } else {
            Text(
                stringResource(R.string.rating_not_rated),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
