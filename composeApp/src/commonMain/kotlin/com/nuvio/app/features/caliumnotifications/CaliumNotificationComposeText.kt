package com.nuvio.app.features.caliumnotifications

import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

/**
 * Copy for local notifications. The wording mirrors the social screen rows and the original
 * Calium mobile client, so one event reads the same in both places.
 */
internal object CaliumNotificationComposeText : CaliumNotificationTextProvider {
    override suspend fun social(notice: CaliumSocialNotice): CaliumNotificationCopy {
        val action = when (notice.type) {
            "follow" -> getString(Res.string.calium_social_notification_follow)
            "follow_request" -> getString(Res.string.calium_social_notification_follow_request)
            "follow_accepted" -> getString(Res.string.calium_social_notification_follow_accepted)
            "invite", "offline_invite" ->
                getString(Res.string.calium_social_notification_invite)
            else -> if (notice.type.startsWith("room")) {
                getString(Res.string.calium_social_notification_room)
            } else {
                getString(Res.string.calium_social_notification_generic)
            }
        }
        val actor = notice.actorName
        return CaliumNotificationCopy(
            title = getString(Res.string.calium_notifications_app_name),
            body = if (actor.isNullOrBlank()) action else "$actor $action",
        )
    }

    override suspend fun episode(release: CaliumEpisodeRelease): CaliumNotificationCopy =
        CaliumNotificationCopy(
            title = getString(
                Res.string.calium_notifications_episode_title,
                release.animeTitle,
            ),
            body = getString(
                Res.string.calium_notifications_episode_body,
                release.season,
                release.episode,
            ),
        )
}
