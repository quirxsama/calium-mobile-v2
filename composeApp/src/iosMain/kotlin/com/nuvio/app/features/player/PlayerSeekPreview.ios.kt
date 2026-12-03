@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSURL
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import platform.posix.memcpy

@Composable
internal actual fun rememberPlayerPreviewFrames(source: PlayerSeekPreviewSource): PlayerPreviewFrames =
    remember(source) { IosPlayerPreviewFrames(source) }

private class IosPlayerPreviewFrames(private val source: PlayerSeekPreviewSource) : PlayerPreviewFrames {
    private val io = Dispatchers.Default.limitedParallelism(1)

    override suspend fun frame(positionMs: Long, precise: Boolean): ImageBitmap? = withContext(io) {
        val url = NSURL.URLWithString(source.url) ?: return@withContext null
        if (url.scheme !in setOf("https", "http", "file")) return@withContext null
        val options = if (source.headers.isEmpty()) null else mapOf<Any?, Any>(
            "AVURLAssetHTTPHeaderFieldsKey" to source.headers,
        )
        val asset = AVURLAsset(uRL = url, options = options)
        val generator = AVAssetImageGenerator(asset).apply {
            appliesPreferredTrackTransform = true
            maximumSize = CGSizeMake(256.0, 144.0)
            requestedTimeToleranceBefore = CMTimeMake(if (precise) 0 else 1, 2)
            requestedTimeToleranceAfter = CMTimeMake(if (precise) 0 else 1, 2)
        }
        val frame = generator.copyCGImageAtTime(CMTimeMake(positionMs, 1000), actualTime = null, error = null)
            ?: return@withContext null
        try {
            val data = UIImagePNGRepresentation(UIImage.imageWithCGImage(frame)) ?: return@withContext null
            val bytes = ByteArray(data.length.toInt())
            bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
            Image.makeFromEncoded(bytes).toComposeImageBitmap()
        } finally {
            CGImageRelease(frame)
        }
    }

    override fun close() = Unit
}
