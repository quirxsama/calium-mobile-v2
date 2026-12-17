package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.LocalScreenActive

/** Keep every action reachable without expanding the phone's icon menu. */
@Composable
internal fun CaliumTvActions(
    modifier: Modifier,
    playLabel: String,
    playEnabled: Boolean,
    pinned: DetailSecondaryAction?,
    secondary: List<DetailSecondaryAction>,
    onPlay: () -> Unit,
    onPlayLongClick: (() -> Unit)?,
) {
    val play = DetailSecondaryAction(playLabel, Icons.Default.PlayArrow, playEnabled, onPlay, onPlayLongClick)
    val actions = listOfNotNull(play, pinned) + secondary
    val first = remember { FocusRequester() }
    val firstEnabled = if (playEnabled) 0 else 1
    val active = LocalScreenActive.current
    Row(
        modifier = modifier.focusRestorer().focusGroup().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        actions.forEachIndexed { index, action ->
            val enabled = index != 0 || playEnabled
            val colors = MaterialTheme.colorScheme
            val foreground = when {
                !enabled -> colors.onSurface.copy(alpha = .55f)
                action.isActive -> colors.onPrimary
                else -> colors.onSurface
            }
            Row(
                modifier = Modifier.then(if (index == firstEnabled) Modifier.focusRequester(first) else Modifier)
                    .background(if (action.isActive) colors.primary else colors.surfaceVariant, RoundedCornerShape(10.dp))
                    .combinedClickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = action.onClick,
                        onLongClick = action.onLongClick,
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(action.icon, contentDescription = null, tint = foreground, modifier = Modifier.size(21.dp))
                Text(action.label, color = foreground, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            }
        }
    }
    LaunchedEffect(active) {
        if (active && firstEnabled in actions.indices) first.requestFocus()
    }
}
