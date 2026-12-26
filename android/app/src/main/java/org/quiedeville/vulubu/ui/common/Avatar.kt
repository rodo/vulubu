package org.quiedeville.vulubu.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage

/** A user's avatar, or the first letter of their username. */
@Composable
fun Avatar(pseudo: String, url: String?, size: Dp = 40.dp) {
    val shaped = Modifier.size(size).clip(CircleShape)
    val initial: @Composable () -> Unit = {
        Box(
            shaped.background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                pseudo.take(1).uppercase(),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontSize = (size.value * 0.45f).sp
            )
        }
    }
    if (url == null) {
        initial()
    } else {
        SubcomposeAsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = shaped,
            loading = { initial() },
            error = { initial() }
        )
    }
}
