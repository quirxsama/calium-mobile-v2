package com.nuvio.app.features.caliumnotifications

/**
 * Local notification transport for Calium events.
 *
 * Android reuses the existing episode-release permission/activity binding and adds two Calium
 * channels; no manifest entry is required for local notifications (`POST_NOTIFICATIONS` is
 * already declared for the episode-release feature). iOS uses `UNUserNotificationCenter`
 * directly.
 */
internal expect object CaliumNotificationPlatform {
    suspend fun notificationsAuthorized(): Boolean
    suspend fun requestAuthorization(): Boolean
    suspend fun show(request: CaliumLocalNotification)

    /** Runs [callback] when the process returns to the foreground, if the platform can observe it. */
    fun registerForegroundCallback(callback: () -> Unit)
}
