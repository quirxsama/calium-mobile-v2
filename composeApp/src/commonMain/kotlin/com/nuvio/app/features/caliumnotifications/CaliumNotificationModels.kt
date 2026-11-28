package com.nuvio.app.features.caliumnotifications

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class CaliumNotificationUiState(
    val accountId: String? = null,
    val notificationsEnabled: Boolean = false,
    val autoDownloadEnabled: Boolean = false,
    val permissionGranted: Boolean = false,
    val lastPolledAtEpochMs: Long? = null,
    val lastError: String? = null,
)

@Serializable
internal data class CaliumNotificationAccountState(
    val version: Int = 2,
    val notificationsEnabled: Boolean = false,
    val seenSocialIds: List<String> = emptyList(),
    val seenEpisodeKeys: List<String> = emptyList(),
    val episodeBaselineReady: Boolean = false,
    val autoDownloadEnabled: Boolean = false,
    val autoDownloadBaselineReady: Boolean = false,
    val autoDownloadAttemptedKeys: List<String> = emptyList(),
)

/** Minimal session view the notification lane can fence against, without owning auth. */
internal data class CaliumNotificationSession(
    val accountId: String,
    val token: String,
    /** Credential intent generation from the account owner; advances on login/logout/delete. */
    val generation: Long,
)

internal enum class CaliumNotificationSessionStatus {
    Loading,
    SignedOut,
    SignedIn,
    Expired,
}

internal data class CaliumNotificationSessionState(
    val status: CaliumNotificationSessionStatus,
    val accountId: String? = null,
)

/**
 * Read-only auth seam. The production adapter reads the account owner's session under its state
 * lock; tests use a scripted source. The state flow is only used to reset/cancel on logout,
 * expiry or account switch.
 */
internal interface CaliumNotificationSessionSource {
    val state: StateFlow<CaliumNotificationSessionState>
    suspend fun currentSession(): CaliumNotificationSession?
}

/** Identity captured before the first suspension of a poll. */
internal data class CaliumNotificationSessionFence(
    val accountId: String,
    val token: String,
    val generation: Long,
    val epoch: Long,
)

/**
 * One unread row from `GET /api/notifications`.
 *
 * The Calium backend stores only a type and a JSON payload; the title/body are
 * composed locally from the same strings the social screen uses.
 */
internal data class CaliumSocialNotice(
    val id: String,
    val type: String,
    val payload: JsonObject = JsonObject(emptyMap()),
    val readAt: String? = null,
    val createdAt: String? = null,
) {
    val unread: Boolean get() = readAt == null

    fun payloadString(key: String): String? =
        (payload[key] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    val actorName: String?
        get() = payloadString("displayName") ?: payloadString("username")
}

/** One row from `GET /api/anizium/latest`, already normalised to 1-based numbers. */
internal data class CaliumEpisodeRelease(
    val animeId: String,
    val animeTitle: String,
    val season: Int,
    val episode: Int,
    val poster: String? = null,
) {
    val key: String get() = episodeKey(animeId, season, episode)
}

internal fun episodeKey(animeId: String, season: Int, episode: Int): String =
    "${animeId.trim().lowercase()}|$season|$episode"

/** Settings may only write the account whose notification state is loaded. */
internal fun isCurrentNotificationAccount(
    signedIn: Boolean,
    authAccountId: String?,
    notificationAccountId: String?,
): Boolean = signedIn &&
    !authAccountId.isNullOrBlank() &&
    authAccountId == notificationAccountId

internal data class CaliumNotificationCopy(
    val title: String,
    val body: String,
)

internal enum class CaliumNotificationChannel {
    SOCIAL,
    EPISODES,
}

internal data class CaliumLocalNotification(
    val key: String,
    val channel: CaliumNotificationChannel,
    val title: String,
    val body: String,
    val deepLinkUrl: String? = null,
    val imageUrl: String? = null,
)
