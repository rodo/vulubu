package org.quiedeville.vulubu.ui.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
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
import org.quiedeville.vulubu.core.api.PublicProfile
import org.quiedeville.vulubu.core.api.SharedEntryDto
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.Avatar
import org.quiedeville.vulubu.ui.common.LocalMyTypes
import org.quiedeville.vulubu.ui.common.Paged
import org.quiedeville.vulubu.ui.common.Pager
import org.quiedeville.vulubu.ui.common.QuickAdd
import org.quiedeville.vulubu.ui.common.SharedEntryList
import org.quiedeville.vulubu.ui.common.UiError
import org.quiedeville.vulubu.ui.common.pluralLabel
import org.quiedeville.vulubu.ui.people.FollowButton
import org.quiedeville.vulubu.ui.people.FriendButton

/** SOC-4: someone's profile and the entries I may see, with the follow button (SOC-1). */
class UserViewModel(private val social: SocialRepository, private val pseudo: String) :
    ViewModel() {
    private val _profile = MutableStateFlow<PublicProfile?>(null)
    val profile: StateFlow<PublicProfile?> = _profile
    private val _error = MutableStateFlow<UiError?>(null)
    val error: StateFlow<UiError?> = _error
    private val _type = MutableStateFlow<WorkType?>(null)
    val type: StateFlow<WorkType?> = _type
    val pager = Pager(viewModelScope) { cursor ->
        social.userEntries(pseudo, _type.value?.apiValue, cursor).let { it.results to it.next }
    }

    init {
        refresh()
    }

    fun refresh() {
        loadProfile()
        pager.refresh()
    }

    fun setType(type: WorkType?) {
        _type.value = if (_type.value == type) null else type
        pager.refresh()
    }

    fun toggleFollow() {
        val current = _profile.value ?: return
        val follow = !current.isFollowing
        _profile.value =
            current.copy(
                isFollowing = follow,
                followersCount =
                current.followersCount + if (follow) 1 else -1
            )
        viewModelScope.launch {
            try {
                social.setFollowing(current.pseudo, follow)
                // Followers-only entries appear (or disappear) with the subscription.
                pager.refresh()
                loadProfile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _profile.value = current
                _error.value = UiError.from(e)
            }
        }
    }

    /** SOC-11: ask to be friends, or accept their request (my request accepts theirs). */
    fun askFriend() = friendship { social.askFriend(it) }

    /** SOC-11: cancel my pending request; a friendship accepted meanwhile stays. */
    fun cancelFriendRequest() = friendship { social.cancelFriendRequest(it) }

    /** SOC-11: end the friendship, after a confirmation (the follows stay). */
    fun unfriend() = friendship { social.unfriend(it) }

    /** The entries for friends appear or go with the friendship: the list is read again. */
    private fun friendship(call: suspend (String) -> Unit) {
        val current = _profile.value ?: return
        viewModelScope.launch {
            try {
                call(current.pseudo)
                pager.refresh()
                loadProfile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = UiError.from(e)
            }
        }
    }

    /** SOC-8: block (the follows end in both directions) or unblock. */
    fun toggleBlock() {
        val current = _profile.value ?: return
        viewModelScope.launch {
            try {
                social.setBlocked(current.pseudo, !current.isBlocked)
                pager.refresh()
                loadProfile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = UiError.from(e)
            }
        }
    }

    private fun loadProfile() {
        viewModelScope.launch {
            try {
                _profile.value = social.user(pseudo)
                _error.update { null }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = UiError.from(e)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserScreen(
    pseudo: String,
    profile: PublicProfile?,
    error: UiError?,
    type: WorkType?,
    entries: Paged<SharedEntryDto>,
    onType: (WorkType?) -> Unit,
    onToggleFollow: () -> Unit,
    onToggleBlock: () -> Unit,
    onReportUser: () -> Unit,
    onAskFriend: () -> Unit,
    onUnfriend: () -> Unit,
    onCancelFriendRequest: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
    onWork: (String) -> Unit,
    onBack: () -> Unit,
    onOpenEntry: ((SharedEntryDto) -> Unit)? = null,
    quickAdd: QuickAdd? = null
) {
    // Issue #146: a kind of work I turned off is not selected any more.
    val mine = LocalMyTypes.current
    LaunchedEffect(mine, type) { if (type != null && type !in mine) onType(null) }
    Scaffold(
        snackbarHost = { quickAdd?.let { SnackbarHost(it.snackbar) } },
        topBar = {
            TopAppBar(
                title = { Text(pseudo) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (profile != null && !profile.isMe) {
                        IconButton(
                            onClick = onReportUser,
                            modifier = Modifier.testTag("report-user")
                        ) {
                            Icon(Icons.Outlined.Flag, stringResource(R.string.action_report_user))
                        }
                        if (!profile.isBlocked) {
                            IconButton(
                                onClick = onToggleBlock,
                                modifier = Modifier.testTag("block-user")
                            ) {
                                Icon(Icons.Filled.Block, stringResource(R.string.action_block))
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        SharedEntryList(
            entries,
            emptyText = stringResource(R.string.user_no_entries),
            showAuthor = false,
            showWork = true,
            onAuthor = {},
            onWork = onWork,
            onLoadMore = onLoadMore,
            onRetry = onRetry,
            onOpen = onOpenEntry,
            quickAdd = quickAdd,
            modifier = Modifier.padding(padding),
            header = {
                item {
                    ErrorText(error)
                    if (profile !=
                        null
                    ) {
                        ProfileHeader(
                            profile,
                            type,
                            onType,
                            onToggleFollow,
                            onToggleBlock,
                            friendship = Friendship(onAskFriend, onCancelFriendRequest, onUnfriend)
                        )
                    }
                }
            }
        )
    }
}

/** SOC-11: the friend button's actions; a cancel and an end are the same call. */
class Friendship(val onAsk: () -> Unit, val onCancel: () -> Unit, val onUnfriend: () -> Unit)

@Composable
fun ProfileHeader(
    profile: PublicProfile,
    type: WorkType?,
    onType: (WorkType?) -> Unit,
    onToggleFollow: (() -> Unit)?,
    onUnblock: (() -> Unit)? = null,
    /** False on my own profile, where the counts are on the Following / Followers buttons. */
    showFollowCounts: Boolean = true,
    friendship: Friendship? = null
) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Avatar(profile.pseudo, profile.avatarUrl, 64.dp)
            Column(Modifier.weight(1f)) {
                Text(profile.pseudo, style = MaterialTheme.typography.titleLarge)
                if (showFollowCounts) {
                    Text(
                        pluralStringResource(
                            R.plurals.user_followers,
                            profile.followersCount,
                            profile.followersCount
                        ) +
                            " · " +
                            pluralStringResource(
                                R.plurals.user_following,
                                profile.followingCount,
                                profile.followingCount
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.testTag("follow-counts")
                    )
                }
            }
            if (!profile.isMe && onToggleFollow != null && !profile.isBlocked) {
                FollowButton(profile.isFollowing, Modifier.testTag("follow-button"), onToggleFollow)
            }
        }
        if (!profile.isMe && !profile.isBlocked && friendship != null) {
            FriendButton(
                profile,
                onAsk = friendship.onAsk,
                onCancel = friendship.onCancel,
                onEnd = friendship.onUnfriend
            )
        }
        if (profile.isBlocked && onUnblock != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.user_blocked),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = onUnblock, modifier = Modifier.testTag("unblock-user")) {
                    Text(stringResource(R.string.action_unblock))
                }
            }
        }
        if (profile.bio.isNotBlank()) Text(profile.bio)
        // Four types (issue #17): the chips wrap on a narrow screen.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val counts = profile.entryCounts
            // Issue #146: the kinds of works of my vulubu.
            LocalMyTypes.current.forEach { t ->
                val n = when (t) {
                    WorkType.BOOK -> counts.book
                    WorkType.FILM -> counts.film
                    WorkType.SERIES -> counts.series
                    WorkType.VIDEO -> counts.video
                    WorkType.SHOW -> counts.show
                }
                FilterChip(
                    selected = type == t,
                    onClick = { onType(t) },
                    label = { Text("${stringResource(t.pluralLabel())} · $n") },
                    modifier = Modifier.testTag("count-${t.apiValue}")
                )
            }
        }
    }
}
