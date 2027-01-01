package org.quiedeville.vulubu.ui.profile

import android.content.ContentResolver
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.MePatch
import org.quiedeville.vulubu.core.api.PublicProfile
import org.quiedeville.vulubu.core.model.Visibility
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.core.model.fromApi
import org.quiedeville.vulubu.data.repo.SocialRepository
import org.quiedeville.vulubu.ui.auth.ErrorText
import org.quiedeville.vulubu.ui.common.LocalMyTypes
import org.quiedeville.vulubu.ui.common.LocalPendingFriendRequests
import org.quiedeville.vulubu.ui.common.PendingBadge
import org.quiedeville.vulubu.ui.common.TopLevel
import org.quiedeville.vulubu.ui.common.UiError
import org.quiedeville.vulubu.ui.common.VulubuBottomBar
import org.quiedeville.vulubu.ui.common.label
import org.quiedeville.vulubu.ui.common.pluralLabel
import org.quiedeville.vulubu.ui.user.ProfileHeader

data class ProfileState(
    val profile: PublicProfile? = null,
    val defaultVisibility: Visibility = Visibility.PRIVATE,
    val busy: Boolean = false,
    val error: UiError? = null,
    val exported: Boolean = false,
    /** False for an account created with Google: deletion asks the pseudo. */
    val hasPassword: Boolean = true
)

