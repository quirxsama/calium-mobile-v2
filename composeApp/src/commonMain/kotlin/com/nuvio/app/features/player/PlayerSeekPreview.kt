package com.nuvio.app.features.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_precise_seek
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal data class PlayerSeekPreviewSource(
    val url: String,
    val headers: Map<String, String>,
    val responseHeaders: Map<String, String>,
    val streamType: String?,
)
internal val LocalPlayerSeekPreview = staticCompositionLocalOf<PlayerSeekPreviewSource?> { null }

internal interface PlayerPreviewFrames {
    suspend fun frame(positionMs: Long, precise: Boolean): ImageBitmap?
    fun close()
}

@Composable
internal expect fun rememberPlayerPreviewFrames(source: PlayerSeekPreviewSource): PlayerPreviewFrames

internal class TimelineScrub {
    var position by mutableStateOf<Long?>(null)
    var precise by mutableStateOf(false)
    var handledPrecision = false
}

@Composable
internal fun SeekPreviewTimeline(
    duration: Long,
    displayedPosition: Long,
    onChange: (Long) -> Unit,
    onFinish: (Long) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier, (Long) -> Unit, () -> Unit) -> Unit,
) {
    val source = LocalPlayerSeekPreview.current
    val scrub = remember(source, duration) { TimelineScrub() }
    val currentPosition by rememberUpdatedState(displayedPosition)
    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onFinish)
    val precisionGesture = if (enabled && duration > 0L && source != null) {
        Modifier.pointerInput(scrub) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                scrub.handledPrecision = false
                var position = currentPosition.toDouble()
                var previousX = down.position.x
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!pointer.pressed) {
                        if (scrub.precise) {
                            pointer.consume()
                            finish(position.roundToLong())
                            scrub.position = null
                            scrub.precise = false
                        }
                        break
                    }
                    val rise = down.position.y - pointer.position.y
                    if (!scrub.precise && rise >= 24.dp.toPx()) {
                        scrub.precise = true
                        scrub.handledPrecision = true
                        position = (scrub.position ?: currentPosition).toDouble()
                        previousX = pointer.position.x
                    }
                    if (scrub.precise) {
                        pointer.consume()
                        // Limit a full-width gesture to a fraction of short videos too.
                        val window = if (rise >= 72.dp.toPx()) {
                            minOf(15_000.0, duration / 16.0)
                        } else {
                            minOf(60_000.0, duration / 4.0)
                        }
                        position = (position + (pointer.position.x - previousX) * window / size.width.coerceAtLeast(1))
                            .coerceIn(0.0, duration.toDouble())
                        val target = position.roundToLong()
                        scrub.position = target
                        change(target)
                    }
                    previousX = pointer.position.x
                }
            }
        }
    } else Modifier

    Box(modifier) {
        content(
            precisionGesture,
            { position ->
                if (!scrub.handledPrecision) {
                    scrub.position = position
                    change(position)
                }
            },
            {
                if (!scrub.handledPrecision) {
                    finish((scrub.position ?: currentPosition).coerceIn(0L, duration.coerceAtLeast(0L)))
                    scrub.position = null
                }
            },
        )
        val position = scrub.position
        if (source != null && position != null && duration > 0L) {
            TimelineFrame(source, position, duration, scrub.precise)
        }
    }
}

@Composable
private fun TimelineFrame(source: PlayerSeekPreviewSource, position: Long, duration: Long, precise: Boolean) {
    val extractor = rememberPlayerPreviewFrames(source)
    DisposableEffect(extractor) { onDispose(extractor::close) }
    val step = if (precise) 500L else 2000L
    val requestedFrame by rememberUpdatedState((position / step * step).coerceAtMost(duration - 1L) to precise)
    val cache = remember(extractor) { LinkedHashMap<Pair<Long, Boolean>, ImageBitmap>() }
    var frame by remember(extractor) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(extractor) {
        // Finish the current decode while keeping only the latest queued thumb position.
        snapshotFlow { requestedFrame }.conflate().collect { request ->
            val cached = cache[request]
            if (cached != null) {
                frame = cached
            } else {
                val next = try {
                    withTimeoutOrNull(2500L) { extractor.frame(request.first, request.second) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                if (next != null) {
                    if (cache.size >= 18) cache.remove(cache.keys.first())
                    cache[request] = next
                    frame = next
                }
            }
        }
    }

    val fraction = position.toFloat() / duration
    val placement = remember(fraction) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val left = anchorBounds.left + (anchorBounds.width * fraction).roundToInt() - popupContentSize.width / 2
                return IntOffset(
                    left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                    (anchorBounds.top - popupContentSize.height).coerceAtLeast(0),
                )
            }
        }
    }
    Popup(popupPositionProvider = placement) {
        Column(
            modifier = Modifier.width(144.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xEF171717)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            frame?.let { bitmap ->
                Image(bitmap, contentDescription = null, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    contentScale = ContentScale.Fit)
            }
            val time = if (precise) clipPosition(position) else formatPlaybackTime(position)
            Text(
                text = if (precise) "${stringResource(Res.string.player_precise_seek)} · $time" else time,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
        }
    }
}
