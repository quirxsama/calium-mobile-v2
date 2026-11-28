package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import org.jetbrains.compose.resources.stringResource

private const val INTRO_SONG_TAIL_MS = 4_000L
private const val INTRO_SONG_FADE_MS = 3_000

/**
 * Intro-song card shown while the provider's intro window is playing. The card fades over three
 * seconds after the intro ends, matching Calium, and is dismissible per item. The Spotify action
 * only exists for an HTTPS Spotify host.
 */
@Composable
internal fun IntroSongBadge(
    song: PlayerIntroSong?,
    timing: PlayerSourceTiming?,
    positionMs: Long,
    dismissed: Boolean,
    onDismiss: () -> Unit,
    onOpenLink: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (song == null || timing == null || dismissed) return
    val startMs = timing.introStartMs ?: return
    val endMs = timing.introEndMs?.takeIf { it > startMs } ?: return
    val visible = positionMs in startMs until (endMs + INTRO_SONG_TAIL_MS)
    if (!visible && positionMs >= endMs + INTRO_SONG_TAIL_MS) return

    val fadeTarget = if (positionMs >= endMs) 0f else 1f
    val fadeAlpha by animateFloatAsState(
        targetValue = fadeTarget,
        animationSpec = tween(durationMillis = INTRO_SONG_FADE_MS, easing = LinearEasing),
        label = "introSongFade",
    )
    val tokens = MaterialTheme.nuvio
    val spotifyUrl = validSpotifyUrl(song.spotifyUrl)
    val shape = RoundedCornerShape(14.dp)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(300)) + slideInVertically(tween(300), initialOffsetY = { it / 3 }),
        exit = fadeOut(tween(250)) + slideOutVertically(tween(250), targetOffsetY = { it / 4 }),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 268.dp)
                .graphicsLayer { alpha = fadeAlpha }
                .clip(shape)
                .background(tokens.colors.surfaceCard.copy(alpha = 0.92f))
                .border(1.dp, tokens.colors.borderDefault, shape)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tokens.colors.surfacePopover),
                contentAlignment = Alignment.Center,
            ) {
                val cover = song.coverUrl?.takeIf { it.isNotBlank() }
                if (cover != null) {
                    AsyncImage(
                        model = cover,
                        contentDescription = null,
                        modifier = Modifier.matchParentSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = tokens.colors.textMuted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    color = tokens.colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = song.artist,
                    color = tokens.colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (spotifyUrl != null && onOpenLink != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { onOpenLink(spotifyUrl) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Spotify",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .padding(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(Res.string.action_close),
                    tint = tokens.colors.textMuted,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}
