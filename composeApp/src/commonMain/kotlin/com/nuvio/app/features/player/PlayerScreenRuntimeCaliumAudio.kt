package com.nuvio.app.features.player

import androidx.compose.runtime.LaunchedEffect
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.streams.AddonStreamGroup
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamsEmptyStateReason
import com.nuvio.app.features.streams.StreamsUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Player bridge for providers that ship every audio language as a separate stream URL with one
 * variant per quality (Calium). Only providers using this addon id are touched; every other source
 * keeps the engine's embedded audio track list untouched.
 *
 * The value must stay in sync with the Calium content provider's addon id; it is duplicated here
 * so the player tree does not depend on the content layer at compile time.
 */
internal const val CALIUM_PLAYER_PROVIDER_ID = "calium"

internal data class CaliumAudioSelection(
    val tracks: List<AudioTrack>,
    val selectedIndex: Int,
    val groups: List<CaliumAudioGroup>,
    val streams: List<StreamItem>,
)

internal fun StreamItem.toCaliumAudioVariantOrNull(): CaliumAudioVariant? {
    if (!addonId.equals(CALIUM_PLAYER_PROVIDER_ID, ignoreCase = true)) return null
    val url = playableDirectUrl ?: return null
    val label = sourceName?.trim()?.takeIf { it.isNotEmpty() }
        ?: description?.trim()?.takeIf { it.isNotEmpty() }
        ?: addonName
    val key = behaviorHints.bingeGroup?.trim()?.takeIf { it.isNotEmpty() }
        ?: sourceName?.trim()?.takeIf { it.isNotEmpty() }
        ?: label
    return CaliumAudioVariant(
        groupKey = key,
        groupLabel = label,
        qualityLabel = name?.trim()?.takeIf { it.isNotEmpty() },
        url = url,
    )
}

internal fun StreamItem.caliumAudioGroupKey(): String? =
    toCaliumAudioVariantOrNull()?.groupKey

/**
 * Timing for the episode that is actually playing. Provider timing for this exact video id wins;
 * the launch timing only applies to the launched video. A new episode never inherits the previous
 * episode's intro window or next-episode marker.
 */
internal fun PlayerScreenRuntime.sourceTimingForActiveItem(): PlayerSourceTiming? {
    val videoId = activeVideoId
    if (videoId != null) {
        providedSourceTimings[videoId]?.let { return it }
    }
    val launchTiming = args.sourceTiming ?: return null
    return launchTiming.takeIf { videoId == null || videoId == args.videoId }
}

internal fun PlayerScreenRuntime.storeProvidedTiming(videoId: String?, timing: PlayerSourceTiming?) {
    val id = videoId?.trim()?.takeIf { it.isNotEmpty() } ?: return
    providedSourceTimings = if (timing == null) {
        providedSourceTimings - id
    } else {
        providedSourceTimings + (id to timing)
    }
}

/**
 * All known Calium streams for the item that is actually playing.
 *
 * Provider-supplied and embedded streams win when they contain the active URL; otherwise only the
 * source/episode state that contains it is used. Source and episode states can hold different
 * episodes at the same time (the auto-play preload loads the next one), so merging them could
 * offer a different episode's URL under the current language labels. Falling back to the launch
 * stream alone is safe: fewer than two groups simply leaves the audio sheet untouched.
 */
internal fun PlayerScreenRuntime.caliumStreams(): List<StreamItem> {
    fun List<StreamItem>.playableCalium(): List<StreamItem> = filter { stream ->
        stream.addonId.equals(CALIUM_PLAYER_PROVIDER_ID, ignoreCase = true) &&
            stream.playableDirectUrl != null
    }

    val providedStreams = providedSourceStreams.playableCalium()
    val embeddedStreams = activeVideoId
        ?.let { videoId -> MetaDetailsRepository.findEmbeddedStreams(videoId) }
        .orEmpty()
        .playableCalium()
    val sourceStreams = sourceStreamsState.groups.flatMap { group -> group.streams }.playableCalium()
    val episodeStreams = episodeStreamsRepoState.groups.flatMap { group -> group.streams }.playableCalium()
    val containing = when {
        // Both of these are requested for the current item, so they stay valid even when the
        // provider hands out fresh signed URLs that differ from the launched one.
        providedStreams.isNotEmpty() -> providedStreams
        embeddedStreams.isNotEmpty() -> embeddedStreams
        sourceStreams.any { it.playableDirectUrl == activeSourceUrl } -> sourceStreams
        episodeStreams.any { it.playableDirectUrl == activeSourceUrl } -> episodeStreams
        else -> activeStream?.let(::listOf).orEmpty().playableCalium()
    }
    return containing.distinctBy { it.playableDirectUrl }
}

