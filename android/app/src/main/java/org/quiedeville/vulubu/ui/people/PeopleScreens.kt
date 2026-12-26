package org.quiedeville.vulubu.ui.people

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.UserSummary
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.Avatar
import org.quiedeville.vulubu.ui.common.UiError

enum class PeopleMode { SEARCH, FOLLOWING, FOLLOWERS }

data class PeopleState(
    val busy: Boolean = false,
    val loaded: Boolean = false,
    val people: List<UserSummary> = emptyList(),
    val error: UiError? = null
)

/** Find people (users/?q=), or the lists of who I follow and who follows me. */
class PeopleViewModel(private val social: SocialRepository, val mode: PeopleMode) : ViewModel() {
    private val _state = MutableStateFlow(PeopleState())
    val state: StateFlow<PeopleState> = _state

    init {
        if (mode !=
            PeopleMode.SEARCH
        ) {
            load {
                if (mode ==
                    PeopleMode.FOLLOWING
                ) {
                    social.following()
                } else {
                    social.followers()
                }
            }
        }
    }

    fun search(query: String) {
        if (query.trim().length < 2) return
        load { social.search(query) }
    }

    fun toggleFollow(person: UserSummary) {
        val follow = !person.isFollowing
        setFollowing(person.pseudo, follow)
        viewModelScope.launch {
            try {
                social.setFollowing(person.pseudo, follow)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setFollowing(person.pseudo, !follow)
                _state.update { it.copy(error = UiError.from(e)) }
            }
        }
    }

    private fun setFollowing(pseudo: String, value: Boolean) {
        _state.update { s ->
            s.copy(
                people = s.people.map {
                    if (it.pseudo ==
                        pseudo
                    ) {
                        it.copy(isFollowing = value)
                    } else {
                        it
                    }
                }
            )
        }
    }

    private fun load(block: suspend () -> List<UserSummary>) {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val people = block()
                _state.update { it.copy(busy = false, loaded = true, people = people) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, loaded = true, error = UiError.from(e)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(
    mode: PeopleMode,
    state: PeopleState,
    onSearch: (String) -> Unit,
    onToggle: (UserSummary) -> Unit,
    onOpen: (String) -> Unit,
    onBack: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val title = when (mode) {
        PeopleMode.SEARCH -> R.string.people_search_title
        PeopleMode.FOLLOWING -> R.string.profile_following
        PeopleMode.FOLLOWERS -> R.string.profile_followers
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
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
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (mode == PeopleMode.SEARCH) {
                Row(
                    Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        query,
                        { query = it },
                        label = { Text(stringResource(R.string.field_pseudo)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
                        modifier = Modifier.weight(1f).testTag("people-query")
                    )
                    Button(
                        onClick = {
                            onSearch(query)
                        },
                        enabled = query.trim().length >= 2,
                        modifier = Modifier.testTag(
                            "people-search"
                        )
                    ) {
                        Text(stringResource(R.string.action_search))
                    }
                }
            }
            ErrorText(state.error)
            if (state.loaded && state.people.isEmpty() && state.error == null) {
                Text(
                    stringResource(
                        if (mode ==
                            PeopleMode.SEARCH
                        ) {
                            R.string.lookup_no_result
                        } else {
                            R.string.people_none
                        }
                    ),
                    Modifier.padding(16.dp)
                )
            }
            LazyColumn {
                items(state.people, key = { it.pseudo }) { person ->
                    PersonRow(person, onToggle, onOpen)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
fun PersonRow(person: UserSummary, onToggle: (UserSummary) -> Unit, onOpen: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable {
            onOpen(person.pseudo)
        }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Avatar(person.pseudo, person.avatarUrl)
        Column(Modifier.weight(1f)) {
            Text(person.pseudo, style = MaterialTheme.typography.titleMedium)
            if (person.bio.isNotBlank()) {
                Text(
                    person.bio,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        FollowButton(person.isFollowing, Modifier.testTag("follow-${person.pseudo}")) {
            onToggle(person)
        }
    }
}

@Composable
fun FollowButton(following: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    if (following) {
        OutlinedButton(onClick = onClick, modifier = modifier) {
            Text(stringResource(R.string.action_unfollow))
        }
    } else {
        Button(onClick = onClick, modifier = modifier) {
            Text(stringResource(R.string.action_follow))
        }
    }
}
