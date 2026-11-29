package com.nuvio.app.features.player

import com.nuvio.app.features.streams.StreamItem
import kotlinx.coroutines.launch

/**
 * Terminal retry for a Calium playback error. It re-resolves the same rendition (language and
 * quality) through the provider bridge and restarts it at the last position, or reopens the same
 * URL when no provider is installed. The bounded stall budget is reset so the retried playback
 * gets its own three attempts.
 *
 * Only Calium playback exposes this action; every other source keeps Nuvio's error overlay with
 * its single back action.
 */
internal fun PlayerScreenRuntime.canRetryCaliumPlayback(): Boolean =
    isCaliumPlayback() &&
        (PlayerSourceStreamsProvider.isInstalled || isReopenableNetworkSource(activeSourceUrl))

internal fun PlayerScreenRuntime.retryCaliumPlayback() {
    if (!isCaliumPlayback()) return
    val resumeAtMs = playbackSnapshot.positionMs
        .takeIf { playbackSnapshotKey == activePlaybackKey && it > 0L }
        ?: activeInitialPositionMs.coerceAtLeast(0L)
    val qualityLabel = activeStream?.name
    val bingeGroup = currentStreamBingeGroup

    stallRecovery.resetAttempts()
    errorMessage = null
    controlsVisible = !playerControlsLocked

    if (!PlayerSourceStreamsProvider.isInstalled) {
        reopenPlaybackAt(resumeAtMs)
        return
    }

    scope.launch {
        val sources = fetchProvidedSourcesForActiveItem()
        val selected = selectProvidedEpisodeStream(
            streams = sources.streams,
            bingeGroup = bingeGroup,
            qualityLabel = qualityLabel,
            fallbackAudioPreference = playerSettingsUiState.caliumDefaultAudioGroup,
            fallbackQualityPreference = playerSettingsUiState.caliumDefaultQuality,
        )
        if (selected?.playableDirectUrl != null && selected.playableDirectUrl != activeSourceUrl) {
            storeProvidedTiming(activeVideoId, sources.timing)
            switchToSource(selected)
            // The source switch starts from the playback snapshot; keep the position the retry
            // captured when the engine had already lost it.
            activeInitialPositionMs = resumeAtMs
            activeInitialProgressFraction = null
        } else {
            storeProvidedTiming(activeVideoId, sources.timing)
            reopenPlaybackAt(resumeAtMs)
        }
    }
}

internal fun PlayerScreenRuntime.reopenPlaybackAt(positionMs: Long, markOpening: Boolean = false) {
    val resumeAtMs = positionMs.coerceAtLeast(0L)
    if (markOpening) initialLoadCompleted = false
    activeInitialPositionMs = resumeAtMs
    activeInitialProgressFraction = null
    initialSeekApplied = resumeAtMs <= 0L
    errorMessage = null
    playerController = null
    playerControllerSourceUrl = null
    stallRecoveryGeneration += 1
}

/** How many provider recoveries one item gets before its failure is reported as final. */
internal const val MAX_CALIUM_RECOVERY_ATTEMPTS = 3

/** A provider stream that can replace the failed one, and whether it keeps the same rendition. */
internal data class CaliumRecoveryCandidate(
    val stream: StreamItem,
    val sameRendition: Boolean,
)

/**
 * Picks what the provider offers to replace a failed Calium source.
 *
 * The same language and quality with a fresh URL is not a visible change: it is the provider
 * re-signing the rendition that is already playing, and it is always allowed. Any other pick is a
 * rendition change, so it only happens when [allowAnotherRendition] says Nuvio's own rules allow
 * replacing the source. Another quality of the same language is preferred before another
 * language, and another language is only reached through the persisted preference, never by
 * falling through the provider's order on its own.
 *
 * [excludedUrls] holds the URLs already failed or tried for this item, so a provider that keeps
 * handing out the same links cannot start a second switch to one of them.
 */
