package com.nuvio.app.features.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.transformer.ExperimentalFrameExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Composable
internal actual fun rememberPlayerPreviewFrames(source: PlayerSeekPreviewSource): PlayerPreviewFrames {
    val context = LocalContext.current.applicationContext
    return remember(context, source) { AndroidPlayerPreviewFrames(context, source) }
}

@UnstableApi
private class AndroidPlayerPreviewFrames(
    private val context: Context,
    private val source: PlayerSeekPreviewSource,
) : PlayerPreviewFrames {
    private var extractor: ExperimentalFrameExtractor? = null

    override suspend fun frame(positionMs: Long, precise: Boolean): ImageBitmap? {
        if (source.url.startsWith("file:") || source.url.startsWith("content:") || source.url.startsWith("http://") || source.url.startsWith("https://")) {
            val remote = source.url.startsWith("http")
            if (remote && source.headers.isEmpty()) {
                return media3Frame(positionMs, precise)
            }
            return runInterruptible(frameIo) {
                val retriever = MediaMetadataRetriever()
                try {
                    if (remote) retriever.setDataSource(source.url, source.headers)
                    else retriever.setDataSource(context, android.net.Uri.parse(source.url))
                    val option = if (precise) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    val bitmap = if (Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(positionMs * 1000L, option, 256, 144)
                    } else {
                        retriever.getFrameAtTime(positionMs * 1000L, option)?.let {
                            val thumbnail = Bitmap.createScaledBitmap(it, 256, 144, true)
                            if (thumbnail !== it) it.recycle()
                            thumbnail
                        }
                    }
                    bitmap?.asImageBitmap()
                } finally {
                    retriever.release()
                }
            }
        }
        return null
    }

    private suspend fun media3Frame(positionMs: Long, precise: Boolean): ImageBitmap {
        val decoder = extractor ?: ExperimentalFrameExtractor(
            context,
            ExperimentalFrameExtractor.Configuration.Builder()
                .setSeekParameters(SeekParameters.CLOSEST_SYNC)
                .build(),
        ).also {
            extractor = it
            val media = playbackMediaItemFromUrl(
                url = source.url,
                responseHeaders = source.responseHeaders,
                streamType = source.streamType,
            )
            it.setMediaItem(media, listOf(Presentation.createForHeight(144)))
        }
        return suspendCancellableCoroutine { continuation ->
            val pending = decoder.getFrame(positionMs, if (precise) SeekParameters.EXACT else SeekParameters.CLOSEST_SYNC)
            pending.addListener({
                val bitmap = try {
                    pending.get().bitmap.asImageBitmap()
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                    return@addListener
                }
                if (continuation.isActive) continuation.resume(bitmap)
            }, { command -> command.run() })
            continuation.invokeOnCancellation { pending.cancel(false) }
        }
    }

    override fun close() {
        extractor?.release()
        extractor = null
    }

    private companion object {
        val frameIo = Dispatchers.IO.limitedParallelism(1)
    }
}
