package org.quiedeville.vulubu.ui.entry

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.FriendDto
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.LentBook
import org.quiedeville.vulubu.data.local.LoanEntity
import org.quiedeville.vulubu.ui.common.Avatar
import org.quiedeville.vulubu.ui.common.WorkArtwork
import org.quiedeville.vulubu.ui.show.formatDate

/* FIC-8 (issue #160): one of my books lent to a friend, until I get it back. */

@Composable
private fun borrowerName(loan: LoanEntity) =
    loan.borrowerPseudo ?: stringResource(R.string.loan_deleted_account)

private fun day(iso: String): String = runCatching { formatDate(LocalDate.parse(iso)) }
    .getOrDefault(iso)

/** On the detail of one of my books: Lend, or the open loan and "I got it back"; then the past. */
@Composable
fun LoanSection(loans: List<LoanEntity>, onLend: () -> Unit, onGetBack: () -> Unit) {
    val open = loans.firstOrNull { it.returnedOn == null }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (open == null) {
            OutlinedButton(onClick = onLend, modifier = Modifier.testTag("lend")) {
                Text(stringResource(R.string.loan_lend))
            }
        } else {
            Text(
                stringResource(R.string.loan_lent_to, borrowerName(open), day(open.lentOn)),
                Modifier.testTag("loan-open"),
                style = MaterialTheme.typography.titleSmall
            )
            OutlinedButton(onClick = onGetBack, modifier = Modifier.testTag("got-back")) {
                Text(stringResource(R.string.loan_got_back))
            }
        }
        loans.filter { it.returnedOn != null }.forEach { past ->
            Text(
                stringResource(
                    R.string.loan_past,
                    borrowerName(past),
                    day(past.lentOn),
                    day(past.returnedOn.orEmpty())
                ),
                Modifier.testTag("loan-past"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Lend: my friends (`me/friends/`, never a blocked user) to pick the borrower. The list needs
 * the network; the loan itself is saved offline like any change of the entry.
 */
@Composable
fun LendDialog(
    loadFriends: suspend () -> List<FriendDto>,
    onPick: (FriendDto) -> Unit,
    onDismiss: () -> Unit
) {
    var friends by remember { mutableStateOf<List<FriendDto>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            friends = loadFriends()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.loan_pick_friend)) },
        text = {
            val list = friends
            when {
                failed -> Text(
                    stringResource(R.string.loan_friends_offline),
                    Modifier.testTag("lend-offline"),
                    color = MaterialTheme.colorScheme.error
                )
                list == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                list.isEmpty() -> Text(
                    stringResource(R.string.loan_no_friends),
                    Modifier.testTag("lend-no-friends")
                )
                else -> LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(list, key = { it.pseudo }) { friend ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(friend) }
                                .padding(vertical = 8.dp).testTag("lend-to-${friend.pseudo}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Avatar(friend.pseudo, friend.avatarUrl)
                            Text(friend.pseudo)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

/** Screen 18, from my profile: my books lent now, then those returned; a tap opens the entry. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LentBooksScreen(items: List<LentBook>, onOpen: (entryId: String) -> Unit, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.loans_title)) },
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
        val (current, returned) = items.partition { it.loan.returnedOn == null }
        if (items.isEmpty()) {
            Box(Modifier.padding(padding).fillMaxSize().padding(24.dp)) {
                Text(stringResource(R.string.loans_empty), Modifier.testTag("loans-empty"))
            }
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (current.isNotEmpty()) {
                item { Heading(R.string.loans_current) }
                items(current, key = { it.loan.id }) { LentRow(it, onOpen) }
            }
            if (returned.isNotEmpty()) {
                item { Heading(R.string.loans_returned) }
                items(returned, key = { it.loan.id }) { LentRow(it, onOpen) }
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
private fun LentRow(item: LentBook, onOpen: (String) -> Unit) {
    val loan = item.loan
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(loan.entryId) }
            .padding(horizontal = 16.dp, vertical = 8.dp).testTag("lent-${loan.id}"),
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
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall)
            val who = borrowerName(loan)
            Text(
                if (loan.returnedOn == null) {
                    stringResource(R.string.loans_since, who, day(loan.lentOn))
                } else {
                    stringResource(
                        R.string.loans_from_to,
                        who,
                        day(loan.lentOn),
                        day(loan.returnedOn)
                    )
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
