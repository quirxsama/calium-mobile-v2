package com.nuvio.app.features.caliumnotifications

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.nuvio.app.R
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationPlatform
import com.nuvio.app.features.settings.AppIconPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import kotlin.math.abs

internal actual object CaliumNotificationPlatform {
    private const val SOCIAL_CHANNEL_ID = "calium_social_notifications"
    private const val EPISODES_CHANNEL_ID = "calium_episode_notifications"
    private const val NOTIFICATION_ID = 1

    private val foregroundCallbacks = mutableListOf<() -> Unit>()
    private var lifecycleRegistered = false

    actual suspend fun notificationsAuthorized(): Boolean =
        EpisodeReleaseNotificationPlatform.notificationsAuthorized()

    actual suspend fun requestAuthorization(): Boolean = withContext(Dispatchers.Main) {
        EpisodeReleaseNotificationPlatform.requestAuthorization()
    }

    actual suspend fun show(request: CaliumLocalNotification) {
        val context = EpisodeReleaseNotificationPlatform.applicationContextOrNull() ?: return
        ensureChannel(context, request.channel)

        val builder = NotificationCompat.Builder(context, channelId(request.channel))
            .setSmallIcon(R.drawable.ic_notification_small)
            .setContentTitle(request.title)
            .setContentText(request.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(request.body))
            .setAutoCancel(true)
            .setPriority(
                if (request.channel == CaliumNotificationChannel.SOCIAL) {
                    NotificationCompat.PRIORITY_HIGH
                } else {
                    NotificationCompat.PRIORITY_DEFAULT
                },
            )
            .setContentIntent(buildPendingIntent(context, request))

        if (request.channel == CaliumNotificationChannel.EPISODES) {
            val image = request.imageUrl?.let { url ->
                EpisodeReleaseNotificationPlatform.loadBackdropBitmap(url)
            }
            if (image != null) {
                builder.setLargeIcon(image)
                builder.setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(image)
                        .setSummaryText(request.body),
                )
            }
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(
                request.key,
                NOTIFICATION_ID,
                builder.build(),
            )
        }
    }

    actual fun registerForegroundCallback(callback: () -> Unit) {
        synchronized(foregroundCallbacks) { foregroundCallbacks += callback }
        if (lifecycleRegistered) return
        val app = EpisodeReleaseNotificationPlatform.applicationContextOrNull() as? Application ?: return
        synchronized(this) {
            if (lifecycleRegistered) return
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    val callbacks = synchronized(foregroundCallbacks) { foregroundCallbacks.toList() }
                    callbacks.forEach { runCatching(it) }
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            })
            lifecycleRegistered = true
        }
    }

    private fun buildPendingIntent(
        context: Context,
        request: CaliumLocalNotification,
    ): PendingIntent {
        val deepLink = request.deepLinkUrl?.trim()?.takeIf { it.isNotEmpty() }
        val intent = if (deepLink == null) {
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = AppIconPlatform.currentLauncherComponent(context)
            }
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                component = AppIconPlatform.currentLauncherComponent(context)
                data = android.net.Uri.parse(deepLink)
            }
        }
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP

        return PendingIntent.getActivity(
            context,
            abs(request.key.hashCode()),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel(context: Context, channel: CaliumNotificationChannel) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val id = channelId(channel)
        if (manager.getNotificationChannel(id) != null) return

        val (nameRes, descriptionRes, importance) = when (channel) {
            CaliumNotificationChannel.SOCIAL -> Triple(
                Res.string.calium_notifications_social_channel_name,
                Res.string.calium_notifications_social_channel_description,
                NotificationManager.IMPORTANCE_HIGH,
            )

            CaliumNotificationChannel.EPISODES -> Triple(
                Res.string.calium_notifications_episodes_channel_name,
                Res.string.calium_notifications_episodes_channel_description,
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        }
        manager.createNotificationChannel(
            NotificationChannel(
                id,
                runBlocking { getString(nameRes) },
                importance,
            ).apply {
                description = runBlocking { getString(descriptionRes) }
            },
        )
    }

    private fun channelId(channel: CaliumNotificationChannel): String = when (channel) {
        CaliumNotificationChannel.SOCIAL -> SOCIAL_CHANNEL_ID
        CaliumNotificationChannel.EPISODES -> EPISODES_CHANNEL_ID
    }
}