internal fun PlayerScreenRuntime.providedSourceRequestKey(): String = listOf(
    activeVideoId.orEmpty(),
    parentMetaId,
    activeSeasonNumber?.toString().orEmpty(),
    activeEpisodeNumber?.toString().orEmpty(),
).joinToString("|")

/**
 * Asks the installed provider for this item's variants. The provider owns the network/cache; the
 * player only keeps the result for the current item and drops it when the episode changes.
 */
internal suspend fun PlayerScreenRuntime.refreshProvidedSourceStreams(force: Boolean = false) {
    if (!PlayerSourceStreamsProvider.isInstalled) return
    if (!isCaliumPlayback()) return
    val key = providedSourceRequestKey()
    if (!force && providedSourceRequestKey == key &&
        (providedSourceStreamsLoaded || providedSourceStreamsLoading)
    ) return

    val requestedVideoId = activeVideoId
    providedSourceRequestKey = key
    providedSourceStreamsLoading = true
    providedSourceStreamsLoaded = false
    val sources = fetchProvidedSources(requestedVideoId, activeSeasonNumber, activeEpisodeNumber)
    if (providedSourceRequestKey != key) return
    storeProvidedTiming(requestedVideoId, sources.timing)
    providedSourceStreams = sources.streams.filter { it.playableDirectUrl != null }
    providedSourceStreamsLoading = false
    providedSourceStreamsLoaded = true
}

/** Streams and timing the provider exposes for a neighbouring episode, used by auto-next. */
internal suspend fun PlayerScreenRuntime.fetchProvidedSourcesForEpisode(
    episode: NextEpisodeInfo,
): PlayerProvidedSources = fetchProvidedSources(episode.videoId, episode.season, episode.episode)

/** Streams and timing the provider exposes for the episode that is playing, used by retry. */
internal suspend fun PlayerScreenRuntime.fetchProvidedSourcesForActiveItem(): PlayerProvidedSources =
    fetchProvidedSources(activeVideoId, activeSeasonNumber, activeEpisodeNumber)

/** Streams and timing the provider exposes for a specific episode, used by room switching. */
internal suspend fun PlayerScreenRuntime.fetchProvidedSourcesForVideo(
    video: MetaVideo,
): PlayerProvidedSources = fetchProvidedSources(video.id, video.season, video.episode)

/** The next episode's stream that keeps the current language and quality, if the provider has it. */
internal fun selectProvidedEpisodeStream(
    sources: PlayerProvidedSources,
    bingeGroup: String?,
    qualityLabel: String?,
    fallbackAudioPreference: CaliumAudioPreference? = null,
    fallbackQualityPreference: CaliumQualityPreference? = null,
): StreamItem? = selectProvidedEpisodeStream(
    streams = sources.streams,
    bingeGroup = bingeGroup,
    qualityLabel = qualityLabel,
    fallbackAudioPreference = fallbackAudioPreference,
    fallbackQualityPreference = fallbackQualityPreference,
)

internal fun selectProvidedEpisodeStream(
    streams: List<StreamItem>,
    bingeGroup: String?,
    qualityLabel: String?,
    fallbackAudioPreference: CaliumAudioPreference? = null,
    fallbackQualityPreference: CaliumQualityPreference? = null,
): StreamItem? {
    val variants = streams.mapNotNull { it.toCaliumAudioVariantOrNull() }
    val selected = variants.selectProvidedEpisodeVariant(
        groupKey = bingeGroup,
        qualityLabel = qualityLabel,
        fallbackAudioPreference = fallbackAudioPreference,
        fallbackQualityPreference = fallbackQualityPreference,
    ) ?: return null
    return streams.firstOrNull { it.playableDirectUrl == selected.url }
}

private suspend fun PlayerScreenRuntime.fetchProvidedSources(
    videoId: String?,
    season: Int?,
    episode: Int?,
): PlayerProvidedSources {
    if (!PlayerSourceStreamsProvider.isInstalled) return PlayerProvidedSources()
    if (!isCaliumPlayback()) return PlayerProvidedSources()
    return try {
        PlayerSourceStreamsProvider.request(
            PlayerSourceStreamsRequest(
                videoId = videoId,
                parentMetaId = parentMetaId,
                parentMetaType = parentMetaType,
                contentType = contentType,
                season = season,
                episode = episode,
            ),
        )
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        PlayerProvidedSources()
    }
}

