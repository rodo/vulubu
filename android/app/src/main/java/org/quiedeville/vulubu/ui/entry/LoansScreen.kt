package org.quiedeville.vulubu.ui.entry

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.data.local.BorrowedBook
import org.quiedeville.vulubu.data.local.LentBook

/**
 * Screen 18 (FIC-8, issue #170), from my profile: my loans in one screen, a "Borrowed" tab first,
 * then a "Lent" tab. The tab shown survives a trip to an entry and back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoansScreen(
    borrowed: List<BorrowedBook>,
    lent: List<LentBook>,
    onOpenEntry: (entryId: String) -> Unit,
    onOpenWork: (workId: String) -> Unit,
    onAdd: (workId: String) -> Unit,
    onBack: () -> Unit
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.loans_screen_title)) },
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
        Column(Modifier.padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    text = { Text(stringResource(R.string.loans_tab_borrowed)) },
                    modifier = Modifier.testTag("loans-tab-borrowed")
                )
                Tab(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    text = { Text(stringResource(R.string.loans_tab_lent)) },
                    modifier = Modifier.testTag("loans-tab-lent")
                )
            }
            if (tab == 0) {
                BorrowedBooksList(borrowed, onOpenEntry, onOpenWork, onAdd)
            } else {
                LentBooksList(lent, onOpenEntry)
            }
        }
    }
}
