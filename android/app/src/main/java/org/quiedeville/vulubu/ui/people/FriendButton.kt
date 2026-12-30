package org.quiedeville.vulubu.ui.people

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import org.quiedeville.vulubu.R
import org.quiedeville.vulubu.core.api.FRIEND_RECEIVED
import org.quiedeville.vulubu.core.api.FRIEND_SENT
import org.quiedeville.vulubu.core.api.PublicProfile

/**
 * SOC-11, next to Follow: "Add as friend", "Accept as friend" (they asked first: my request
 * accepts theirs), "Request sent" (a tap cancels it) or "Friends" (a tap ends the friendship,
 * after a confirmation; the follows stay).
 */
@Composable
fun FriendButton(
    profile: PublicProfile,
    onAsk: () -> Unit,
    onCancel: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val tagged = modifier.testTag("friend-button")
    when {
        profile.isFriend -> Outlined(Icons.Filled.Check, R.string.friend_friends, tagged) {
            confirm = true
        }
        profile.friendRequest == FRIEND_SENT ->
            Outlined(Icons.Filled.HourglassEmpty, R.string.friend_sent, tagged, onCancel)
        profile.friendRequest == FRIEND_RECEIVED ->
            Filled(Icons.Filled.PersonAdd, R.string.friend_accept, tagged, onAsk)
        else -> Filled(Icons.Filled.PersonAdd, R.string.friend_add, tagged, onAsk)
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.friend_end_title)) },
            text = { Text(stringResource(R.string.friend_end_text, profile.pseudo)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onEnd()
                }, modifier = Modifier.testTag("confirm-unfriend")) {
                    Text(stringResource(R.string.friend_end_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun Filled(icon: ImageVector, label: Int, modifier: Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier) { Label(icon, label) }
}

@Composable
private fun Outlined(icon: ImageVector, label: Int, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier) { Label(icon, label) }
}

@Composable
private fun Label(icon: ImageVector, label: Int) {
    Icon(icon, null, Modifier.size(ButtonDefaults.IconSize))
    Text(stringResource(label), Modifier.padding(start = ButtonDefaults.IconSpacing))
}
