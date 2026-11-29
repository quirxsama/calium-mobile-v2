package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.details.MetaVideo
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_download_episode_button_plain
import nuvio.composeapp.generated.resources.calium_episode_search_download_description
import org.jetbrains.compose.resources.stringResource

/**
 * Direct per-episode download affordance. It is a child of the episode card so
 * tapping it opens the existing Calium download sheet instead of the watched
 * overflow sheet, which remains available on long press.
 */
@Composable
internal fun EpisodeDownloadIconButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Black.copy(alpha = 0.42f),
    contentColor: Color = Color.White,
) {
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Download,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun EpisodeDownloadIconButtonOnSurface(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    EpisodeDownloadIconButton(
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        containerColor = tokens.colors.accent.copy(alpha = 0.14f),
        contentColor = tokens.colors.accent,
    )
}

/** Localized "Download S1 E2" label used for the direct episode action. */
@Composable
internal fun MetaVideo.downloadActionLabel(): String =
    localizedSeasonEpisodeCode(season, episode)?.let { code ->
        stringResource(Res.string.calium_episode_search_download_description, code)
    } ?: stringResource(Res.string.calium_download_episode_button_plain)
