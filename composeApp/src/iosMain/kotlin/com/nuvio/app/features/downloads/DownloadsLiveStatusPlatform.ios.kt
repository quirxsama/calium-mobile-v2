package com.nuvio.app.features.downloads

import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import org.jetbrains.compose.resources.getString
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSUserDefaults

internal actual object DownloadsLiveStatusPlatform {
    private const val notificationName = "NuvioDownloadsLiveStatusUpdated"
    private const val userDefaultsPayloadKey = "nuvio.downloads.live_status.payload"

    private val json = Json {
        encodeDefaults = true
    }

    private var lastPayload: String? = null

    actual fun onItemsChanged(items: List<DownloadItem>) {
        val active = items.filter { it.status == DownloadStatus.Downloading }
            .ifEmpty { items.filter { it.status == DownloadStatus.Paused || it.status == DownloadStatus.Failed } }
        val payload = if (active.isEmpty()) null else {
            val downloaded = active.sumOf(DownloadItem::downloadedBytes)
            val sizes = active.mapNotNull { it.totalBytes ?: it.estimatedBytes }
            val total = sizes.sum().takeIf { sizes.size == active.size && it > 0L }
            json.encodeToString(
                DownloadsLiveStatusPayload(
                    id = "download-queue",
                    title = runBlocking { getString(Res.string.compose_settings_root_downloads_title) },
                    subtitle = "",
                    status = active.minBy { statusPriority(it.status) }.status.name,
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    progressPercent = total?.let { (100.0 * downloaded / it).toInt().coerceIn(0, 100) } ?: -1,
                ),
            )
        }

        if (payload == lastPayload) return
        lastPayload = payload

        val defaults = NSUserDefaults.standardUserDefaults
        if (payload == null) {
            defaults.removeObjectForKey(userDefaultsPayloadKey)
        } else {
            defaults.setObject(payload, forKey = userDefaultsPayloadKey)
        }

        NSNotificationCenter.defaultCenter.postNotificationName(notificationName, null)
    }

    private fun statusPriority(status: DownloadStatus): Int = when (status) {
        DownloadStatus.Downloading -> 0
        DownloadStatus.Paused -> 1
        DownloadStatus.Failed -> 2
        DownloadStatus.Completed -> 3
    }
}

@Serializable
private data class DownloadsLiveStatusPayload(
    val id: String,
    val title: String,
    val subtitle: String,
    val status: String,
    val downloadedBytes: Long,
    val totalBytes: Long? = null,
    val progressPercent: Int,
)