internal fun selectCaliumRecoveryCandidate(
    streams: List<StreamItem>,
    failedUrl: String,
    failedGroupKey: String?,
    failedQualityLabel: String?,
    allowAnotherRendition: Boolean,
    excludedUrls: Set<String> = emptySet(),
    audioPreference: CaliumAudioPreference? = null,
    qualityPreference: CaliumQualityPreference? = null,
): CaliumRecoveryCandidate? {
    val variants = streams
        .mapNotNull { it.toCaliumAudioVariantOrNull() }
        .filter { variant -> variant.url != failedUrl && variant.url !in excludedUrls }
    if (variants.isEmpty()) return null

    fun candidateFor(variant: CaliumAudioVariant, sameRendition: Boolean): CaliumRecoveryCandidate? =
        streams
            .firstOrNull { it.playableDirectUrl == variant.url }
            ?.let { stream -> CaliumRecoveryCandidate(stream = stream, sameRendition = sameRendition) }

    val groups = variants.toCaliumAudioGroups()
    val failedGroup = failedGroupKey
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { key -> groups.firstOrNull { it.key == key } }

    // 1. A fresh signed URL for the rendition that failed: language and quality stay identical.
    failedGroup?.variants
        ?.firstOrNull { variant ->
            failedQualityLabel == null ||
                variant.qualityLabel.equals(failedQualityLabel, ignoreCase = true)
        }
        ?.let { variant -> return candidateFor(variant, sameRendition = true) }

    if (!allowAnotherRendition) return null

    // 2. Another quality of the language that failed, before any other language is considered.
    failedGroup?.variants
        ?.firstOrNull()
        ?.let { variant -> return candidateFor(variant, sameRendition = false) }

    // 3. The language the profile prefers, at the best quality it offers.
    audioPreference
        ?.let { preference -> groups.selectCaliumAudioGroup(preference) }
        ?.let { group -> group.variantMatching(qualityPreference?.storedValue) }
        ?.let { variant -> return candidateFor(variant, sameRendition = false) }

    // Without a persisted preference there is nothing that says which language should take over,
    // so the provider's own order is never used as an implicit pick.
    return null
}

/**
 * True when the playing source belongs to the provider bridge. Calium content is not an add-on, so
 * with a provider installed the add-on refresh and fallback can never answer for this playback.
 */
internal fun PlayerScreenRuntime.ownsCaliumProviderPlayback(): Boolean =
    isCaliumPlayback() && PlayerSourceStreamsProvider.isInstalled

/**
 * Handles a playback failure that belongs to the provider bridge.
 *
 * Returns false, changing nothing, for every other playback so Nuvio's add-on ordering is kept
 * exactly. For provider-owned Calium playback it either starts a provider recovery or reports the
 * error immediately, and always returns true: the caller must not fall through to the add-on
 * refresh/fallback, which would poll an empty add-on search for a provider item.
 */
internal fun PlayerScreenRuntime.handleCaliumPlaybackFailure(message: String?): Boolean {
    if (message == null) return false
    if (!ownsCaliumProviderPlayback()) return false
    if (tryRecoverCaliumPlaybackAfterError(message)) return true
    // No recovery could start: a local download, an offline player, a spent budget or an error the
    // engine already produced for this URL. Nothing is left that could answer, so report it now.
    errorMessage = message
    controlsVisible = !playerControlsLocked
    removeFailedStreamFromCache()
    return true
}

/**
 * Recovers Calium playback through the provider bridge instead of the add-on fetcher.
 *
 * Calium content is not an add-on, so [PlayerStreamsRepository] can only answer "no streams" and
 * both the expired-link refresh and the source fallback would dead-end there. This asks
 * [PlayerSourceStreamsProvider] for the item that is playing and:
 * - renews the exact rendition (same language, same quality) at the current position, which is
 *   what an expired signed URL needs, and is also what an explicitly chosen track keeps;
 * - only when the failed source was the one auto selection actually picked, playback had not
 *   started, and the user never picked a track in this session, replaces it with another quality
 *   of the same language and finally with the profile's preferred language. Nuvio's add-on
 *   auto-play settings are not consulted: they stay hidden for Calium and may be off or MANUAL
 *   while Calium still auto-plays its own default stream.
 *
 * Local downloads are never refreshed: a `file://` source has no provider link to renew. Attempts
 * are bounded per item and per failed URL, and the switch is fenced by the item and source that
 * were playing when the provider was asked.
 *
 * Returns true only when this call started a recovery. Reaching here means the caller already
 * decided the failure belongs to the provider bridge (`handleCaliumPlaybackFailure`).
 */
