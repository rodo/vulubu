package org.quiedeville.vulubu.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.BookKind

@StringRes
fun BookKind.label(): Int = when (this) {
    BookKind.NOVEL -> R.string.book_kind_novel
    BookKind.SHORT_STORIES -> R.string.book_kind_short_stories
    BookKind.NOVELLA -> R.string.book_kind_novella
    BookKind.POETRY -> R.string.book_kind_poetry
    BookKind.THEATRE -> R.string.book_kind_theatre
    BookKind.TALE -> R.string.book_kind_tale
    BookKind.COMIC -> R.string.book_kind_comic
    BookKind.MANGA -> R.string.book_kind_manga
    BookKind.ESSAY -> R.string.book_kind_essay
    BookKind.BIOGRAPHY -> R.string.book_kind_biography
    BookKind.MEMOIR -> R.string.book_kind_memoir
    BookKind.NARRATIVE -> R.string.book_kind_narrative
    BookKind.DIARY_LETTERS -> R.string.book_kind_diary_letters
    BookKind.REFERENCE -> R.string.book_kind_reference
    BookKind.PRACTICAL -> R.string.book_kind_practical
    BookKind.OTHER -> R.string.book_kind_other
}

/** Issue #24: one form or none; tapping the chosen one again clears it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookKindPicker(
    selected: BookKind?,
    onSelect: (BookKind?) -> Unit,
    modifier: Modifier = Modifier,
    kinds: List<BookKind> = BookKind.entries
) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        kinds.forEach { kind ->
            FilterChip(
                selected = selected == kind,
                onClick = { onSelect(if (selected == kind) null else kind) },
                label = { Text(stringResource(kind.label())) },
                modifier = Modifier.testTag("book-kind-${kind.apiValue}")
            )
        }
    }
}
