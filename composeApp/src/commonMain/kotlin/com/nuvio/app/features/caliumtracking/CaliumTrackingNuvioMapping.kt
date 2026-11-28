package com.nuvio.app.features.caliumtracking

import com.nuvio.app.features.tracking.TrackingCatalogReference
import com.nuvio.app.features.tracking.TrackingExternalIds
import com.nuvio.app.features.tracking.TrackingListStatus
import com.nuvio.app.features.tracking.TrackingMediaKind
import com.nuvio.app.features.tracking.TrackingMediaReference

/**
 * Translation between Calium tracking rows and the Nuvio tracking seam.
 *
 * Calium history/favorites address anime as raw Anizium ids, while Nuvio content ids use the
 * `calium:<animeId>` prefix (see the account adapters). Tracking rows follow the same rule.
 */
internal fun CaliumTrackingStatus.toNuvioListStatus(): TrackingListStatus = when (this) {
    CaliumTrackingStatus.WATCHING -> TrackingListStatus.WATCHING
    CaliumTrackingStatus.COMPLETED -> TrackingListStatus.COMPLETED
    CaliumTrackingStatus.ON_HOLD -> TrackingListStatus.ON_HOLD
    CaliumTrackingStatus.DROPPED -> TrackingListStatus.DROPPED
    CaliumTrackingStatus.PLAN_TO_WATCH -> TrackingListStatus.PLAN_TO_WATCH
}

internal fun TrackingListStatus.toCaliumTrackingStatus(): CaliumTrackingStatus = when (this) {
    TrackingListStatus.WATCHING -> CaliumTrackingStatus.WATCHING
    TrackingListStatus.COMPLETED -> CaliumTrackingStatus.COMPLETED
    TrackingListStatus.ON_HOLD -> CaliumTrackingStatus.ON_HOLD
    TrackingListStatus.DROPPED -> CaliumTrackingStatus.DROPPED
    TrackingListStatus.PLAN_TO_WATCH -> CaliumTrackingStatus.PLAN_TO_WATCH
}

internal fun CaliumTrackingEntry.toTrackingMediaReference(): TrackingMediaReference =
    TrackingMediaReference(
        kind = TrackingMediaKind.ANIME,
        title = title,
        ids = TrackingExternalIds(
            mal = malId?.toLong(),
            anilist = anilistId?.toLong(),
        ),
        catalog = sourceId?.takeIf { it.isNotBlank() }?.let { rawSourceId ->
            TrackingCatalogReference(
                contentId = caliumTrackingContentId(rawSourceId),
                contentType = "series",
            )
        },
        posterUrl = value.poster,
    )

internal fun caliumTrackingContentId(rawSourceId: String): String =
    if (rawSourceId.startsWith(CALIUM_CONTENT_PREFIX)) {
        rawSourceId
    } else {
        CALIUM_CONTENT_PREFIX + rawSourceId
    }

internal fun caliumTrackingRawSourceId(contentId: String): String =
    contentId.removePrefix(CALIUM_CONTENT_PREFIX)

private const val CALIUM_CONTENT_PREFIX = "calium:"
