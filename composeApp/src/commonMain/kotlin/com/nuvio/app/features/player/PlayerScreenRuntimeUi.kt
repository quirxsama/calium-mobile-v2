package com.nuvio.app.features.player

import nuvio.composeapp.generated.resources.Res
import org.jetbrains.compose.resources.stringResource
import androidx.compose.material3.Text
import nuvio.composeapp.generated.resources.calium_clip_saved
import kotlinx.coroutines.delay
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Snackbar
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import com.nuvio.app.core.ui.LocalCaliumTv
import com.nuvio.app.core.ui.PlatformBackHandler
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.CaliumShellPolicy
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.core.ui.LocalFold
import com.nuvio.app.features.p2p.P2pStreamingState
import com.nuvio.app.features.party.PartyRepository
import com.nuvio.app.features.p2p.formatP2pMegabytes
import com.nuvio.app.features.p2p.formatP2pSpeed
import com.nuvio.app.features.player.skip.internalSkipAction
import com.nuvio.app.features.servers.ServerStreams
import com.nuvio.app.features.streams.streamAddonInstanceId
import com.nuvio.app.isIos
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*

@Composable
internal fun PlayerScreenRuntime.RenderPlayerRuntimeUi(
    partyPanelWidth: Dp,
    partyPanelInset: Dp,
    dockPartyPanel: Boolean,
) {
    val runtime = this
    val isInPip = rememberIsInPictureInPicture()
    val displayedPositionMs = scrubbingPositionMs ?: playbackSnapshot.positionMs
    val isEpisode = activeSeasonNumber != null && activeEpisodeNumber != null
    val currentGestureFeedback = liveGestureFeedback ?: gestureFeedback
    val isP2pPlaybackActive = activeTorrentInfoHash != null
    val p2pConnecting = p2pStreamingState as? P2pStreamingState.Connecting
    val p2pStats = p2pStreamingState as? P2pStreamingState.Streaming
    val p2pPeerInfo = p2pStats?.let { stats ->
        org.jetbrains.compose.resources.stringResource(
            nuvio.composeapp.generated.resources.Res.string.player_torrent_peer_info,
            stats.seeds,
            stats.peers,
        )
    }
    val p2pDownloadSpeed = p2pStats?.let { formatP2pSpeed(it.downloadSpeed) }
    val p2pLoadingBytes = p2pStats?.let { maxOf(it.downloadedBytes, it.deliveredBytes) } ?: 0L
    val connectingPeerInfo = p2pConnecting?.let { state ->
        org.jetbrains.compose.resources.stringResource(
            nuvio.composeapp.generated.resources.Res.string.player_torrent_peer_info,
            state.seeds,
            state.peers,
        )
    }
    val p2pInitialLoadingMessage = when {
        !isP2pPlaybackActive || initialLoadCompleted -> null
        p2pConnecting != null -> {
            if (p2pSettingsUiState.hideTorrentStats) {
                p2pConnectingPhaseLabel(p2pConnecting.phase)
            } else {
                org.jetbrains.compose.resources.stringResource(
                    nuvio.composeapp.generated.resources.Res.string.player_torrent_connecting_status,
                    p2pConnectingPhaseLabel(p2pConnecting.phase),
                    connectingPeerInfo.orEmpty(),
                    formatP2pSpeed(p2pConnecting.downloadSpeed),
                )
            }
        }
        p2pStats != null -> {
            if (p2pSettingsUiState.hideTorrentStats) {
                null
            } else {
                org.jetbrains.compose.resources.stringResource(
                    nuvio.composeapp.generated.resources.Res.string.player_torrent_loading_status,
                    formatP2pMegabytes(p2pLoadingBytes),
                    p2pPeerInfo.orEmpty(),
                    p2pDownloadSpeed.orEmpty(),
                )
            }
        }
        else -> org.jetbrains.compose.resources.stringResource(
            nuvio.composeapp.generated.resources.Res.string.player_torrent_starting_engine,
        )
    }
    val bufferedAheadMs = (playbackSnapshot.bufferedPositionMs - playbackSnapshot.positionMs)
        .coerceAtLeast(0L)
    val p2pInitialLoadingProgress = when {
        !isP2pPlaybackActive || initialLoadCompleted || p2pStats == null -> null
        else -> p2pInitialLoadingProgress(
            bufferedAheadMs = bufferedAheadMs,
            downloadedBytes = p2pStats.downloadedBytes,
            deliveredBytes = p2pStats.deliveredBytes,
        )
    }
    val showP2pRebufferStats = isP2pPlaybackActive &&
        initialLoadCompleted &&
        playbackSnapshot.isLoading &&
        p2pStats != null &&
        !p2pSettingsUiState.hideTorrentStats
    val p2pRebufferMessage = when {
        !showP2pRebufferStats -> null
        else -> {
            val bufferedSeconds = ((playbackSnapshot.bufferedPositionMs - playbackSnapshot.positionMs) / 1000L)
                .coerceAtLeast(0L)
            "${bufferedSeconds}s buffered · ${p2pPeerInfo.orEmpty()} · ${p2pDownloadSpeed.orEmpty()}"
        }
    }
    val p2pRebufferProgress = when {
        !showP2pRebufferStats -> null
        else -> {
            val bufferedSeconds = ((playbackSnapshot.bufferedPositionMs - playbackSnapshot.positionMs) / 1000f)
                .coerceAtLeast(0f)
            (bufferedSeconds / 10f).coerceIn(0f, 1f)
        }
    }
    val gestureCallbacks = rememberSurfaceGestureCallbacks()
    val fold = LocalFold.current?.takeIf { !isInPip }
    val videoModifier = if (fold != null) Modifier.fillMaxWidth().height(fold.top) else Modifier.fillMaxSize()
    val panelModifier = if (fold != null) Modifier.fillMaxSize().padding(top = fold.bottom) else Modifier.fillMaxSize()
    // Playback overlays belong to the window HUD, not to the video picture. A fold keeps its
    // dedicated video half; every flat phone/tablet hosts them edge to edge so Fit/Fill/Zoom can
    // only move the picture and can never shrink the gesture feedback or provider buttons.
    val playbackOverlayModifier = if (fold != null) {
        videoModifier
    } else {
        Modifier.fillMaxSize().padding(end = partyPanelInset)
    }
    // The controls host is the window safe viewport, not the video rectangle or the gesture
    // surface. Keeping it out of the clipped video box means a letterboxed 16:9 stream (or a
    // fold's video half) can never shrink the controls to the picture bounds.
    val hudModifier = if (fold != null) {
        Modifier.fillMaxSize().padding(top = fold.bottom)
    } else {
        Modifier.fillMaxSize().padding(end = partyPanelInset)
    }
    val playbackGesturesEnabled = initialLoadCompleted && errorMessage == null
    val keyFocusRequester = remember { FocusRequester() }
    val television = LocalCaliumTv.current
    val tvFocus = LocalFocusManager.current
    val tvScope = rememberCoroutineScope()
    LaunchedEffect(keyFocusRequester, television && controlsVisible) {
        if (!television || !controlsVisible) keyFocusRequester.requestFocus()
    }
    if (television) {
        PlatformBackHandler(enabled = controlsVisible) {
            controlsVisible = false
            keyFocusRequester.requestFocus()
        }
    }

    BindAutoSyncRuntimeEffects() // AutoSync hook
    BindCaliumAudioDefaults()

    val remote = if (!television) Modifier else Modifier.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        if (controlsVisible) controlsActivityTick++
        if (playerControlsLocked) {
            if (event.key == Key.DirectionCenter || event.key == Key.Enter) {
                unlockPlayerControls()
                return@onPreviewKeyEvent true
            }
            return@onPreviewKeyEvent false
        }
        when (event.key) {
            Key.MediaPlayPause -> togglePlayback()
            Key.MediaPlay -> setPlaybackPlaying(true)
            Key.MediaPause -> setPlaybackPlaying(false)
            Key.MediaNext -> {
                if (playbackGesturesEnabled && nextEpisodeInfo?.hasAired == true &&
                    !nextEpisodeAutoPlaySearching && nextEpisodeAutoPlayCountdown == null &&
                    !partyBlocksControl()
                ) playNextEpisode()
            }
            Key.MediaRewind -> if (playbackGesturesEnabled) seekBy(-10_000L)
            Key.MediaFastForward -> if (playbackGesturesEnabled) seekBy(10_000L)
            else -> return@onPreviewKeyEvent false
        }
        true
    }
    Box(modifier = Modifier.fillMaxSize().then(remote)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(end = partyPanelInset)
                .clipToBounds()
                .onSizeChanged { layoutSize = it }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || playerControlsLocked) return@onKeyEvent false
                    when {
                        television && (event.key == Key.DirectionCenter || event.key == Key.Enter) -> togglePlayback()
                        television && (event.key == Key.DirectionUp || event.key == Key.DirectionDown) -> {
                            controlsVisible = true
                            tvScope.launch {
                                // The HUD buttons only exist after the next composition.
                                withFrameNanos { }
                                tvFocus.moveFocus(FocusDirection.Next)
                            }
                        }
                        event.key == Key.Spacebar -> togglePlayback()
                        event.key == Key.DirectionLeft && playbackGesturesEnabled -> seekBy(-10_000L)
                        event.key == Key.DirectionRight && playbackGesturesEnabled -> seekBy(10_000L)
                        event.key == Key.DirectionUp -> changeVolumeBy(PlayerKeyVolumeStep)
                        event.key == Key.DirectionDown -> changeVolumeBy(-PlayerKeyVolumeStep)
                        else -> return@onKeyEvent false
                    }
                    true
                }
                .focusRequester(keyFocusRequester)
                .focusable()
                .playerSurfaceTapGestures(
                    layoutSize = layoutSize,
                    playbackGesturesEnabled = playbackGesturesEnabled,
                    playerControlsLockedState = gestureCallbacks.playerControlsLocked,
                    onSurfaceTap = gestureCallbacks.onSurfaceTap,
                    onSurfaceDoubleTap = gestureCallbacks.onSurfaceDoubleTap,
                    activateHoldToSpeedState = gestureCallbacks.activateHoldToSpeed,
                    deactivateHoldToSpeedState = gestureCallbacks.deactivateHoldToSpeed,
                    revealLockedOverlayState = gestureCallbacks.revealLockedOverlay,
                )
                .playerSurfaceDragGestures(
                    gestureController = gestureController,
                    layoutSize = layoutSize,
                    playbackGesturesEnabled = playbackGesturesEnabled,
                    sideGestureSystemEdgeExclusionPx = sideGestureSystemEdgeExclusionPx,
                    horizontalSeekSystemEdgeExclusionPx = horizontalSeekSystemEdgeExclusionPx,
                    playerControlsLockedState = gestureCallbacks.playerControlsLocked,
                    touchGesturesEnabledState = gestureCallbacks.touchGesturesEnabled,
                    brightnessSwipeEnabledState = gestureCallbacks.brightnessSwipeEnabled,
                    volumeSwipeEnabledState = gestureCallbacks.volumeSwipeEnabled,
                    holdSpeedSwipeEnabledState = gestureCallbacks.holdSpeedSwipeEnabled,
                    updateHoldSpeedByDragState = gestureCallbacks.updateHoldSpeedByDrag,
                    isHoldToSpeedGestureActiveState = gestureCallbacks.isHoldToSpeedGestureActive,
                    currentPositionMsState = gestureCallbacks.currentPositionMs,
                    currentDurationMsState = gestureCallbacks.currentDurationMs,
                    deactivateHoldToSpeedState = gestureCallbacks.deactivateHoldToSpeed,
                    showHorizontalSeekPreviewState = gestureCallbacks.showHorizontalSeekPreview,
                    showBrightnessFeedbackState = gestureCallbacks.showBrightnessFeedback,
                    showVolumeFeedbackState = gestureCallbacks.showVolumeFeedback,
                    clearLiveGestureFeedbackState = gestureCallbacks.clearLiveGestureFeedback,
                    revealLockedOverlayState = gestureCallbacks.revealLockedOverlay,
                    commitHorizontalSeekState = gestureCallbacks.commitHorizontalSeek,
                ),
        ) {
            val playerSurfaceSourceUrl = if (isP2pPlaybackActive) p2pResolvedSourceUrl else activeSourceUrl
            val playbackKey = activePlaybackKey
            val initialPositionRequestKey = currentInitialPositionRequestKey()

            if (playerSurfaceSourceUrl != null) {
                key(playbackKey, stallRecoveryGeneration) {
                    val active = remember { mutableStateOf(true) }
                    DisposableEffect(Unit) {
                        onDispose { active.value = false }
                    }
                    PlatformPlayerSurface(
                        sourceUrl = playerSurfaceSourceUrl,
                        sourceAudioUrl = activeSourceAudioUrl,
                        sourceHeaders = activeSourceHeaders,
                        sourceResponseHeaders = activeSourceResponseHeaders,
                        externalSubtitles = externalSubtitles,
                        streamType = activeStreamType,
                        modifier = videoModifier,
                        playWhenReady = shouldPlay,
                        initialPositionMs = activeInitialPositionMs.takeIf { it > 0L },
                        initialPositionRequestKey = initialPositionRequestKey,
                        resizeMode = if (partyPanelInset > 0.dp) PlayerResizeMode.Fit else resizeMode,
                        playbackEngine = null,
                        onInitialPositionHandled = { key, handled ->
                            if (active.value && playbackKey == activePlaybackKey && key == currentInitialPositionRequestKey()) {
                                initialSeekApplied = handled
                            }
                        },
                        onControllerReady = { controller ->
                            if (active.value && playbackKey == activePlaybackKey) {
                                playerController = controller
                                playerControllerSourceUrl = activeSourceUrl
                            }
                        },
                        onSnapshot = { snapshot ->
                            if (!active.value || !updatePlaybackSnapshot(snapshot, playbackKey)) return@PlatformPlayerSurface
                            refreshAudioTracksIfChanged()
                            if (!snapshot.isLoading) initialLoadCompleted = true
                            if (snapshot.isEnded) {
                                shouldPlay = false
                                controlsVisible = !playerControlsLocked
                            }
                        },
                        onError = { message ->
                            if (!active.value || playbackKey != activePlaybackKey) return@PlatformPlayerSurface
                            if (handleCaliumPlaybackFailure(message)) {
                                return@PlatformPlayerSurface
                            }
                            if (message != null && tryRefreshExpiredLinkAfterError(message)) {
                                return@PlatformPlayerSurface
                            }
                            if (message != null && tryFallbackToNextSourceAfterError(message)) {
                                return@PlatformPlayerSurface
                            }
                            errorMessage = message
                            if (message != null) {
                                scrubbingPositionMs = null
                                controlsVisible = !playerControlsLocked
                                removeFailedStreamFromCache()
                            }
                        },
                    )
                }
            }

            AnimatedVisibility(
                visible = playerSettingsUiState.pauseOverlayEnabled && pausedOverlayVisible && !controlsVisible && !playerControlsLocked && fold == null,
                enter = fadeIn(animationSpec = tween(durationMillis = 220)),
                exit = fadeOut(animationSpec = tween(durationMillis = 180)),
            ) {
                PauseMetadataOverlay(
                    title = title,
                    logo = logo,
                    isEpisode = isEpisode,
                    seasonNumber = activeSeasonNumber,
                    episodeNumber = activeEpisodeNumber,
                    episodeTitle = activeEpisodeTitle,
                    pauseDescription = activePauseDescription ?: activeStreamSubtitle,
                    providerName = activeProviderName,
                    metrics = metrics,
                    horizontalSafeInsets = horizontalSafeInsets,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        RenderPlayerControls(
            displayedPositionMs = displayedPositionMs,
            isEpisode = isEpisode,
            folded = fold != null,
            modifier = hudModifier,
        )
        // Provider cards/modals are composed after the HUD so a later HUD sibling can never
        // paint over or intercept them. They are still padded above the measured HUD stack, so
        // both surfaces stay tappable at the same time.
        Box(modifier = playbackOverlayModifier) {
            RenderPlaybackOverlays(
                runtime = runtime,
                displayedPositionMs = displayedPositionMs,
                currentGestureFeedback = currentGestureFeedback,
                p2pInitialLoadingMessage = p2pInitialLoadingMessage,
                p2pInitialLoadingProgress = p2pInitialLoadingProgress,
                showP2pRebufferStats = showP2pRebufferStats,
                p2pRebufferMessage = p2pRebufferMessage,
                p2pRebufferProgress = p2pRebufferProgress,
                folded = fold != null,
            )
        }
    }
    Box(modifier = panelModifier) {
        RenderParty(
            runtime = runtime,
            panelWidth = partyPanelWidth,
            modal = !dockPartyPanel,
            panelVisible = showPartyPanel && !isInPip,
        )
        RenderPlayerModals(displayedPositionMs = displayedPositionMs)
    }
}

@Composable
private fun p2pConnectingPhaseLabel(phase: String): String = when (phase) {
    "add_magnet" -> org.jetbrains.compose.resources.stringResource(
        nuvio.composeapp.generated.resources.Res.string.player_torrent_fetching_metadata,
    )
    "prepare_stream", "attach_route" -> org.jetbrains.compose.resources.stringResource(
        nuvio.composeapp.generated.resources.Res.string.player_torrent_preparing_stream,
    )
    else -> org.jetbrains.compose.resources.stringResource(
        nuvio.composeapp.generated.resources.Res.string.player_torrent_starting_engine,
    )
}

private val PlayerScreenRuntime.activeAddonLogo: String?
    get() = addonsUiState.addons.firstNotNullOfOrNull { addon ->
        addon.manifest?.takeIf { addon.streamAddonInstanceId(it.id) == activeProviderAddonId }?.logoUrl
    }

private fun PlayerScreenRuntime.currentInitialPositionRequestKey(): String? {
    val positionMs = activeInitialPositionMs.takeIf { it > 0L } ?: return null
    return "$activePlaybackIdentity:${activeVideoId.orEmpty()}:$positionMs"
}

@Composable
private fun PlayerScreenRuntime.RenderPlayerControls(
    displayedPositionMs: Long,
    isEpisode: Boolean,
    folded: Boolean,
    modifier: Modifier,
) {
    val isInPip = rememberIsInPictureInPicture()
    val partyState by PartyRepository.state.collectAsStateWithLifecycle()
    val partyActive = partyState.party != null
    // Calium creates its own rooms through the shell seam; the hosted Nuvio party surface must
    // not be reachable from a Calium playback. The same header button is reused, so the HUD
    // gains no new control and keeps its existing layout and motion.
    val hostedPartyAvailable = PartyRepository.available.collectAsStateWithLifecycle().value
    val caliumRoomSource = if (CaliumShellPolicy.caliumSessionEnabled && !caliumRoomActionInFlight) {
        caliumRoomCreateSource()
    } else {
        null
    }
    val playerBadges = rememberPlayerBadges()
    LaunchedEffect(folded, isInPip) {
        if (folded) {
            controlsVisible = true
            showParentalGuide = false
            // The fold HUD has its own layout and does not host the banner; spend it instead of
            // leaving it queued for a later flat-window composition.
            showFillerBanner = false
        }
        // The HUD cannot animate the banner in a picture-in-picture window; drop it rather than
        // replaying it when the player comes back to the foreground.
        if (isInPip) showFillerBanner = false
    }
    val caliumPlayback = isCaliumPlayback()
    val qualityStreams = if (caliumPlayback) caliumStreams() else emptyList()
    val qualityOptions = qualityStreams.qualityOptionsFor(activeSourceUrl, activeStream?.caliumAudioGroupKey())
    var showQualityMenu by remember(activeVideoId, activeSourceUrl) { mutableStateOf(false) }
    val clipTarget = CaliumContentIds.resolvePlayback(activeVideoId, parentMetaId, activeSeasonNumber, activeEpisodeNumber)
        ?.takeIf { CaliumAccountRuntime.components?.auth?.currentUser() != null }
    var clipRange by remember(activeVideoId) { mutableStateOf<PlayerClipRange?>(null) }
    var savedClipId by remember(activeVideoId) { mutableStateOf<String?>(null) }
    val openClip: (() -> Unit)? = if (clipTarget != null && playbackSnapshot.durationMs >= 100L && !playbackSnapshot.isLoading) {
        {
            val duration = playbackSnapshot.durationMs
            val end = displayedPositionMs.coerceIn(minOf(15_000L, duration), duration)
            clipRange = PlayerClipRange(duration, maxOf(0L, end - 15_000L), end)
        }
    } else null
    val seekSource = remember(activeSourceUrl, activeSourceHeaders, activeSourceResponseHeaders, activeStreamType, p2pResolvedSourceUrl) {
        PlayerSeekPreviewSource(
            url = p2pResolvedSourceUrl ?: activeSourceUrl,
            headers = activeSourceHeaders,
            responseHeaders = activeSourceResponseHeaders,
            streamType = activeStreamType,
        )
    }
    LaunchedEffect(savedClipId) {
        if (savedClipId != null) {
            delay(3200)
            savedClipId = null
        }
    }
    AnimatedVisibility(
        visible = (controlsVisible || folded || showParentalGuide || showFillerBanner) &&
            !playerControlsLocked && !isInPip && !(folded && isPanelOpen),
        enter = fadeIn(),
        exit = fadeOut(),
        // Fill the HUD host explicitly: the animated wrapper must not wrap the controls to the
        // measured video surface.
        modifier = Modifier.fillMaxSize(),
    ) {
        CompositionLocalProvider(
            LocalCreatePlayerClip provides openClip,
            LocalCaliumQualityMenu provides caliumPlayback,
            LocalPlayerSeekPreview provides seekSource,
        ) {
            PlayerControlsShell(
                title = title,
                streamTitle = activeStreamTitle,
                providerName = activeProviderName,
                seasonNumber = activeSeasonNumber,
                episodeNumber = activeEpisodeNumber,
                episodeTitle = activeEpisodeTitle,
                playbackSnapshot = playbackSnapshot,
                displayedPositionMs = displayedPositionMs,
                metrics = metrics,
                resizeMode = resizeMode,
                isLocked = playerControlsLocked,
                useLegacyLayout = playerSettingsUiState.useLegacyPlayerLayout,
                showRemainingTime = showRemainingTime,
                onRuntimeClick = { showRemainingTime = !showRemainingTime },
                releaseInfo = metaUiState.meta?.takeIf { it.id == parentMetaId }?.releaseInfo,
                badges = playerBadges,
                hideDetails = activeSkipInterval != null && !skipIntervalDismissed,
                onNextEpisodeClick = if (nextEpisodeInfo?.hasAired == true && !nextEpisodeAutoPlaySearching && nextEpisodeAutoPlayCountdown == null) {
                    {
                        if (!partyBlocksControl()) playNextEpisode()
                    }
                } else null,
                onInteraction = { controlsActivityTick += 1 },
                showPlaybackControls = controlsVisible,
                onLockToggle = {
                    if (playerControlsLocked) unlockPlayerControls() else lockPlayerControls()
                },
                onBack = {
                    flushWatchProgress()
                    args.onBack()
                },
                onPartyClick = when {
                    caliumRoomSource != null -> {
                        { openCaliumRoomFromPlayback() }
                    }
                    CaliumShellPolicy.caliumSessionEnabled -> null
                    hostedPartyAvailable -> {
                        { openPartyPanel() }
                    }
                    else -> null
                },
                partyActive = partyActive,
                onTogglePlayback = { togglePlayback() },
                onSeekBack = { seekBy(-10_000L) },
                onSeekForward = { seekBy(10_000L) },
                onResizeModeClick = { cycleResizeMode() },
                onSpeedClick = { cyclePlaybackSpeed() },
                onSubtitleClick = {
                    refreshTracks()
                    showSubtitleModal = true
                },
                onAudioClick = {
                    refreshTracks()
                    if (isCaliumPlayback()) {
                        scope.launch { refreshProvidedSourceStreams() }
                    }
                    showAudioModal = true
                },
                onVideoSettingsClick = if (isIos) {
                    {
                        showVideoSettingsModal = true
                        controlsVisible = true
                    }
                } else {
                    null
                },
                onSourcesClick = when {
                    caliumPlayback && qualityOptions.isNotEmpty() -> ({ showQualityMenu = true })
                    !caliumPlayback && activeVideoId != null -> ({ openSourcesPanel() })
                    else -> null
                },
                onEpisodesClick = if (isSeries) { { openEpisodesPanel() } } else null,
                chapters = chapters,
                onChaptersClick = if (chapters.isNotEmpty()) { { openChaptersPanel() } } else null,
                onOpenInExternalPlayer = args.onOpenInExternalPlayer
                    ?.takeUnless { ServerStreams.isServerSourceId(activeProviderAddonId) }
                    // A room owns this playback: leaving the in-app player would drop it out of sync.
                    ?.takeIf { args.roomSession == null }
                    ?.let { openExternal ->
                    {
                        val loadedSubtitles = addonSubtitles
                            .takeIf { it.isNotEmpty() }
                            ?.map { sub ->
                                SubtitleInput(
                                    url = sub.url,
                                    name = buildString {
                                        if (!sub.addonName.isNullOrBlank()) append("[${sub.addonName}] ")
                                        append(sub.display)
                                    },
                                    lang = sub.language,
                                )
                            }
                        PlayerStreamsRepository.pauseSearchForPlayback()
                        openExternal(
                            ExternalPlayerPlaybackRequest(
                                sourceUrl = activeSourceUrl,
                                title = title,
                                streamTitle = activeStreamTitle,
                                sourceHeaders = activeSourceHeaders,
                                resumePositionMs = playbackSnapshot.positionMs,
                                durationMs = playbackSnapshot.durationMs.takeIf { it > 0L },
                                playbackSession = playbackSession,
                                subtitles = loadedSubtitles,
                                season = activeSeasonNumber,
                                episode = activeEpisodeNumber,
                                episodeTitle = activeEpisodeTitle,
                            ),
                        )
                    }
                },
                onSubmitIntroClick = if (
                    isSeries &&
                    playerSettingsUiState.introSubmitEnabled &&
                    playerSettingsUiState.introDbApiKey.isNotBlank()
                ) {
                    { showSubmitIntroModal = true }
                } else {
                    null
                },
                onSwitchEngineClick = null,
                onStreamInfoClick = { openStreamInfo() },
                parentalWarnings = parentalWarnings,
                showParentalGuide = showParentalGuide,
                onParentalGuideAnimationComplete = { showParentalGuide = false },
                onScrubChange = { positionMs ->
                    if (canControlPlayback) {
                        isScrubbingTimeline = true
                        scrubbingPositionMs = positionMs
                    }
                },
                onScrubFinished = { positionMs ->
                    if (roomBlocksControl()) {
                        isScrubbingTimeline = false
                        scrubbingPositionMs = null
                        return@PlayerControlsShell
                    }
                    val targetMs = if (isPartyControlLocked) ownSeekTarget(positionMs) else positionMs
                    if (targetMs == null) {
                        isScrubbingTimeline = false
                        scrubbingPositionMs = null
                    } else {
                        finishTimelineScrub(targetMs)
                        playerController?.seekTo(targetMs)
                        scheduleProgressSyncAfterSeek()
                        publishPartyPlayback(positionMs = targetMs)
                        notifyRoomLocalSeeked(targetMs)
                    }
                },
                horizontalSafeInsets = horizontalSafeInsets,
                showFillerBanner = showFillerBanner,
                onFillerBannerFinished = { showFillerBanner = false },
                modifier = modifier,
                foldLayout = folded,
                gestureController = gestureController,
                onWake = {
                    controlsVisible = true
                    controlsActivityTick += 1
                },
                onOverlayAnchorChanged = { anchorHeight ->
                    hudTimelineAnchorHeight = anchorHeight
                },
            )
        }
    }
    AnimatedVisibility(
        visible = folded && playerControlsLocked && !isInPip,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        FoldLockedControls(
            onUnlock = { unlockPlayerControls() },
            modifier = modifier,
        )
    }
    if (showQualityMenu && !isInPip && qualityOptions.isNotEmpty()) {
        CaliumQualityMenu(qualityOptions, activeSourceUrl, onClose = { showQualityMenu = false }) { variant ->
            showQualityMenu = false
            val stream = qualityStreams.firstOrNull { it.playableDirectUrl == variant.url }
            if (stream != null && variant.url != activeSourceUrl && !roomBlocksControl() && !partyBlocksControl()) {
                markCaliumSelectionAsUserChosen()
                switchToSource(stream)
            }
        }
    }
    val range = clipRange
    if (range != null && clipTarget != null && !isInPip) {
        PlayerClipEditor(clipTarget, range, onDismiss = { clipRange = null }) { clip ->
            clipRange = null
            savedClipId = clip.id
        }
    }
    if (savedClipId != null && !isInPip) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.TopCenter) {
            Snackbar { Text(stringResource(Res.string.calium_clip_saved)) }
        }
    }
}

