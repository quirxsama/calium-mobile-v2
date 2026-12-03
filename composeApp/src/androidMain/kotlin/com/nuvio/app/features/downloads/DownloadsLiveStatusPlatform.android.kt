package com.nuvio.app.features.downloads

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nuvio.app.core.deeplink.buildDownloadsDeepLinkUrl
import com.nuvio.app.features.settings.AppIconPlatform
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_download_notification_inactive
import nuvio.composeapp.generated.resources.calium_download_notification_progress
import nuvio.composeapp.generated.resources.compose_settings_root_downloads_title
import nuvio.composeapp.generated.resources.downloads_channel_description
import nuvio.composeapp.generated.resources.downloads_channel_name
import org.jetbrains.compose.resources.getString

internal actual object DownloadsLiveStatusPlatform {
    private const val channelId = "downloads_live_status"
    internal const val summaryId = 0x43414C
    private var appContext: Context? = null
    private var items: List<DownloadItem> = emptyList()
    private var lastState: Summary? = null

    @Synchronized
    fun initialize(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        ensureNotificationChannel(context)
        // Clear notifications left by older versions that posted one per transfer.
        if (Build.VERSION.SDK_INT >= 23) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.activeNotifications
                .filter { it.id != summaryId && (
                    if (Build.VERSION.SDK_INT >= 26) it.notification.channelId == channelId
                    else it.notification.category == NotificationCompat.CATEGORY_PROGRESS
                    ) }
                .forEach { manager.cancel(it.tag, it.id) }
        }
    }

    @Synchronized
    actual fun onItemsChanged(items: List<DownloadItem>) {
        this.items = items
        refreshNotification()
    }

    @Synchronized
    internal fun refreshNotification(force: Boolean = false) {
        val context = appContext ?: return
        if (!canPostNotifications(context)) return
        val manager = NotificationManagerCompat.from(context)
        val state = snapshot()
        if (!force && state == lastState) return
        lastState = state
        if (state.active.isEmpty() && state.paused == 0 && state.failed == 0) {
            manager.cancel(summaryId)
        } else {
            manager.notify(summaryId, buildNotification(context, state))
        }
    }

    @Synchronized
    internal fun buildNotification(context: Context): Notification = buildNotification(context, snapshot())

    private fun snapshot(): Summary {
        val managed = DownloadsPlatformDownloader.managedTransfers()
        val transfers = managed.associate { it.item.id to it.item }
        val active = (items.associateBy(DownloadItem::id) + transfers).values
        val running = DownloadsPlatformDownloader.runningGenerations()
        return Summary(
            active = active.filter { it.status == DownloadStatus.Downloading },
            running = managed.count { it.generation in running && it.item.status == DownloadStatus.Downloading },
            paused = active.count { it.status == DownloadStatus.Paused },
            failed = active.count { it.status == DownloadStatus.Failed },
        )
    }

    private fun buildNotification(context: Context, state: Summary): Notification {
        val launchIntent = Intent().apply {
            component = AppIconPlatform.currentLauncherComponent(context)
            action = Intent.ACTION_VIEW
            data = android.net.Uri.parse(buildDownloadsDeepLinkUrl())
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val launch = PendingIntent.getActivity(
            context,
            summaryId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val subtitle = runBlocking {
            if (state.active.isNotEmpty()) {
                getString(
                    Res.string.calium_download_notification_progress,
                    state.running,
                    (state.active.size - state.running).coerceAtLeast(0),
                )
            } else {
                getString(Res.string.calium_download_notification_inactive, state.paused, state.failed)
            }
        }
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(com.nuvio.app.R.drawable.ic_notification_small)
            .setContentTitle(runBlocking { getString(Res.string.compose_settings_root_downloads_title) })
            .setContentText(subtitle)
            .setContentIntent(launch)
            .setOnlyAlertOnce(true)
            .setOngoing(state.active.isNotEmpty())
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (state.active.isNotEmpty()) {
            val known = state.active.all { (it.totalBytes ?: it.estimatedBytes ?: 0L) > 0L }
            val total = state.active.sumOf { (it.totalBytes ?: it.estimatedBytes ?: 0L).toDouble() }
            val downloaded = state.active.sumOf { it.downloadedBytes.toDouble() }
            val percent = if (known) (100 * downloaded / total).toInt().coerceIn(0, 100) else 0
            builder.setProgress(100, percent, !known)
        }
        return builder.build()
    }

    private fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(channelId) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                channelId,
                runBlocking { getString(Res.string.downloads_channel_name) },
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = runBlocking { getString(Res.string.downloads_channel_description) }
            },
        )
    }

    private fun canPostNotifications(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED) && NotificationManagerCompat.from(context).areNotificationsEnabled()

    private data class Summary(
        val active: List<DownloadItem>,
        val running: Int,
        val paused: Int,
        val failed: Int,
    )
}
