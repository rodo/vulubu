package org.quiedeville.vulubu.ui.common

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.BookFormat
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.LanguageVersion
import org.quiedeville.vulubu.core.model.Medium
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.core.model.Visibility
import org.quiedeville.vulubu.core.model.WorkType

/* String resources of the values shown on screen. */

@StringRes
fun WorkType.label(): Int = when (this) {
    WorkType.BOOK -> R.string.type_book
    WorkType.FILM -> R.string.type_film
    WorkType.SERIES -> R.string.type_series
    WorkType.VIDEO -> R.string.type_video
    WorkType.SHOW -> R.string.type_show
}

@StringRes
fun WorkType.pluralLabel(): Int = when (this) {
    WorkType.BOOK -> R.string.type_books
    WorkType.FILM -> R.string.type_films
    WorkType.SERIES -> R.string.type_series_plural
    WorkType.VIDEO -> R.string.type_videos
    WorkType.SHOW -> R.string.type_shows
}

/** "To read" / "read" for a book, "to watch" / "watched" for a film, a series or a video (FIC-3). */
@StringRes
fun EntryStatus.label(type: WorkType): Int = when (this) {
    EntryStatus.PLANNED -> if (type ==
        WorkType.BOOK
    ) {
        R.string.status_planned_book
    } else {
        R.string.status_planned_screen
    }
    EntryStatus.FINISHED -> if (type ==
        WorkType.BOOK
    ) {
        R.string.status_finished_book
    } else {
        R.string.status_finished_screen
    }
    EntryStatus.ABANDONED -> R.string.status_abandoned
    EntryStatus.IN_PROGRESS -> R.string.status_in_progress
}

@StringRes
fun Visibility.label(): Int = when (this) {
    Visibility.PRIVATE -> R.string.visibility_private
    Visibility.FRIENDS -> R.string.visibility_friends
    Visibility.PUBLIC -> R.string.visibility_public
}

@StringRes
fun BookFormat.label(): Int = when (this) {
    BookFormat.PAPER -> R.string.format_paper
    BookFormat.EBOOK -> R.string.format_ebook
    BookFormat.AUDIO -> R.string.format_audio
}

@StringRes
fun Medium.label(): Int = when (this) {
    Medium.CINEMA -> R.string.medium_cinema
    Medium.TV -> R.string.medium_tv
    Medium.STREAMING -> R.string.medium_streaming
    Medium.PHYSICAL -> R.string.medium_physical
}

/** Issue #139: the brand, or "Other" in the app's language. */
@Composable
fun StreamingPlatform.label(): String = brand ?: stringResource(R.string.platform_other)

@StringRes
fun LanguageVersion.label(): Int = when (this) {
    LanguageVersion.VO -> R.string.version_vo
    LanguageVersion.VF -> R.string.version_vf
    LanguageVersion.VOST -> R.string.version_vost
}
