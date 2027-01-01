package org.quiedeville.vulubu.ui.entry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.BorrowedBook
import org.quiedeville.vulubu.data.local.BorrowedLoanEntity
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.common.label
import org.quiedeville.vulubu.ui.show.formatDate

/* Issue #170: the books my friends lent me, read only (only the lender ends a loan). */

@Composable
private fun lenderName(loan: BorrowedLoanEntity) =
    loan.lenderPseudo ?: stringResource(R.string.loan_deleted_account)

private fun day(iso: String): String = runCatching { formatDate(LocalDate.parse(iso)) }
    .getOrDefault(iso)

/** On the detail of my entry of a book a friend lent me: "Lent by <pseudo> since <date>". */
@Composable
fun BorrowedNote(loan: BorrowedLoanEntity) {
    Text(
        stringResource(R.string.borrowed_lent_by, lenderName(loan), day(loan.lentOn)),
        Modifier.testTag("borrowed-open"),
        style = MaterialTheme.typography.titleSmall
    )
}

/**
 * From my profile: the books lent to me now, then those returned, as the last sync found them.
 * A tap opens my entry of the book, or its work page; without an entry, "To read" adds it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BorrowedBooksScreen(
    items: List<BorrowedBook>,
    onOpenEntry: (entryId: String) -> Unit,
    onOpenWork: (workId: String) -> Unit,
    onAdd: (workId: String) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.borrowed_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (items.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize().padding(24.dp)) {
                Text(stringResource(R.string.borrowed_empty), Modifier.testTag("borrowed-empty"))
            }
            return@Scaffold
        }
        val (current, returned) = items.partition { it.loan.returnedOn == null }
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (current.isNotEmpty()) {
                item { Heading(R.string.borrowed_current) }
                items(current, key = { it.loan.id }) {
                    BorrowedRow(it, onOpenEntry, onOpenWork, onAdd)
                }
            }
            if (returned.isNotEmpty()) {
                item { Heading(R.string.loans_returned) }
                items(returned, key = { it.loan.id }) {
                    BorrowedRow(it, onOpenEntry, onOpenWork, onAdd)
                }
            }
        }
    }
}

@Composable
private fun Heading(text: Int) {
    Text(
        stringResource(text),
        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.titleMedium
    )
}

@Composable
private fun BorrowedRow(
    item: BorrowedBook,
    onOpenEntry: (String) -> Unit,
    onOpenWork: (String) -> Unit,
    onAdd: (String) -> Unit
) {
    val loan = item.loan
    val mine = item.myEntryId
    Row(
        Modifier.fillMaxWidth()
            .clickable { if (mine != null) onOpenEntry(mine) else onOpenWork(loan.workId) }
            .padding(horizontal = 16.dp, vertical = 8.dp).testTag("borrowed-${loan.id}"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WorkArtwork(
            WorkType.BOOK,
            item.title,
            item.people.firstOrNull(),
            item.localArtwork,
            item.thumbnailUrl,
            Modifier.width(48.dp)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall)
            val who = lenderName(loan)
            Text(
                if (loan.returnedOn == null) {
                    stringResource(R.string.borrowed_since, who, day(loan.lentOn))
                } else {
                    stringResource(
                        R.string.borrowed_from_to,
                        who,
                        day(loan.lentOn),
                        day(loan.returnedOn)
                    )
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (mine == null) {
            FilledTonalButton(
                onClick = { onAdd(loan.workId) },
                modifier = Modifier.testTag("borrowed-add-${loan.id}")
            ) {
                Icon(Icons.Filled.Add, null)
                Text(
                    stringResource(EntryStatus.PLANNED.label(WorkType.BOOK)),
                    Modifier.padding(start = 4.dp)
                )
            }
        }
    }
}
