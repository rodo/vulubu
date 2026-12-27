package org.quiedeville.vulubu.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.core.model.WorkType

fun WorkDto.videoDetails(): WorkDetails.Video? = if (type ==
    WorkType.VIDEO.apiValue
) {
    WorkDetails.parse(WorkType.VIDEO, details) as WorkDetails.Video
} else {
    null
}

/** The facts of a video next to its title: platform and duration (the channel is its person). */
fun videoFacts(details: WorkDetails.Video): List<String> =
    listOfNotNull(details.platformName, details.durationText)

/**
 * Issue #17: "Watch on YouTube", opening the platform's app when installed, else the browser.
 * The app never plays a video. A video the platform no longer shows says so.
 */
@Composable
fun VideoLink(video: WorkDetails.Video?, modifier: Modifier = Modifier) {
    val url = video?.url ?: return
    val context = LocalContext.current
    Column(modifier.testTag("video-link"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (video.unavailableAt != null) {
            Text(
                stringResource(R.string.video_unavailable),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("video-unavailable")
            )
        }
        OutlinedButton(
            onClick = { openVideo(context, url) },
            modifier = Modifier.fillMaxWidth().testTag("watch-video")
        ) {
            Icon(Icons.Filled.PlayArrow, null)
            Text(
                stringResource(R.string.action_watch_on, video.platformName ?: url),
                Modifier.padding(start = 8.dp)
            )
        }
    }
}

/** A plain VIEW intent: the YouTube (or Vimeo, Dailymotion) app takes it if installed. */
fun openVideo(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        openInBrowser(context, url)
    }
}

/**
 * A small mark of the video's platform, drawn rather than shipped as an image: YouTube's play
 * button, Vimeo's "v" and Dailymotion's "d" on their brand colours.
 */
@Composable
fun PlatformBadge(platform: String?, modifier: Modifier = Modifier, height: Dp = 14.dp) {
    val name = when (platform) {
        "youtube" -> "YouTube"
        "vimeo" -> "Vimeo"
        "dailymotion" -> "Dailymotion"
        else -> return
    }
    val (background, width) = when (platform) {
        "youtube" -> Color(0xFFFF0000) to height * 1.4f
        "vimeo" -> Color(0xFF1AB7EA) to height
        else -> Color(0xFF0A0A0A) to height
    }
    Box(
        modifier
            .size(width, height)
            .clip(RoundedCornerShape(height / 4))
            .background(background)
            .semantics { contentDescription = name }
            .testTag("platform-$platform"),
        contentAlignment = Alignment.Center
    ) {
        if (platform == "youtube") {
            Canvas(Modifier.size(height * 0.5f)) {
                val triangle = Path().apply {
                    moveTo(size.width * 0.15f, 0f)
                    lineTo(size.width, size.height / 2)
                    lineTo(size.width * 0.15f, size.height)
                    close()
                }
                drawPath(triangle, Color.White)
            }
        } else {
            Text(
                if (platform == "vimeo") "v" else "d",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = with(LocalDensity.current) { (height * 0.8f).toSp() },
                lineHeight = with(LocalDensity.current) { (height * 0.8f).toSp() }
            )
        }
    }
}
