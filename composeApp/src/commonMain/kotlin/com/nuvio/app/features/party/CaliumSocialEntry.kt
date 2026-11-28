package com.nuvio.app.features.party

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.People
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_social_friends
import org.jetbrains.compose.resources.stringResource

/**
 * Compact Calium social entry for Profile/Home/Settings.
 *
 * The badge is pending follow requests plus unread notifications; zero hides it. Opening
 * the entry is the shell's route. The data behind the counts is
 * `CaliumSocialRepository.state` (`requests.size`, `unreadCount`, `loading`, `error`), which
 * already exposes busy/error/empty so the destination can render all three states.
 */
@Composable
internal fun CaliumSocialEntry(
    friendCount: Int,
    requestCount: Int,
    unreadCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val badge = requestCount + unreadCount
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(tokens.colors.surfaceCard, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.People,
            contentDescription = null,
            tint = tokens.colors.textSecondary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = stringResource(Res.string.calium_social_friends),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = tokens.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (friendCount > 0) {
            Text(
                text = friendCount.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
            )
        }
        if (badge > 0) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(tokens.colors.accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (badge > 99) "99+" else badge.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.colors.onAccent,
                )
            }
        }
    }
}
