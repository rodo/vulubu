package org.quiedeville.vulubu.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import java.io.File
import org.quiedeville.vulubu.core.model.WorkType

/** The hue of each type, shared by generated artworks and the frame of the entries. */
private fun WorkType.hue(): Float = when (this) {
    WorkType.BOOK -> 28f
    WorkType.FILM -> 222f
    WorkType.SERIES -> 152f
    WorkType.VIDEO -> 280f
    WorkType.SHOW -> 340f
}

/** Background colour of a generated artwork: by type, a little different for each title (VIS-3). */
fun generatedColor(type: WorkType, title: String): Color {
    val shade = (title.hashCode() and 0x7fffffff) % 5
    return Color.hsl(type.hue(), 0.45f, 0.28f + shade * 0.05f)
}

/** The frame colour of a type, lighter on a dark background. */
fun typeAccent(type: WorkType, dark: Boolean): Color =
    if (dark) Color.hsl(type.hue(), 0.55f, 0.65f) else Color.hsl(type.hue(), 0.55f, 0.45f)

/** VIS-3: a cover drawn from the title and the person, never a broken image. */
@Composable
fun GeneratedArtwork(
    type: WorkType,
    title: String,
    person: String?,
    modifier: Modifier = Modifier,
    small: Boolean = false
) {
    Box(
        modifier
            .background(generatedColor(type, title))
            .padding(if (small) 4.dp else 12.dp)
            .testTag("generated-artwork"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = if (small) 9.sp else 18.sp,
                lineHeight = if (small) 10.sp else 22.sp,
                textAlign = TextAlign.Center,
                maxLines = if (small) 4 else 5,
                overflow = TextOverflow.Ellipsis
            )
            if (!person.isNullOrBlank() && !small) {
                Text(
                    person,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
            }
        }
    }
}

/**
 * The artwork of a work: the local copy first (offline), then the server's
 * image, and the generated artwork while loading, when absent or on error.
 */
@Composable
fun WorkArtwork(
    type: WorkType,
    title: String,
    person: String?,
    localPath: String?,
    url: String?,
    modifier: Modifier = Modifier,
    width: Dp? = null
) {
    val small = width != null && width < 80.dp
    // A video's thumbnail is landscape (issue #17); covers and posters are portrait.
    val ratio = if (type == WorkType.VIDEO) 16f / 9f else 2f / 3f
    val shaped = modifier.aspectRatio(ratio).clip(RoundedCornerShape(if (small) 4.dp else 8.dp))
    val model: Any? = localPath?.let(::File)?.takeIf { it.exists() } ?: url
    if (model == null) {
        GeneratedArtwork(type, title, person, shaped, small)
        return
    }
    SubcomposeAsyncImage(
        model = model,
        contentDescription = title,
        contentScale = ContentScale.Crop,
        modifier = shaped,
        loading = { GeneratedArtwork(type, title, person, Modifier.fillMaxSize(), small) },
        error = { GeneratedArtwork(type, title, person, Modifier.fillMaxSize(), small) }
    )
}
