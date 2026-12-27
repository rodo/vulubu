package org.quiedeville.vulubu.ui.recommend

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.FriendDto
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.Avatar
import org.quiedeville.vulubu.ui.common.UiError

const val RECOMMEND_MESSAGE_MAX = 280

data class RecommendState(
    val friends: List<FriendDto>? = null,
    val busy: Boolean = false,
    /** Number of recipients, once sent. */
    val sent: Int? = null,
    val error: UiError? = null
)

/** SOC-10: recommend a work to one or more mutual follows. */
class RecommendViewModel(private val social: SocialRepository, private val workId: String) :
    ViewModel() {
    private val _state = MutableStateFlow(RecommendState())
    val state: StateFlow<RecommendState> = _state

    init {
        load()
    }

    fun load() = launch {
        _state.update { it.copy(friends = social.friends(workId), busy = false) }
    }

    fun send(recipients: List<String>, message: String) = launch {
        val sent = social.recommend(workId, recipients, message)
        _state.update { it.copy(busy = false, sent = sent) }
    }

    private fun launch(action: suspend () -> Unit) {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = UiError.from(e)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecommendScreen(
    title: String,
    state: RecommendState,
    onSend: (List<String>, String) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var message by rememberSaveable { mutableStateOf("") }
    val friends = state.friends
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.recommend_title, title)) },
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
        Column(
            Modifier.padding(padding).padding(horizontal = 16.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ErrorText(state.error)
            when {
                friends == null -> Box(
                    Modifier.fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.busy) {
                        CircularProgressIndicator()
                    } else {
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
                friends.isEmpty() ->
                    Text(
                        stringResource(R.string.recommend_no_friends),
                        Modifier.testTag("recommend-empty")
                    )
                else -> {
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(friends, key = { it.pseudo }) { friend ->
                            FriendRow(friend, friend.pseudo in selected) { checked ->
                                selected =
                                    if (checked) {
                                        selected + friend.pseudo
                                    } else {
                                        selected -
                                            friend.pseudo
                                    }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it.take(RECOMMEND_MESSAGE_MAX) },
                        label = { Text(stringResource(R.string.recommend_message)) },
                        supportingText = { Text("${message.length} / $RECOMMEND_MESSAGE_MAX") },
                        modifier = Modifier.fillMaxWidth().testTag("recommend-message")
                    )
                    Button(
                        onClick = { onSend(selected, message) },
                        enabled = selected.isNotEmpty() && !state.busy,
                        modifier = Modifier.align(Alignment.End).testTag("recommend-send")
                    ) { Text(stringResource(R.string.action_send)) }
                }
            }
        }
    }
}

@Composable
private fun FriendRow(friend: FriendDto, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val enabled = !friend.alreadyRecommended
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChecked)
            .padding(vertical = 6.dp)
            .testTag("friend-${friend.pseudo}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Avatar(friend.pseudo, friend.avatarUrl, 32.dp)
        Column {
            Text(friend.pseudo)
            if (!enabled) {
                Text(
                    stringResource(R.string.recommend_already),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
