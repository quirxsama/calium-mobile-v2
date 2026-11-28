package com.nuvio.app.features.caliumnotifications

/** Platform-free storage slot; production maps it onto the Calium account storage. */
internal interface CaliumNotificationStorage {
    fun load(key: String): String?
    fun save(key: String, value: String)
}

internal interface CaliumNotificationPresenter {
    suspend fun notificationsAuthorized(): Boolean
    suspend fun requestAuthorization(): Boolean
    suspend fun show(request: CaliumLocalNotification)
}

/** Localised notification copy, kept behind a seam so the poller stays testable offline. */
internal interface CaliumNotificationTextProvider {
    suspend fun social(notice: CaliumSocialNotice): CaliumNotificationCopy
    suspend fun episode(release: CaliumEpisodeRelease): CaliumNotificationCopy
}

/**
 * Existing download path. [isCurrent] must be checked after every suspension (stream resolution)
 * and immediately before enqueue, so a sign-out or account switch cannot enqueue the captured
 * account's episode under the next account.
 */
internal interface CaliumAutoDownloadSink {
    suspend fun download(
        release: CaliumEpisodeRelease,
        isCurrent: suspend () -> Boolean,
    ): Boolean
}
