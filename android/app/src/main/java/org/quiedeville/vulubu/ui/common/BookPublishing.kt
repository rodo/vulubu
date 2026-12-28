package org.quiedeville.vulubu.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.BookKind
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.core.model.WorkType

fun WorkDto.bookDetails(): WorkDetails.Book? = if (type ==
    WorkType.BOOK.apiValue
) {
    WorkDetails.parse(WorkType.BOOK, details) as WorkDetails.Book
} else {
    null
}

/**
 * Issue #39: a book's publisher and collection, with their labels. [onComplete] (a reader who can
 * fill a missing one) adds a pencil while one of them is empty.
 */
@Composable
fun BookPublishing(
    book: WorkDetails.Book,
    modifier: Modifier = Modifier,
    onComplete: (() -> Unit)? = null
) {
    val kind = BookKind.fromApiValue(book.kind)
    val missing = book.publisher.isNullOrBlank() || book.collection.isNullOrBlank() || kind == null
    if (book.publisher.isNullOrBlank() &&
        book.collection.isNullOrBlank() &&
        kind == null &&
        onComplete == null
    ) {
        return
    }
    Row(modifier.testTag("book-publishing"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f, fill = false)) {
            // Issue #24
            kind?.let {
                Text(
                    stringResource(R.string.detail_book_kind, stringResource(it.label())),
                    Modifier.testTag("book-kind"),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            book.publisher?.takeIf { it.isNotBlank() }?.let {
                Text(
                    stringResource(R.string.detail_publisher, it),
                    Modifier.testTag("book-publisher"),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            book.collection?.takeIf { it.isNotBlank() }?.let {
                Text(
                    stringResource(R.string.detail_collection, it),
                    Modifier.testTag("book-collection"),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (book.publisher.isNullOrBlank() && book.collection.isNullOrBlank() && kind == null) {
                Text(
                    stringResource(R.string.book_publishing_missing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (missing && onComplete != null) {
            IconButton(onClick = onComplete, modifier = Modifier.testTag("complete-book")) {
                Icon(Icons.Filled.Edit, stringResource(R.string.book_details_title))
            }
        }
    }
}