/**
 * Loads the manual next-episode source list through the provider. Returns true when the provider
 * owns this request; the caller then skips the add-on fetch. The timing of the requested episode
 * is kept so the switch can use its own intro/next metadata.
 */
internal fun PlayerScreenRuntime.requestProvidedEpisodeSources(episode: MetaVideo): Boolean {
    if (!isCaliumPlayback() || !PlayerSourceStreamsProvider.isInstalled) return false
    val token = ++providedEpisodeRequestToken
    providedEpisodeStreamsEpisodeId = episode.id
    providedEpisodeStreamsUiState = providedStreamsUiState(
        streams = emptyList(),
        isLoading = true,
    )
    scope.launch {
        val sources = fetchProvidedSources(episode.id, episode.season, episode.episode)
        if (token != providedEpisodeRequestToken) return@launch
        storeProvidedTiming(episode.id, sources.timing)
        providedEpisodeStreamsUiState = providedStreamsUiState(
            streams = sources.streams.filter { it.playableDirectUrl != null },
            isLoading = false,
        )
    }
    return true
}

internal fun PlayerScreenRuntime.providedEpisodeSourceUiState(): StreamsUiState? {
    if (!isCaliumPlayback() || !PlayerSourceStreamsProvider.isInstalled) return null
    if (episodeStreamsPanelState.selectedEpisode?.id != providedEpisodeStreamsEpisodeId) return null
    return providedEpisodeStreamsUiState
}

internal fun PlayerScreenRuntime.clearProvidedEpisodeSourceState() {
    providedEpisodeRequestToken += 1
    providedEpisodeStreamsEpisodeId = null
    providedEpisodeStreamsUiState = null
}

private fun PlayerScreenRuntime.providedStreamsUiState(
    streams: List<StreamItem>,
    isLoading: Boolean,
): StreamsUiState {
    val groupName = activeProviderName.ifBlank { "Calium" }
    val groupId = activeProviderAddonId ?: CALIUM_PLAYER_PROVIDER_ID
    return if (streams.isEmpty() && !isLoading) {
        StreamsUiState(emptyStateReason = StreamsEmptyStateReason.NoStreamsFound)
    } else {
        StreamsUiState(
            groups = listOf(
                AddonStreamGroup(
                    addonName = groupName,
                    addonId = groupId,
                    streams = streams,
                    isLoading = isLoading,
                ),
            ),
            activeAddonIds = setOf(groupId),
            isAnyLoading = isLoading,
        )
    }
}

/**
 * The sources panel state for provider-supplied variants, or null to keep the add-on state.
 * A loading placeholder keeps the panel from flashing an empty "no add-ons" state while the
 * provider answers.
 */
internal fun PlayerScreenRuntime.providedSourceUiState(): StreamsUiState? {
    if (!isCaliumPlayback() || !PlayerSourceStreamsProvider.isInstalled) return null
    return when {
        providedSourceStreamsLoaded -> providedStreamsUiState(
            streams = providedSourceStreams,
            isLoading = false,
        )
        else -> providedStreamsUiState(streams = emptyList(), isLoading = true)
    }
}

internal fun PlayerScreenRuntime.isCaliumPlayback(): Boolean =
    activeProviderAddonId?.equals(CALIUM_PLAYER_PROVIDER_ID, ignoreCase = true) == true ||
        activeProviderName.equals("Calium", ignoreCase = true)

/**
 * Audio-language rows for the existing audio sheet, or null when this is not a Calium playback or
 * the item exposes a single language. Synthesized tracks use the provider's group order; the
 * current group is selected from the stream that is actually playing.
 */
internal fun PlayerScreenRuntime.caliumAudioSelection(): CaliumAudioSelection? {
    if (!isCaliumPlayback()) return null
    val streams = caliumStreams()
    if (streams.size < 2) return null
    val variants = streams.mapNotNull { it.toCaliumAudioVariantOrNull() }
    val groups = variants.toCaliumAudioGroups()
    if (groups.size < 2) return null

    val currentStream = activeStream ?: streams.firstOrNull { it.playableDirectUrl == activeSourceUrl }
    val selectedKey = currentStream?.caliumAudioGroupKey()
    val selectedIndex = groups.indexOfFirst { it.key == selectedKey }.takeIf { it >= 0 } ?: 0

    val tracks = groups.mapIndexed { index, group ->
        AudioTrack(
            index = index,
            id = group.key,
            label = group.label,
            language = group.languageCodeOrNull(),
            isSelected = index == selectedIndex,
        )
    }
    return CaliumAudioSelection(
        tracks = tracks,
        selectedIndex = selectedIndex,
        groups = groups,
        streams = streams,
    )
}