internal fun PlayerScreenRuntime.tryRecoverCaliumPlaybackAfterError(message: String?): Boolean {
    if (!isCaliumPlayback()) return false
    if (!PlayerSourceStreamsProvider.isInstalled) return false

    val failedUrl = activeSourceUrl
    if (!isReopenableNetworkSource(failedUrl)) return false
    if (isNetworkOffline()) return false
    if (caliumRecoveryJob?.isActive == true) return true
    val failedVideoId = activeVideoId ?: return false
    if (!beginCaliumRecoveryAttempt(failedVideoId, failedUrl)) return false

    val failedVariant = (
        caliumStreams().firstOrNull { stream -> stream.playableDirectUrl == failedUrl }
            ?: activeStream
        )?.toCaliumAudioVariantOrNull()

    // Another rendition is visible to the user, so it only happens for a source auto selection
    // actually picked (the player's own provenance, not the add-on auto-play settings, which stay
    // hidden and possibly off for Calium), and never overrides a track picked in this session.
    // An explicit choice still gets its own rendition refreshed above.
    val mayChangeRendition = !initialLoadCompleted &&
        failedUrl == autoSelectedSourceUrl &&
        !isUserExplicitAudioSelection &&
        !caliumUserSelectedAudio

    errorMessage = null
    controlsVisible = !playerControlsLocked
    caliumRecoveryJob = scope.launch {
        val sources = fetchProvidedSourcesForActiveItemOrNull()
        // Fence: another episode or source started while the provider was answering.
        if (activeVideoId != failedVideoId || activeSourceUrl != failedUrl) return@launch
        if (sources == null) {
            // The bridge itself failed, so nothing was learned about this URL. Keep the attempt
            // spent (a failing provider stays bounded) but do not write the URL off: the next error
            // may recover it. The failure is logged by the provider seam, never swallowed.
            caliumRecoveryAttemptedSourceUrl = null
            errorMessage = message
            controlsVisible = !playerControlsLocked
            return@launch
        }
        storeProvidedTiming(failedVideoId, sources.timing)
        val candidate = selectCaliumRecoveryCandidate(
            streams = sources.streams,
            failedUrl = failedUrl,
            failedGroupKey = failedVariant?.groupKey,
            failedQualityLabel = failedVariant?.qualityLabel,
            allowAnotherRendition = mayChangeRendition,
            excludedUrls = caliumRecoveryTriedUrls,
            audioPreference = playerSettingsUiState.caliumDefaultAudioGroup,
            qualityPreference = playerSettingsUiState.caliumDefaultQuality,
        )
        val refreshedUrl = candidate?.stream?.playableDirectUrl
        if (candidate == null || refreshedUrl == null) {
            errorMessage = message
            controlsVisible = !playerControlsLocked
            return@launch
        }
        playReplacementSource(candidate.stream, refreshedUrl, failedVideoId)
    }
    return true
}

/**
 * Spends one recovery attempt for [failedUrl]. The budget belongs to the item, so a provider that
 * keeps returning unusable links cannot loop, while a genuine later failure in the same item still
 * gets its own attempt.
 */
private fun PlayerScreenRuntime.beginCaliumRecoveryAttempt(
    videoId: String,
    failedUrl: String,
): Boolean {
    if (caliumRecoveryVideoId != videoId) {
        caliumRecoveryVideoId = videoId
        caliumRecoveryAttempts = 0
        caliumRecoveryAttemptedSourceUrl = null
        caliumRecoveryTriedUrls.clear()
    }
    if (caliumRecoveryAttempts >= MAX_CALIUM_RECOVERY_ATTEMPTS) return false
    // An engine that repeats its error must not start a second provider round trip for one URL.
    if (caliumRecoveryAttemptedSourceUrl == failedUrl) return false
    caliumRecoveryAttempts += 1
    caliumRecoveryAttemptedSourceUrl = failedUrl
    caliumRecoveryTriedUrls += failedUrl
    return true
}
