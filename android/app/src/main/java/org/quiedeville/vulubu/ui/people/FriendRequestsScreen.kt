package org.quiedeville.vulubu.ui.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.FriendRequestDto
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.Avatar
import org.quiedeville.vulubu.ui.common.UiError

data class FriendRequestsState(
    val items: List<FriendRequestDto> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: UiError? = null
)

/** SOC-11, screen 16: the friend requests I received, online only. */
class FriendRequestsViewModel(private val social: SocialRepository) : ViewModel() {
    private val _state = MutableStateFlow(FriendRequestsState())
    val state: StateFlow<FriendRequestsState> = _state

    init {
        refresh()
    }

    fun refresh() = run {
        _state.update { it.copy(loading = true, error = null) }
        _state.value = FriendRequestsState(items = social.friendRequests(), loaded = true)
    }

    /** Accepting makes us friends and followers of each other (done by the server). */
    fun accept(id: Long) = run {
        social.acceptFriendRequest(id)
        remove(id)
    }

    /** Silent: the sender is never told, and may ask again only after 30 days. */
    fun decline(id: Long) = run {
        social.declineFriendRequest(id)
        remove(id)
    }

    /** SOC-8: a block also ends the request (and any friendship) in both directions. */
    fun block(pseudo: String) = run {
        social.setBlocked(pseudo, true)
        _state.update { s -> s.copy(items = s.items.filter { it.sender.pseudo != pseudo }) }
        social.refreshPendingFriendRequests()
    }

    private fun remove(id: Long) = _state.update { s ->
        s.copy(items = s.items.filter { it.id != id })
    }

    private fun run(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = UiError.from(e)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendRequestsScreen(
    state: FriendRequestsState,
    onAccept: (Long) -> Unit,
    onDecline: (Long) -> Unit,
    onBlock: (String) -> Unit,
    onUser: (String) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.friend_requests_title)) },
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
        Column(Modifier.padding(padding).fillMaxSize().testTag("friend-requests")) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            ErrorText(state.error)
            if (state.loaded && state.items.isEmpty()) {
                Text(stringResource(R.string.friend_requests_empty), Modifier.padding(16.dp))
            }
            LazyColumn {
                items(state.items, key = { it.id }) { request ->
                    RequestRow(request, onAccept, onDecline, onBlock, onUser)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun RequestRow(
    request: FriendRequestDto,
    onAccept: (Long) -> Unit,
    onDecline: (Long) -> Unit,
    onBlock: (String) -> Unit,
    onUser: (String) -> Unit
) {
    val pseudo = request.sender.pseudo
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("friend-request-${request.id}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.weight(1f).clickable { onUser(pseudo) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Avatar(pseudo, request.sender.avatarUrl)
                Column {
                    Text(pseudo, style = MaterialTheme.typography.titleMedium)
                    Text(request.createdAt.take(10), style = MaterialTheme.typography.bodySmall)
                }
            }
            BlockMenu(pseudo, onBlock)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onDecline(request.id) },
                modifier = Modifier.testTag("decline-friend-${request.id}")
            ) { Text(stringResource(R.string.friend_decline)) }
            Button(
                onClick = { onAccept(request.id) },
                modifier = Modifier.testTag("accept-friend-${request.id}")
            ) { Text(stringResource(R.string.friend_accept_request)) }
        }
    }
}

@Composable
private fun BlockMenu(pseudo: String, onBlock: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag("friend-menu-$pseudo")) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.block_pseudo, pseudo)) },
                onClick = {
                    open = false
                    onBlock(pseudo)
                },
                modifier = Modifier.testTag("block-$pseudo")
            )
        }
    }
}