/**
 * Switches to [index]'s language, keeping the current quality inside it when the provider offers
 * it. The player's normal source switch restores the watch position, so this never resets to 0:00.
 */
internal fun PlayerScreenRuntime.switchCaliumAudioGroup(index: Int) {
    val selection = caliumAudioSelection() ?: return
    val group = selection.groups.getOrNull(index) ?: return
    markCaliumSelectionAsUserChosen()
    val currentQuality = (activeStream
        ?: selection.streams.firstOrNull { it.playableDirectUrl == activeSourceUrl })
        ?.name
    val variant = group.variantMatching(currentQuality)
    if (variant.url == activeSourceUrl) return
    val stream = selection.streams.firstOrNull { it.playableDirectUrl == variant.url } ?: return
    switchToSource(stream)
}

/**
 * A manual Calium choice must survive the default reconciliation. Applies to an audio-sheet pick
 * and to a stream picked from the sources panel; internal stream switches keep the default path.
 */
internal fun PlayerScreenRuntime.markCaliumSelectionAsUserChosen() {
    if (!isCaliumPlayback()) return
    isUserExplicitAudioSelection = true
    caliumUserSelectedAudio = true
}

/**
 * Reconciles the first automatic playback with the persisted audio group and quality once the
 * provider variants are known. Position is carried into the switch, controls keep their previous
 * visibility, and a room session, a manual selection or an already reconciled item is left alone.
 */
internal fun PlayerScreenRuntime.reconcileCaliumAudioDefaults() {
    if (!isCaliumPlayback()) return
    if (!initialLoadCompleted) return
    if (roomSession != null || isPartySynced) return
    if (isUserExplicitAudioSelection || caliumUserSelectedAudio) return
    val videoId = activeVideoId ?: return
    val preferenceKey = buildString {
        append(videoId)
        append('|')
        append(playerSettingsUiState.caliumDefaultAudioGroup.storedValue)
        append('|')
        append(playerSettingsUiState.caliumDefaultQuality.storedValue)
    }
    if (caliumDefaultReconciledKey == preferenceKey) return

    val streams = caliumStreams()
    val groups = streams.mapNotNull { it.toCaliumAudioVariantOrNull() }.toCaliumAudioGroups()
    if (groups.isEmpty()) return

    val group = groups.firstOrNull {
        it.audioPreference() == playerSettingsUiState.caliumDefaultAudioGroup
    } ?: return
    val variant = group.variantMatching(playerSettingsUiState.caliumDefaultQuality.storedValue)
    caliumDefaultReconciledKey = preferenceKey
    if (variant.url == activeSourceUrl) return
    val currentStream = activeStream
        ?: streams.firstOrNull { it.playableDirectUrl == activeSourceUrl }
    if (currentStream?.toCaliumAudioVariantOrNull()?.groupKey == group.key &&
        currentStream?.name?.trim().equals(variant.qualityLabel?.trim(), ignoreCase = true)
    ) {
        return
    }

    val stream = streams.firstOrNull { it.playableDirectUrl == variant.url } ?: return
    val resumeAtMs = playbackSnapshot.positionMs
        .takeIf { playbackSnapshotKey == activePlaybackKey && it > 0L }
        ?: activeInitialPositionMs
    val controlsWereVisible = controlsVisible
    val sourcesWereVisible = showSourcesPanel
    switchToSource(stream)
    activeInitialPositionMs = resumeAtMs
    activeInitialProgressFraction = null
    controlsVisible = controlsWereVisible
    showSourcesPanel = sourcesWereVisible
}

@androidx.compose.runtime.Composable
internal fun PlayerScreenRuntime.BindCaliumAudioDefaults() {
    if (!isCaliumPlayback()) return
    val streams = caliumStreams()
    LaunchedEffect(
        activeVideoId,
        activeSourceUrl,
        initialLoadCompleted,
        roomSession,
        isPartySynced,
        isUserExplicitAudioSelection,
        caliumUserSelectedAudio,
        playerSettingsUiState.caliumDefaultAudioGroup,
        playerSettingsUiState.caliumDefaultQuality,
        streams.map { it.playableDirectUrl },
    ) {
        reconcileCaliumAudioDefaults()
    }
}

internal fun CaliumAudioGroup.languageCodeOrNull(): String? {
    val code = key.substringAfterLast(':').trim()
    return code.takeIf { it.length in 2..3 && it.all(Char::isLetter) }
}