@Composable
private fun BoxScope.RenderPlaybackOverlays(
    runtime: PlayerScreenRuntime,
    displayedPositionMs: Long,
    currentGestureFeedback: GestureFeedbackState?,
    p2pInitialLoadingMessage: String?,
    p2pInitialLoadingProgress: Float?,
    showP2pRebufferStats: Boolean,
    p2pRebufferMessage: String?,
    p2pRebufferProgress: Float?,
    folded: Boolean,
) {
    runtime.run {
        PlayerPlaybackOverlays(
            playerControlsLocked = playerControlsLocked,
            useLegacyLayout = playerSettingsUiState.useLegacyPlayerLayout,
            lockedOverlayVisible = lockedOverlayVisible && !folded,
            showRemainingTime = showRemainingTime,
            playbackSnapshot = playbackSnapshot,
        displayedPositionMs = displayedPositionMs,
        metrics = metrics,
        horizontalSafeInsets = horizontalSafeInsets,
        onUnlock = { unlockPlayerControls() },
        showOpeningOverlay = playerSettingsUiState.showLoadingOverlay && !initialLoadCompleted && errorMessage == null,
        backdropArtwork = background ?: poster,
        logo = logo,
        title = title,
        onBackWithProgress = {
            flushWatchProgress()
            args.onBack()
        },
        openingLoadingMessage = if (playerSettingsUiState.showPlayerLoadingStatus) {
            p2pInitialLoadingMessage ?: playerLoadingStatusMessage(
                showStatus = true,
                controllerReady = playerController != null,
                snapshot = playbackSnapshot,
            )
        } else null,
        p2pInitialLoadingProgress = p2pInitialLoadingProgress,
        showP2pRebufferStats = showP2pRebufferStats,
        p2pRebufferMessage = p2pRebufferMessage,
        p2pRebufferProgress = p2pRebufferProgress,
        currentGestureFeedback = currentGestureFeedback,
        renderedGestureFeedback = renderedGestureFeedback,
        initialLoadCompleted = initialLoadCompleted,
        pausedOverlayVisible = pausedOverlayVisible,
        activeSkipInterval = activeSkipInterval,
        skipsToPostCredits = activeSkipInterval?.internalSkipAction(skipIntervals, playbackSnapshot.durationMs)?.skipsToPostCredits == true,
        skipIntervalDismissed = skipIntervalDismissed,
        controlsVisible = controlsVisible,
        onSkipInterval = { interval ->
            if (roomBlocksControl()) return@PlayerPlaybackOverlays
            interval.internalSkipAction(skipIntervals, playbackSnapshot.durationMs)?.let { action ->
                val durationMs = playbackSnapshot.durationMs
                val requestedMs = if (durationMs > 0L) action.targetMs.coerceAtMost(durationMs - 1) else action.targetMs
                val seekMs = if (isPartyControlLocked) ownSeekTarget(requestedMs) else requestedMs
                if (seekMs != null) {
                    playerController?.seekTo(seekMs)
                    scheduleProgressSyncAfterSeek()
                    publishPartyPlayback(positionMs = seekMs)
                    skipIntervalDismissed = true
                }
            }
        },
        onDismissSkipInterval = { skipIntervalDismissed = true },
        sliderEdgeInsets = sliderEdgeInsets,
        overlayBottomPadding = overlayBottomPadding,
        isSeries = isSeries,
        nextEpisodeInfo = nextEpisodeInfo,
        showNextEpisodeCard = showNextEpisodeCard,
        nextEpisodeAutoPlaySearching = nextEpisodeAutoPlaySearching,
        nextEpisodeAutoPlaySourceName = nextEpisodeAutoPlaySourceName,
        nextEpisodeAutoPlayCountdown = nextEpisodeAutoPlayCountdown,
        blurUnwatchedEpisodes = metaScreenSettingsUiState.blurUnwatchedEpisodes,
        onPlayNextEpisode = {
            if (!partyBlocksControl()) playNextEpisode()
        },
        onPlayFillerOnce = {
            if (!partyBlocksControl()) playNextEpisode(playFillerOnce = true)
        },
        onDismissNextEpisode = {
            cancelNextEpisodeAutoPlay()
            nextEpisodeCardDismissed = true
            showNextEpisodeCard = false
        },
        introSong = introSong.takeIf { isPlayerNetworkAvailable },
        introSongTiming = sourceTimingForActiveItem(),
        introSongDismissed = introSongDismissed,
        onDismissIntroSong = { introSongDismissed = true },
        onOpenIntroSongLink = args.onOpenExternalUrl,
        errorMessage = errorMessage,
            onRetryError = if (canRetryCaliumPlayback()) {
                { retryCaliumPlayback() }
            } else {
                null
            },
            onDismissError = {
                flushWatchProgress()
                args.onBack()
            },
        )
    }
}

