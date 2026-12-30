package org.quiedeville.vulubu.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import org.quiedeville.vulubu.R

enum class TopLevel(val icon: ImageVector, val label: Int) {
    ENTRIES(Icons.AutoMirrored.Filled.List, R.string.nav_entries),
    FEED(Icons.Filled.People, R.string.nav_feed),
    RANKINGS(Icons.Filled.EmojiEvents, R.string.nav_rankings),
    PROFILE(Icons.Filled.Person, R.string.nav_profile)
}

/** SOC-10: pending recommendations, shown as a badge on the Feed tab. */
val LocalPendingRecommendations = compositionLocalOf { 0 }

/** SOC-11: friend requests received, shown as a badge on the Profile tab. */
val LocalPendingFriendRequests = compositionLocalOf { 0 }

/** The pending count as a badge on [icon]; nothing when there is none. */
@Composable
fun PendingBadge(count: Int, icon: @Composable () -> Unit) {
    if (count > 0) {
        BadgedBox(badge = {
            Badge {
                Text(
                    if (count >
                        99
                    ) {
                        "99+"
                    } else {
                        count.toString()
                    }
                )
            }
        }) { icon() }
    } else {
        icon()
    }
}

@Composable
fun VulubuBottomBar(current: TopLevel, onSelect: (TopLevel) -> Unit) {
    NavigationBar {
        TopLevel.entries.forEach { item ->
            NavigationBarItem(
                selected = current == item,
                onClick = { if (current != item) onSelect(item) },
                icon = {
                    PendingBadge(
                        when (item) {
                            TopLevel.FEED -> LocalPendingRecommendations.current
                            TopLevel.PROFILE -> LocalPendingFriendRequests.current
                            else -> 0
                        }
                    ) {
                        Icon(item.icon, null)
                    }
                },
                label = { Text(stringResource(item.label)) },
                modifier = Modifier.testTag("nav-${item.name.lowercase()}")
            )
        }
    }
}
