package com.nuvio.app.features.caliumsocial

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_social_offline
import nuvio.composeapp.generated.resources.calium_social_online
import nuvio.composeapp.generated.resources.calium_social_watching
import org.jetbrains.compose.resources.stringResource

/**
 * Friend/following row for the merged feed.
 *
 * The merged list comes from `CaliumSocialRepository.state.friends` and carries optional
 * [CaliumSocialUser.isOnline] / [CaliumSocialUser.activity] when the backend supplies them.
 * Presence is only drawn when the backend actually sent a signal; otherwise the row shows the
 * ordinary offline copy instead of inventing a live state.
 *
 * [actions] is the row's trailing slot, so the social screen can keep its own follow/unfollow
 * button without this file owning that policy. A null [openProfile] makes the row a plain
 * presentational row; when it is passed, the whole identity area navigates and the trailing
 * action keeps its own click target instead of being intercepted by the row.
 */
@Composable
internal fun CaliumSocialPersonRow(
    user: CaliumSocialUser,
    openProfile: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val tokens = MaterialTheme.nuvio
    val name = user.displayName?.takeIf { it.isNotBlank() } ?: user.username
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.colors.surfaceCard)
            .clickable(
                enabled = openProfile != null && user.username.isNotBlank(),
            ) { openProfile?.invoke(user.username) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.size(40.dp)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(tokens.colors.surfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = name.trim().take(1).uppercase().ifEmpty { "?" },
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.colors.textPrimary,
                )
                user.avatarUrl?.takeIf { it.isNotBlank() }?.let { avatar ->
                    AsyncImage(
                        model = avatar,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                }
            }
            user.isOnline?.let { online ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(11.dp)
                        .background(
                            if (online) tokens.colors.success else tokens.colors.textMuted,
                            CircleShape,
                        ),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val activity = user.activityTitle
            val status = activity?.let { stringResource(Res.string.calium_social_watching, it) }
                ?: user.isOnline?.let { online ->
                    stringResource(
                        if (online) {
                            Res.string.calium_social_online
                        } else {
                            Res.string.calium_social_offline
                        },
                    )
                }
            val secondary = listOfNotNull(
                user.username.takeIf { it.isNotBlank() }?.let { "@$it" },
                status,
            ).joinToString(" · ")
            if (secondary.isNotBlank()) {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (activity != null) tokens.colors.accent else tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}
