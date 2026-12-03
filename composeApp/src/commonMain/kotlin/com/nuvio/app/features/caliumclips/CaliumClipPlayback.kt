package com.nuvio.app.features.caliumclips

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.features.caliumcontent.toStreamItems
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.PlayerPlaybackSnapshot
import com.nuvio.app.features.player.formatPlaybackTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_clip_close
import nuvio.composeapp.generated.resources.calium_clip_playback_error
import nuvio.composeapp.generated.resources.compose_action_pause
import nuvio.composeapp.generated.resources.detail_btn_play
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CaliumClipPlayback(clip: CaliumClip, onDismiss: () -> Unit) {
    var stream by remember(clip.id) { mutableStateOf<StreamItem?>(null) }
    var failed by remember(clip.id) { mutableStateOf(false) }
    var controller by remember(clip.id) { mutableStateOf<PlayerEngineController?>(null) }
    var snapshot by remember(clip.id) { mutableStateOf(PlayerPlaybackSnapshot()) }
    var ended by remember(clip.id) { mutableStateOf(false) }
    var ready by remember(clip.id) { mutableStateOf(clip.startMs == 0L) }
    LaunchedEffect(clip.id) {
        try {
            stream = caliumClipSources(clip.id).toStreamItems().firstOrNull { it.playableDirectUrl != null }
            failed = stream == null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }
    fun stopAtEnd() {
        controller?.pause()
        ended = true
    }
    LaunchedEffect(snapshot.positionMs, snapshot.isPlaying, snapshot.isLoading, ended) {
        if (snapshot.isPlaying && !snapshot.isLoading && !ended) {
            val remaining = (clip.endMs - snapshot.positionMs).coerceAtLeast(0L)
            delay(remaining)
            stopAtEnd()
        }
    }
    val media = stream
    val mediaUrl = media?.playableDirectUrl
    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 500.dp)
                .fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(clip.title, style = MaterialTheme.typography.titleMedium)
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
                if (media != null && mediaUrl != null && !failed) {
                    PlatformPlayerSurface(
                        sourceUrl = mediaUrl,
                        streamType = media.streamType,
                        externalSubtitles = media.externalSubtitles,
                        modifier = Modifier.fillMaxSize(),
                        playWhenReady = false,
                        initialPositionMs = clip.startMs,
                        initialPositionRequestKey = "clip:${clip.id}",
                        onControllerReady = { controller = it },
                        onInitialPositionHandled = { _, handled -> ready = handled || clip.startMs == 0L },
                        onSnapshot = { next ->
                            snapshot = next
                            if (!next.isLoading && next.positionMs in clip.startMs until clip.endMs) ready = true
                            if (next.isEnded || (next.isPlaying && next.positionMs >= clip.endMs)) stopAtEnd()
                        },
                        onError = { failed = true },
                    )
                } else if (!failed) {
                    NuvioLoadingIndicator()
                }
                if (failed) Text(stringResource(Res.string.calium_clip_playback_error), color = Color.White)
            }
            val length = clip.endMs - clip.startMs
            val elapsed = if (ended) length else (snapshot.positionMs - clip.startMs).coerceIn(0L, length)
            LinearProgressIndicator(progress = { (elapsed.toFloat() / length.coerceAtLeast(1L)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${formatPlaybackTime(elapsed)} / ${formatPlaybackTime(length)}")
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.calium_clip_close)) }
                Button(enabled = !failed && ready && controller != null && !snapshot.isLoading, onClick = {
                    if (snapshot.isPlaying && !ended) {
                        controller?.pause()
                    } else {
                        if (ended || snapshot.positionMs !in clip.startMs until clip.endMs) {
                            controller?.seekTo(clip.startMs)
                            ended = false
                        }
                        controller?.play()
                    }
                }) {
                    Text(stringResource(if (snapshot.isPlaying && !ended) Res.string.compose_action_pause else Res.string.detail_btn_play))
                }
            }
        }
    }
}
