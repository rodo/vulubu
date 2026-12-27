package org.quiedeville.vulubu.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.BookshopLink
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.core.model.WorkType

/** Where to buy a book from an independent bookshop; empty for a film, a series or a book without ISBN. */
fun WorkDetails.bookshopLinks(): List<BookshopLink> =
    (this as? WorkDetails.Book)?.bookshopLinks.orEmpty()

fun WorkDto.bookshopLinks(): List<BookshopLink> = if (type ==
    WorkType.BOOK.apiValue
) {
    WorkDetails.parse(WorkType.BOOK, details).bookshopLinks()
} else {
    emptyList()
}

/** Issue #42: a heading, then one button per platform; nothing without a link. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookshopLinks(links: List<BookshopLink>, modifier: Modifier = Modifier) {
    if (links.isEmpty()) return
    val context = LocalContext.current
    Column(modifier.testTag("bookshops"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.bookshops_title), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            links.forEachIndexed { index, link ->
                OutlinedButton(
                    onClick = { openInBrowser(context, link.url) },
                    modifier = Modifier.testTag("bookshop-$index")
                ) { Text(link.name) }
            }
        }
    }
}

/** In a Custom Tab, else in any browser; never in a WebView. */
fun openInBrowser(context: Context, url: String) {
    val uri = Uri.parse(url)
    try {
        CustomTabsIntent.Builder().build().launchUrl(context, uri)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            // No browser at all: nothing to open.
        }
    }
}