@Composable
private fun PlayerScreenRuntime.RenderPlayerModals(displayedPositionMs: Long) {
    PlayerChaptersPanel(
        visible = showChaptersPanel && chapters.isNotEmpty(),
        chapters = chapters,
        positionMs = displayedPositionMs,
        durationMs = playbackSnapshot.durationMs,
        onChapterSelected = { selectChapter(it) },
        onDismiss = {
            showChaptersPanel = false
            controlsVisible = true
        },
    )
    val caliumAudio = caliumAudioSelection()
    PlayerScreenModalHosts(
        pendingP2pSwitch = pendingP2pSwitch,
        onPendingP2pSwitchChanged = { pendingP2pSwitch = it },
        onP2pEpisodeStreamSelected = { stream, episode, isAutoPlay ->
            switchToP2pEpisodeStream(stream, episode, isAutoPlay)
        },
        onP2pSourceStreamSelected = { stream -> switchToP2pSourceStream(stream) },
        onNextEpisodeAutoPlaySearchingChanged = { nextEpisodeAutoPlaySearching = it },
        onNextEpisodeAutoPlayCountdownChanged = { nextEpisodeAutoPlayCountdown = it },
        onNextEpisodeAutoPlaySourceNameChanged = { nextEpisodeAutoPlaySourceName = it },
        showAudioModal = showAudioModal,
        audioTracks = caliumAudio?.tracks ?: serverAudioTracks.ifEmpty { audioTracks },
        selectedAudioIndex = caliumAudio?.selectedIndex
            ?: serverAudioTracks.firstOrNull { it.isSelected }?.index
            ?: selectedAudioIndex,
        onAudioTrackSelected = { index ->
            if (caliumAudio != null) {
                switchCaliumAudioGroup(index)
            } else if (serverAudioTracks.isNotEmpty()) {
                selectServerAudioTrack(index)
            } else {
                selectedAudioIndex = index
                persistAudioPreference(audioTracks.firstOrNull { it.index == index })
                playerController?.selectAudioTrack(index)
            }
            scope.launch {
                kotlinx.coroutines.delay(200)
                showAudioModal = false
            }
        },
        onAudioModalDismissed = { showAudioModal = false },
        showAudioDelay = playerController?.supportsAudioDelay == true,
        supportsAssStyleCustomization = playerController?.supportsAssStyleCustomization == true,
        audioDelayMs = audioDelayMs,
        onAudioDelayChanged = { delayMs -> setAudioDelay(delayMs) },
        showAudioAmplification = playerController?.supportsAudioAmplification == true,
        audioAmplificationDb = audioAmplificationDb,
        keepAudioAmplification = playerSettingsUiState.persistAudioAmplification,
        onAudioAmplificationChanged = { db -> setAudioAmplification(db) },
        onKeepAudioAmplificationChanged = { keep -> setKeepAudioAmplification(keep) },
        showCenterMix = centerMixAvailable,
        centerMixLevelDb = centerMixLevelDb,
        onCenterMixLevelChanged = { db -> setCenterMixLevel(db) },
        showSubtitleModal = showSubtitleModal,
        subtitleTracks = serverSubtitleTracks.ifEmpty { subtitleTracks },
        selectedSubtitleIndex = if (serverSubtitleTracks.isEmpty()) {
            selectedSubtitleIndex
        } else {
            serverSubtitleTracks.firstOrNull { it.isSelected }?.index ?: -1
        },
        addonSubtitles = visibleAddonSubtitles,
        selectedAddonSubtitleId = selectedAddonSubtitleId,
        isLoadingAddonSubtitles = isLoadingAddonSubtitles,
        subtitleStyle = subtitleStyleForControls,
        subtitleDelayMs = subtitleDelayMs,
        selectedAddonSubtitle = selectedAddonSubtitle,
        subtitleAutoSyncState = subtitleAutoSyncState,
        onBuiltInSubtitleTrackSelected = { index ->
            if (serverSubtitleTracks.isNotEmpty() && index >= 0) {
                selectServerSubtitleTrack(index)
            } else {
                val wasCustom = useCustomSubtitles
                isUserExplicitSubtitleSelection = true
                preferredSubtitleSelectionApplied = true
                selectedSubtitleIndex = index
                selectedAddonSubtitleId = null
                useCustomSubtitles = false
                persistInternalSubtitlePreference(subtitleTracks.firstOrNull { it.index == index })
                if (wasCustom) {
                    playerController?.clearExternalSubtitleAndSelect(index)
                } else {
                    playerController?.selectSubtitleTrack(index)
                }
                if (hasBurnedInServerSubtitle) clearServerSubtitleTrack()
            }
        },
        onAddonSubtitleSelected = { addon ->
            isUserExplicitSubtitleSelection = true
            selectedAddonSubtitleId = addon.selectionKey
            selectedSubtitleIndex = -1
            useCustomSubtitles = true
            preferredSubtitleSelectionApplied = true
            persistAddonSubtitlePreference(addon)
            attachSelectedAddonSubtitleWithAutoSync(addon.url) // AutoSync hook
            if (hasBurnedInServerSubtitle) clearServerSubtitleTrack()
        },
        onFetchAddonSubtitles = { fetchAddonSubtitlesForActiveItem() },
        onSubtitleStyleChanged = { style ->
            if (isAssSubtitleStyleActive) {
                PlayerSettingsRepository.setAssSubtitleStyle(style)
            } else {
                PlayerSettingsRepository.setSubtitleStyle(style)
            }
        },
        subtitleFontSizeDisplaySp = subtitleFontSizeForControls,
        onSubtitleStyleReset = {
            if (isAssSubtitleStyleActive) {
                PlayerSettingsRepository.resetAssSubtitleStyle()
            } else {
                PlayerSettingsRepository.resetSubtitleAppearance()
            }
        },
        onSubtitleDelayChanged = { delayMs -> setSubtitleDelay(delayMs) },
        onSubtitleDelayReset = { setSubtitleDelay(0) },
        onAutoSyncCapture = { captureSubtitleAutoSyncTime() },
        onAutoSyncCueSelected = { cue -> applySubtitleAutoSyncCue(cue) },
        onAutoSyncReload = { loadSubtitleAutoSyncCues(force = true) },
        onSubtitleModalDismissed = { showSubtitleModal = false },
        showVideoSettingsModal = showVideoSettingsModal,
        playerSettings = playerSettingsUiState,
        onVideoSettingsChanged = {
            playerController?.configureIosVideoOutput(PlayerSettingsRepository.uiState.value)
        },
        onVideoSettingsModalDismissed = { showVideoSettingsModal = false },
        showSourcesPanel = showSourcesPanel,
        sourceStreamsState = providedSourceUiState() ?: sourceStreamsState,
        contentTitle = title,
        activeEpisodeTitle = activeEpisodeTitle,
        currentStream = PlayerCurrentStream(
            url = activeSourceUrl,
            name = activeStreamTitle,
            description = activeStreamSubtitle,
            addonId = activeProviderAddonId,
            infoHash = activeStream?.p2pInfoHash ?: activeTorrentInfoHash,
            fileIdx = activeStream?.p2pFileIdx ?: activeTorrentFileIdx,
            filename = activeSourceFilename,
        ),
        onSourceFilterSelected = { filter ->
            if (!(isCaliumPlayback() && PlayerSourceStreamsProvider.isInstalled)) {
                PlayerStreamsRepository.selectSourceFilter(filter)
            }
        },
        onSourceStreamSelected = { stream ->
            markCaliumSelectionAsUserChosen()
            switchToSource(stream)
        },
        onReloadSources = {
            if (isCaliumPlayback() && PlayerSourceStreamsProvider.isInstalled) {
                scope.launch { refreshProvidedSourceStreams(force = true) }
            } else {
                val vid = activeVideoId
                if (vid != null) {
                    PlayerStreamsRepository.loadSources(
                        type = contentType ?: parentMetaType,
                        videoId = vid,
                        season = activeSeasonNumber,
                        episode = activeEpisodeNumber,
                        forceRefresh = true,
                    )
                }
            }
        },
        onSourcesPanelDismissed = {
            showSourcesPanel = false
            PlayerStreamsRepository.stopSourcesLoading()
            controlsVisible = true
        },
        isSeries = isSeries,
        showEpisodesPanel = showEpisodesPanel,
        allEpisodes = playerMetaVideos,
        parentMetaType = parentMetaType,
        parentMetaId = parentMetaId,
        activeSeasonNumber = activeSeasonNumber,
        activeEpisodeNumber = activeEpisodeNumber,
        watchProgressByVideoId = watchProgressUiState.byVideoIdForContent(parentMetaId),
        watchedKeys = watchedUiState.watchedKeys,
        blurUnwatchedEpisodes = metaScreenSettingsUiState.blurUnwatchedEpisodes,
        episodeStreamsPanelState = episodeStreamsPanelState,
        episodeStreamsRepoState = providedEpisodeSourceUiState() ?: episodeStreamsRepoState,
        onEpisodeSelectedForDownload = { episode ->
            if (roomBlocksControl()) {
                true
            } else {
                selectDownloadedEpisodeForPlayback(
                    parentMetaId = parentMetaId,
                    episode = episode,
                    settings = playerSettingsUiState,
                    currentAudioLabel = caliumPlayingAudioLabel(),
                    currentQualityLabel = caliumPlayingQualityLabel(),
                    onDownloadedEpisodeSelected = { item, video -> switchToDownloadedEpisode(item, video) },
                )
            }
        },
        onEpisodeStreamsRequested = { episode ->
            episodeStreamsPanelState = EpisodeStreamsPanelState(showStreams = true, selectedEpisode = episode)
            if (!requestProvidedEpisodeSources(episode)) {
                PlayerStreamsRepository.loadEpisodeStreams(
                    type = contentType ?: parentMetaType,
                    videoId = episode.id,
                    season = episode.season,
                    episode = episode.episode,
                )
            }
        },
        onEpisodeStreamFilterSelected = { filter ->
            if (!(isCaliumPlayback() && PlayerSourceStreamsProvider.isInstalled)) {
                PlayerStreamsRepository.selectEpisodeStreamsFilter(filter)
            }
        },
        onEpisodeStreamSelected = { stream, episode ->
            if (!roomBlocksControl()) {
                markCaliumSelectionAsUserChosen()
                switchToEpisodeStream(stream, episode)
            }
        },
        onBackToEpisodes = {
            episodeStreamsPanelState = EpisodeStreamsPanelState()
            clearProvidedEpisodeSourceState()
            PlayerStreamsRepository.clearEpisodeStreams()
        },
        onReloadEpisodeStreams = {
            val episode = episodeStreamsPanelState.selectedEpisode
            if (episode != null) {
                if (!requestProvidedEpisodeSources(episode)) {
                    PlayerStreamsRepository.loadEpisodeStreams(
                        type = contentType ?: parentMetaType,
                        videoId = episode.id,
                        season = episode.season,
                        episode = episode.episode,
                        forceRefresh = true,
                    )
                }
            }
        },
        onEpisodesPanelDismissed = {
            showEpisodesPanel = false
            episodeStreamsPanelState = EpisodeStreamsPanelState()
            clearProvidedEpisodeSourceState()
            PlayerStreamsRepository.clearEpisodeStreams()
            controlsVisible = true
        },
        showSubmitIntroModal = showSubmitIntroModal,
        activeVideoId = activeVideoId,
        metaUiState = metaUiState,
        displayedPositionMs = displayedPositionMs,
        submitIntroSegmentType = submitIntroSegmentType,
        onSubmitIntroSegmentTypeChanged = { submitIntroSegmentType = it },
        submitIntroStartTimeStr = submitIntroStartTimeStr,
        onSubmitIntroStartTimeChanged = { submitIntroStartTimeStr = it },
        submitIntroEndTimeStr = submitIntroEndTimeStr,
        onSubmitIntroEndTimeChanged = { submitIntroEndTimeStr = it },
        onSubmitIntroDismissed = { showSubmitIntroModal = false },
        onSubmitIntroSuccess = {
            submitIntroStartTimeStr = "00:00"
            submitIntroEndTimeStr = "00:00"
            submitIntroSegmentType = "intro"
            showSubmitIntroModal = false
        },
    )
    StreamInfoOverlay(
        visible = showStreamInfo,
        addonName = activeProviderName,
        addonLogo = activeAddonLogo,
        streamName = activeStreamTitle,
        streamDescription = activeStreamSubtitle,
        playbackEngine = playerController?.playbackEngine,
        serverPlayback = serverPlaybackSummary(),
        mediaInfo = streamMediaInfo,
        audioTrack = audioTracks.firstOrNull { it.index == selectedAudioIndex },
        subtitleTrack = subtitleTracks.firstOrNull { it.index == selectedSubtitleIndex }.takeIf { !useCustomSubtitles },
        addonSubtitle = selectedAddonSubtitle.takeIf { useCustomSubtitles },
        onDismiss = { showStreamInfo = false },
    )
}
