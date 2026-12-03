package com.nuvio.app.features.caliumclips

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.features.player.formatPlaybackTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_clip_close
import nuvio.composeapp.generated.resources.calium_clip_copied
import nuvio.composeapp.generated.resources.calium_clip_copy_link
import nuvio.composeapp.generated.resources.calium_clip_delete
import nuvio.composeapp.generated.resources.calium_clip_empty
import nuvio.composeapp.generated.resources.calium_clip_private
import nuvio.composeapp.generated.resources.calium_clip_public
import nuvio.composeapp.generated.resources.calium_clip_update_error
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CaliumProfileClips(
    clips: List<CaliumClip>,
    isOwner: Boolean,
) {
    var visibleClips by remember(clips) { mutableStateOf(clips) }
    var playing by remember { mutableStateOf<CaliumClip?>(null) }
    var deleting by remember { mutableStateOf<CaliumClip?>(null) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<org.jetbrains.compose.resources.StringResource?>(null) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    fun update(clip: CaliumClip, remove: Boolean) {
        if (busy) return
        busy = true
        feedback = null
        scope.launch {
            try {
                updateCaliumClip(clip, remove)
                visibleClips = if (remove) {
                    visibleClips.filterNot { it.id == clip.id }
                } else {
                    visibleClips.map { if (it.id == clip.id) it.copy(isPublic = !it.isPublic) else it }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                feedback = Res.string.calium_clip_update_error
            } finally {
                busy = false
            }
        }
    }

    if (visibleClips.isEmpty()) {
        Text(stringResource(Res.string.calium_clip_empty), Modifier.padding(12.dp))
    }
    visibleClips.forEach { clip ->
        NuvioSurfaceCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { playing = clip }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Column(Modifier.weight(1f)) {
                        Text(clip.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(clip.animeName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(formatPlaybackTime(clip.endMs - clip.startMs), style = MaterialTheme.typography.labelMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (isOwner) {
                        TextButton(onClick = { update(clip, false) }, enabled = !busy) {
                            Text(stringResource(if (clip.isPublic) Res.string.calium_clip_public else Res.string.calium_clip_private))
                        }
                        TextButton(onClick = { deleting = clip }, enabled = !busy) {
                            Text(stringResource(Res.string.calium_clip_delete))
                        }
                    }
                    val url = clip.url
                    if (clip.isPublic && url != null) {
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(url))
                            feedback = Res.string.calium_clip_copied
                        }) { Text(stringResource(Res.string.calium_clip_copy_link)) }
                    }
                }
            }
        }
    }
    feedback?.let { Text(stringResource(it), Modifier.padding(horizontal = 12.dp)) }
    playing?.let { clip -> CaliumClipPlayback(clip, onDismiss = { playing = null }) }
    deleting?.let { clip ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(Res.string.calium_clip_delete)) },
            text = { Text(clip.title) },
            confirmButton = {
                TextButton(onClick = { deleting = null; update(clip, true) }) { Text(stringResource(Res.string.calium_clip_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.calium_clip_close)) }
            },
        )
    }
}
