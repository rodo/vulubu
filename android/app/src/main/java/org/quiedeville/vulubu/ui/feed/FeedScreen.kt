package org.quiedeville.vulubu.ui.feed

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.SharedEntryDto
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.common.LocalMyTypes
import org.quiedeville.vulubu.ui.common.LocalPendingRecommendations
import org.quiedeville.vulubu.ui.common.Paged
import org.quiedeville.vulubu.ui.common.Pager
import org.quiedeville.vulubu.ui.common.PendingBadge
import org.quiedeville.vulubu.ui.common.QuickAdd
import org.quiedeville.vulubu.ui.common.SharedEntryList
import org.quiedeville.vulubu.ui.common.TopLevel
import org.quiedeville.vulubu.ui.common.VulubuBottomBar
import org.quiedeville.vulubu.ui.common.pluralLabel

/** SOC-2: the latest entries of the people I follow, filterable by type. */
class FeedViewModel(private val social: SocialRepository) : ViewModel() {
    private val _type = MutableStateFlow<WorkType?>(null)
    val type: StateFlow<WorkType?> = _type
    val pager = Pager(viewModelScope) { cursor ->
        social.feed(_type.value?.apiValue, cursor).let { it.results to it.next }
    }

    init {
        pager.refresh()
    }

    fun setType(type: WorkType?) {
        _type.value = type
        pager.refresh()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    state: Paged<SharedEntryDto>,
    type: WorkType?,
    onType: (WorkType?) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onAuthor: (String) -> Unit,
    onWork: (String) -> Unit,
    onSearchPeople: () -> Unit,
    onNavigate: (TopLevel) -> Unit,
    onOpen: ((SharedEntryDto) -> Unit)? = null,
    quickAdd: QuickAdd? = null,
    onInbox: (() -> Unit)? = null
) {
    // Issue #146: a kind of work I turned off is not selected any more.
    val mine = LocalMyTypes.current
    LaunchedEffect(mine, type) { if (type != null && type !in mine) onType(null) }
    Scaffold(
        snackbarHost = { quickAdd?.let { SnackbarHost(it.snackbar) } },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feed_title)) },
                actions = {
                    if (onInbox != null) {
                        IconButton(onClick = onInbox, modifier = Modifier.testTag("open-inbox")) {
                            PendingBadge(LocalPendingRecommendations.current) {
                                Icon(Icons.Filled.Inbox, stringResource(R.string.inbox_title))
                            }
                        }
                    }
                    IconButton(
                        onClick = onSearchPeople,
                        modifier = Modifier.testTag("search-people")
                    ) {
                        Icon(Icons.Filled.PersonSearch, stringResource(R.string.action_find_people))
                    }
                }
            )
        },
        bottomBar = { VulubuBottomBar(TopLevel.FEED, onNavigate) }
    ) { padding ->
        Column(Modifier.padding(padding)) {
            // Issue #146: the kinds of works of my vulubu (the server leaves the others out).
            val tabs = listOf<WorkType?>(null) + LocalMyTypes.current
            // A type turned off meanwhile: "all" until the effect below resets it.
            PrimaryTabRow(selectedTabIndex = tabs.indexOf(type).coerceAtLeast(0)) {
                tabs.forEach { t ->
                    Tab(selected = type == t, onClick = { onType(t) }, text = {
                        Text(
                            stringResource(
                                t?.pluralLabel() ?: R.string.type_all
                            )
                        )
                    })
                }
            }
            SharedEntryList(
                state,
                emptyText = stringResource(R.string.feed_empty),
                showAuthor = true,
                showWork = true,
                onAuthor = onAuthor,
                onWork = onWork,
                onLoadMore = onLoadMore,
                onRetry = onRefresh,
                onOpen = onOpen,
                quickAdd = quickAdd
            )
        }
    }
}
