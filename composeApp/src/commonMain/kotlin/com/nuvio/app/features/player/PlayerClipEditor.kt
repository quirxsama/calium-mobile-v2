package com.nuvio.app.features.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.features.caliumclips.CaliumClip
import com.nuvio.app.features.caliumclips.CaliumClipInput
import com.nuvio.app.features.caliumclips.MaxClipMs
import com.nuvio.app.features.caliumclips.saveCaliumClip
import com.nuvio.app.features.caliumcontent.CaliumVideoRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_clip_create
import nuvio.composeapp.generated.resources.calium_clip_duration
import nuvio.composeapp.generated.resources.calium_clip_end
import nuvio.composeapp.generated.resources.calium_clip_error
import nuvio.composeapp.generated.resources.calium_clip_private
import nuvio.composeapp.generated.resources.calium_clip_public
import nuvio.composeapp.generated.resources.calium_clip_save
import nuvio.composeapp.generated.resources.calium_clip_saving
import nuvio.composeapp.generated.resources.calium_clip_start
import nuvio.composeapp.generated.resources.calium_clip_title
import org.jetbrains.compose.resources.stringResource

internal val LocalCreatePlayerClip = staticCompositionLocalOf<(() -> Unit)?> { null }

internal data class PlayerClipRange(val duration: Long, val start: Long, val end: Long) {
    fun withStart(value: Long): PlayerClipRange {
        val boundedStart = value.coerceIn(0L, duration - 100L)
        return copy(start = boundedStart, end = end.coerceIn(boundedStart + 100L, minOf(duration, boundedStart + MaxClipMs)))
    }

    fun withEnd(value: Long): PlayerClipRange {
        val boundedEnd = value.coerceIn(100L, duration)
        return copy(start = start.coerceIn(maxOf(0L, boundedEnd - MaxClipMs), boundedEnd - 100L), end = boundedEnd)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerClipEditor(
    target: CaliumVideoRef,
    initialRange: PlayerClipRange,
    onDismiss: () -> Unit,
    onSaved: (CaliumClip) -> Unit,
) {
    var range by remember { mutableStateOf(initialRange) }
    var title by remember { mutableStateOf("") }
    var isPublic by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    NuvioModalBottomSheet(
        onDismissRequest = { if (!saving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 520.dp)
                .fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(Res.string.calium_clip_create), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(Res.string.calium_clip_duration, clipPosition(range.end - range.start)))
            ClipEdge(stringResource(Res.string.calium_clip_start), range.start, range.duration, !saving) {
                range = range.withStart(it)
            }
            ClipEdge(stringResource(Res.string.calium_clip_end), range.end, range.duration, !saving) {
                range = range.withEnd(it)
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(100) },
                label = { Text(stringResource(Res.string.calium_clip_title)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !saving,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(!isPublic, { isPublic = false }, { Text(stringResource(Res.string.calium_clip_private)) }, enabled = !saving)
                FilterChip(isPublic, { isPublic = true }, { Text(stringResource(Res.string.calium_clip_public)) }, enabled = !saving)
                Button(
                    enabled = !saving,
                    onClick = {
                        saving = true
                        failed = false
                        scope.launch {
                            try {
                                val clip = saveCaliumClip(CaliumClipInput(
                                    animeId = target.animeId,
                                    season = target.season,
                                    episode = target.episode,
                                    durationMs = range.duration,
                                    startMs = range.start,
                                    endMs = range.end,
                                    isPublic = isPublic,
                                    title = title,
                                ))
                                onSaved(clip)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                failed = true
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) { Text(stringResource(if (saving) Res.string.calium_clip_saving else Res.string.calium_clip_save)) }
            }
            if (failed) Text(stringResource(Res.string.calium_clip_error), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ClipEdge(label: String, position: Long, duration: Long, enabled: Boolean, update: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label · ${clipPosition(position)}", Modifier.weight(1f))
        TextButton(onClick = { update(position - 500L) }, enabled = enabled) { Text("−0.5s") }
        TextButton(onClick = { update(position + 500L) }, enabled = enabled) { Text("+0.5s") }
    }
    Slider(
        value = position.toFloat(),
        valueRange = 0f..duration.toFloat(),
        onValueChange = { update(it.toLong()) },
        enabled = enabled,
        modifier = Modifier.semantics { contentDescription = label },
    )
}

internal fun clipPosition(position: Long): String =
    "${formatPlaybackTime(position)}.${position / 100 % 10}"