/** My profile and the settings (CPT-4, CPT-6). */
class ProfileViewModel(private val social: SocialRepository, defaultVisibility: String) :
    ViewModel() {
    private val _state = MutableStateFlow(
        ProfileState(
            defaultVisibility =
            fromApi<Visibility>(defaultVisibility) ?: Visibility.PRIVATE
        )
    )
    val state: StateFlow<ProfileState> = _state

    init {
        refresh()
    }

    /** Set when I leave for a people list, where I may (un)follow someone or unblock. */
    private var stale = false

    fun markStale() {
        stale = true
    }

    /** The friendship changes seen by the last load (SOC-11). */
    private var friendshipsSeen = social.friendshipChanges.value

    /**
     * Back on my profile: reload the counts if a people list may have changed them (#30), or if
     * a friendship changed since, wherever it was (a user page reached from the feed).
     */
    fun refreshIfStale() {
        if (stale || friendshipsSeen != social.friendshipChanges.value) {
            stale = false
            refresh()
        }
    }

    fun refresh() = run {
        friendshipsSeen = social.friendshipChanges.value
        val me = social.me()
        val profile = social.user(me.pseudo)
        _state.update {
            it.copy(
                profile = profile,
                hasPassword = me.hasPassword,
                defaultVisibility =
                fromApi<Visibility>(me.defaultVisibility) ?: it.defaultVisibility
            )
        }
    }

    fun setDefaultVisibility(visibility: Visibility) = run {
        val me = social.updateMe(MePatch(defaultVisibility = visibility.apiValue))
        _state.update {
            it.copy(
                defaultVisibility =
                fromApi<Visibility>(me.defaultVisibility) ?: visibility
            )
        }
    }

    fun export(resolver: ContentResolver, uri: Uri) = run {
        social.exportTo(resolver, uri)
        _state.update { it.copy(exported = true) }
    }

    fun deleteAccount(confirmation: String) = run {
        social.deleteAccount(confirmation, _state.value.hasPassword)
    }

    private fun run(block: suspend () -> Unit) {
        _state.update { it.copy(busy = true, error = null, exported = false) }
        viewModelScope.launch {
            try {
                block()
                _state.update { it.copy(busy = false) }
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
fun ProfileScreen(
    state: ProfileState,
    versionName: String,
    onVisibility: (Visibility) -> Unit,
    onExport: () -> Unit,
    onDelete: (String) -> Unit,
    onFollowing: () -> Unit,
    onFollowers: () -> Unit,
    onStats: () -> Unit,
    onLogout: () -> Unit,
    onNavigate: (TopLevel) -> Unit,
    onBlocked: () -> Unit = {},
    onFriends: () -> Unit = {},
    onFriendRequests: () -> Unit = {},
    onWorkTypes: (List<WorkType>) -> Unit = {},
    onLentBooks: () -> Unit = {},
    onBorrowedBooks: () -> Unit = {}
) {
    var deleting by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_profile)) },
                actions = {
                    // SOC-11, screen 16: the requests I received, with their badge.
                    IconButton(
                        onClick = onFriendRequests,
                        modifier = Modifier.testTag("open-friend-requests")
                    ) {
                        PendingBadge(LocalPendingFriendRequests.current) {
                            Icon(
                                Icons.Filled.PersonAdd,
                                stringResource(R.string.friend_requests_title)
                            )
                        }
                    }
                }
            )
        },
        bottomBar = { VulubuBottomBar(TopLevel.PROFILE, onNavigate) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            ErrorText(state.error)
            state.profile?.let { profile ->
                ProfileHeader(
                    profile,
                    type = null,
                    onType = {},
                    onToggleFollow = null,
                    showFollowCounts = false
                )
                // Friends, following, followers: they wrap on a narrow screen.
                FlowRow(
                    Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onFriends,
                        modifier = Modifier.testTag("my-friends")
                    ) {
                        Text(
                            pluralStringResource(
                                R.plurals.user_friends,
                                profile.friendsCount,
                                profile.friendsCount
                            )
                        )
                    }
                    OutlinedButton(
                        onClick = onFollowing,
                        modifier = Modifier.testTag("my-following")
                    ) {
                        Text(
                            pluralStringResource(
                                R.plurals.user_following,
                                profile.followingCount,
                                profile.followingCount
                            )
                        )
                    }
                    OutlinedButton(
                        onClick = onFollowers,
                        modifier = Modifier.testTag("my-followers")
                    ) {
                        Text(
                            pluralStringResource(
                                R.plurals.user_followers,
                                profile.followersCount,
                                profile.followersCount
                            )
                        )
                    }
                }
                OutlinedButton(
                    onClick = onStats,
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("my-stats")
                ) {
                    Text(stringResource(R.string.stats_title))
                }
                // FIC-8, screen 18: only books are lent.
                if (WorkType.BOOK in LocalMyTypes.current) {
                    OutlinedButton(
                        onClick = onLentBooks,
                        modifier = Modifier.padding(horizontal = 16.dp).testTag("my-lent-books")
                    ) {
                        Text(stringResource(R.string.loans_title))
                    }
                    // Issue #170: the books my friends lent me.
                    OutlinedButton(
                        onClick = onBorrowedBooks,
                        modifier = Modifier.padding(horizontal = 16.dp).testTag("my-borrowed-books")
                    ) {
                        Text(stringResource(R.string.borrowed_title))
                    }
                }
                TextButton(
                    onClick = onBlocked,
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("my-blocked")
                ) {
                    Text(stringResource(R.string.profile_blocked))
                }
            }
            // Issue #146: the kinds of works of my vulubu; the last one cannot be turned off.
            Section(R.string.settings_work_types) {
                val mine = LocalMyTypes.current
                WorkType.entries.forEach { type ->
                    val on = type in mine
                    val locked = on && mine.size == 1
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(on, enabled = !locked, role = Role.Switch) { checked ->
                                onWorkTypes(if (checked) mine + type else mine - type)
                            }
                            .padding(vertical = 4.dp)
                            .testTag("work-type-${type.apiValue}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(type.pluralLabel()), Modifier.weight(1f))
                        Switch(checked = on, onCheckedChange = null, enabled = !locked)
                    }
                }
                Text(
                    stringResource(R.string.settings_work_types_hint),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Section(R.string.settings_default_visibility) {
                Visibility.entries.forEach { v ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(state.defaultVisibility == v, role = Role.RadioButton) {
                                onVisibility(v)
                            }
                            .padding(vertical = 4.dp)
                            .testTag("default-${v.apiValue}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = state.defaultVisibility == v, onClick = null)
                        Text(stringResource(v.label()), Modifier.padding(start = 8.dp))
                    }
                }
            }
            Section(R.string.settings_data) {
                TextButton(onClick = onExport, modifier = Modifier.testTag("export")) {
                    Text(stringResource(R.string.settings_export))
                }
                if (state.exported) {
                    Text(
                        stringResource(R.string.settings_exported),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(onClick = {
                    deleting = true
                }, modifier = Modifier.testTag("delete-account")) {
                    Text(
                        stringResource(R.string.settings_delete_account),
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (deleting) {
                    DeleteAccountConfirmation(state.hasPassword, onConfirm = onDelete, onDismiss = {
                        deleting = false
                    })
                }
            }
            Section(R.string.settings_about) {
                Text(
                    stringResource(R.string.about_sources_title),
                    style = MaterialTheme.typography.titleSmall
                )
                listOf(
                    R.string.about_tmdb,
                    R.string.about_tvmaze,
                    R.string.about_openlibrary,
                    R.string.about_googlebooks,
                    R.string.about_omdb,
                    R.string.about_datatourisme,
                    R.string.about_bnf
                ).forEach { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
            }
            AccountFooter(versionName, onLogout)
        }
    }
}

/** Issue #16: log out and the version close the page, out of the My entries top bar. */
@Composable
private fun AccountFooter(versionName: String, onLogout: () -> Unit) {
    HorizontalDivider(Modifier.padding(top = 16.dp))
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(onClick = onLogout, modifier = Modifier.testTag("logout")) {
            Text(stringResource(R.string.action_logout))
        }
        Text(
            stringResource(R.string.about_version, versionName),
            Modifier.testTag("about-version"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Section(title: Int, content: @Composable () -> Unit) {
    HorizontalDivider(Modifier.padding(top = 16.dp))
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        content()
    }
}

/** CPT-6: shown in the page, the password asked again (or the pseudo) before anything goes. */
@Composable
private fun DeleteAccountConfirmation(
    hasPassword: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var password by rememberSaveable { mutableStateOf("") }
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.settings_delete_warning),
            color = MaterialTheme.colorScheme.error
        )
        OutlinedTextField(
            password,
            { password = it },
            label = {
                Text(
                    stringResource(
                        if (hasPassword) R.string.field_password else R.string.delete_type_pseudo
                    )
                )
            },
            singleLine = true,
            visualTransformation =
            if (hasPassword) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (hasPassword) KeyboardType.Password else KeyboardType.Text
            ),
            modifier = Modifier.fillMaxWidth().testTag("delete-password")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            TextButton(
                onClick = { onConfirm(password) },
                enabled = password.isNotEmpty(),
                modifier = Modifier.testTag("delete-confirm")
            ) {
                Text(
                    stringResource(R.string.action_delete),
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
