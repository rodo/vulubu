package org.quiedeville.vulubu.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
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

@Composable
fun RatingDisplay(kind: RatingKind, value: Int, size: Dp = 16.dp) {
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

/** 0 to 5; tapping the current value again goes back to 0. */
@Composable
fun RatingInput(kind: RatingKind, value: Int, onChange: (Int) -> Unit) {
    val label = stringResource(kind.label)
    Row(Modifier.testTag("rating-${kind.name.lowercase()}")) {
        for (i in 1..Rating.MAX) {
            val description = stringResource(R.string.rating_set, label, i)
            IconButton(onClick = {
                onChange(
                    if (value ==
                        i
                    ) {
                        0
                    } else {
                        i
                    }
                )
            }, modifier = Modifier.semantics { contentDescription = description }) {
                Icon(
                    if (i <=
                        value
                    ) {
                        kind.full
                    } else {
                        kind.empty
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
