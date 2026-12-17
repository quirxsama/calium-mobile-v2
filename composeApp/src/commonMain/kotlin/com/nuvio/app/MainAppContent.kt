package com.nuvio.app

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import com.nuvio.app.core.ui.LocalPosterClickAnchor
import com.nuvio.app.core.ui.LocalVerticalBarPadding
import com.nuvio.app.core.ui.collectMappedAsState
import com.nuvio.app.navigation.PosterNavigationState
import com.nuvio.app.navigation.posterNavigationEntry
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.auth.DeviceSessionRegistration
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.deeplink.AppDeepLink
import com.nuvio.app.core.deeplink.AppDeepLinkRepository
import com.nuvio.app.core.format.formatReleaseDateForDisplay
import com.nuvio.app.core.network.NetworkCondition
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.sync.AppForegroundMonitor
import com.nuvio.app.core.sync.AppVisibility
import com.nuvio.app.core.sync.ProfileSettingsSync
import com.nuvio.app.core.sync.SyncManager
import com.nuvio.app.core.ui.DisintegrationRequestController
import com.nuvio.app.core.ui.NativeTabBridge
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioContinueWatchingActionSheet
import com.nuvio.app.core.ui.NuvioFloatingPrompt
import com.nuvio.app.core.ui.NuvioPosterZoomActionOverlay
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.NuvioToastHost
import com.nuvio.app.core.ui.PosterZoomAnchor
import com.nuvio.app.core.ui.PosterZoomAnchorHolder
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.core.ui.PosterZoomOverlayExitAnimation
import com.nuvio.app.core.ui.TrackingListPickerDialog
import com.nuvio.app.core.ui.isLiquidGlassNativeTabBarSupported
import com.nuvio.app.core.ui.localizedContinueWatchingSubtitle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.platformExitApp
import com.nuvio.app.core.calium.CaliumMediaUrlResolver
import com.nuvio.app.core.calium.CaliumRuntimeHolder
import com.nuvio.app.features.addons.AddAddonResult
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.isWaitingForFirstEnabledManifest
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import com.nuvio.app.features.caliumaccount.CaliumListsDialog
import com.nuvio.app.features.caliumaccount.CaliumSessionStatus
import com.nuvio.app.features.caliumcalendar.CaliumCalendarScreen
import com.nuvio.app.features.caliumcontent.CaliumContentIds
import com.nuvio.app.features.caliumcontent.CaliumContentProvider
import com.nuvio.app.features.caliumsocial.CaliumPublicListScreen
import com.nuvio.app.features.caliumsocial.CaliumPublicProfileScreen
import com.nuvio.app.features.caliumsocial.CaliumRoomDetail
import com.nuvio.app.features.caliumsocial.CaliumRoomEvent
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.cloud.CloudLibraryContentType
import com.nuvio.app.features.cloud.CloudLibraryFile
import com.nuvio.app.features.cloud.CloudLibraryItem
import com.nuvio.app.features.cloud.CloudLibraryPlaybackResult
import com.nuvio.app.features.cloud.CloudLibraryPlaybackTargetLookupResult
import com.nuvio.app.features.cloud.CloudLibraryRepository
import com.nuvio.app.features.cloud.cloudLibraryDisplayArtworkUrl
import com.nuvio.app.features.cloud.playbackVideoId
import com.nuvio.app.features.cloud.providerPosterUrl
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionSyncService
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.MetaScreenSettingsRepository
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadSubtitles
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.home.buildAddonCatalogRefreshSignature
import com.nuvio.app.features.home.opensDetails
import com.nuvio.app.features.home.components.shouldBlurContinueWatchingArtwork
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibrarySection
import com.nuvio.app.features.library.rememberLibrarySectionTitleResolver
import com.nuvio.app.features.library.LibrarySortOption
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.library.PendingTrackingMembershipRemoval
import com.nuvio.app.features.library.TrackingMembershipRemovalConfirmationHost
import com.nuvio.app.features.library.executeTrackingMembershipOperation
import com.nuvio.app.features.library.librarySectionItemKey
import com.nuvio.app.features.library.showTrackingMembershipRewriteFeedback
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.library.toMetaPreview
import com.nuvio.app.features.membership.MemberAccessRepository
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.party.CaliumRoomScreen
import com.nuvio.app.features.party.CaliumSocialScreen
import com.nuvio.app.features.party.PartyEvent
import com.nuvio.app.features.party.PartyMedia
import com.nuvio.app.features.party.PartyRepository
import com.nuvio.app.features.party.PartyScreen
import com.nuvio.app.features.party.PartySync
import com.nuvio.app.features.player.ExternalPlayerIntentResult
import com.nuvio.app.features.player.externalPlaybackSession
import com.nuvio.app.features.player.findAutomaticDownloadRendition
import com.nuvio.app.features.player.infusePlaybackCallbacks
import com.nuvio.app.features.player.recordExternalPlaybackProgress
import com.nuvio.app.features.player.ExternalPlayerPlatform
import com.nuvio.app.features.player.PlayerLaunch
import com.nuvio.app.features.player.PlayerLaunchStore
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.SubtitleLanguageOption
import com.nuvio.app.features.player.prepareExternalPlayerLaunch
import com.nuvio.app.features.player.LockPlayerToLandscape
import com.nuvio.app.features.player.HidePlayerSystemBars
import com.nuvio.app.features.player.keepsPlaybackLandscape
import com.nuvio.app.features.player.rememberExternalPlayerLauncher
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.AccountSettingsScreen
import com.nuvio.app.features.settings.AddonsSettingsScreen
import com.nuvio.app.features.settings.ContinueWatchingSettingsScreen
import com.nuvio.app.features.settings.HomescreenSettingsScreen
import com.nuvio.app.features.settings.LicensesAttributionsSettingsScreen
import com.nuvio.app.features.settings.MetaScreenSettingsScreen
import com.nuvio.app.features.settings.PluginsSettingsScreen
import com.nuvio.app.features.settings.SupportersContributorsSettingsScreen
import com.nuvio.app.features.caliumcontent.caliumDetailLanguage
import com.nuvio.app.features.settings.ThemeSettingsRepository
import com.nuvio.app.features.streams.BingeGroupCacheRepository
import com.nuvio.app.features.streams.StreamAutoPlayPolicy
import com.nuvio.app.features.streams.StreamLaunch
import com.nuvio.app.features.streams.PlaybackAvailability
import com.nuvio.app.features.streams.rememberPlaybackAvailability
import com.nuvio.app.features.streams.StreamLaunchStore
import com.nuvio.app.features.streams.StreamsRepository
import com.nuvio.app.features.tracking.TrackingLibraryTab
import com.nuvio.app.features.tracking.TrackingMembershipApplyResult
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.toggleTrackingLibraryMembership
import com.nuvio.app.features.downloads.SmartDownloads
import com.nuvio.app.features.updater.AppUpdaterHost
import com.nuvio.app.features.updater.AppUpdaterPlatform
import com.nuvio.app.features.updater.rememberAppUpdaterController
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watching.application.WatchingActions
import com.nuvio.app.features.watching.application.WatchingState
import com.nuvio.app.features.watching.application.canMarkWatched
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.ResumePromptRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressSourceCoordinator
import com.nuvio.app.features.watchprogress.continueWatchingItemKey
import com.nuvio.app.features.watchprogress.nextUpDismissKey
import com.nuvio.app.features.watchprogress.toContinueWatchingItem
import com.nuvio.app.navigation.*
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import com.nuvio.app.features.servers.ServerRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun MainAppContent(
    initialTab: AppScreenTab = AppScreenTab.Home,
    initialRoute: AppRoute = TabsRoute,
    useNativeNavigation: Boolean = false,
    useNativeTabBar: Boolean = false,
    useTabletFloatingTabBar: Boolean = false,
    ownsAppRuntime: Boolean = true,
    showLaunchOverlay: Boolean = true,
    onNavigate: ((AppRoute, launchSingleTop: Boolean) -> Unit)? = null,
    onGoBack: (() -> Unit)? = null,
    onReplace: ((AppRoute) -> Unit)? = null,
    onActivate: ((AppScreenTab) -> Unit)? = null,
    onTabTitles: ((home: String, search: String, library: String, social: String, profile: String, switchProfile: String, addProfile: String) -> Unit)? = null,
    appGateController: AppGateController? = null,
    onRootContentReady: ((Boolean) -> Unit)? = null,
    onSwitchProfile: () -> Unit = {},
) {
        val navBackStack = rememberNavBackStack(navigationSavedStateConfiguration, initialRoute)
        val posterNavigation = remember { PosterNavigationState() }
        val posterTransitionEnabled by remember {
            MetaScreenSettingsRepository.ensureLoaded()
            MetaScreenSettingsRepository.uiState
        }.collectMappedAsState { it.posterTransitionEnabled }
        val posterNavigationEnabled = !com.nuvio.app.core.ui.LocalCaliumTv.current && supportsPosterNavigationMotion &&
            posterTransitionEnabled && onNavigate == null
        val routeDisposalDecorator = remember {
            RouteDisposalNavEntryDecorator<NavKey> { key ->
                if (key is AppRoute) disposeRoute(key)
            }
        }
        val navController = remember(navBackStack, onNavigate, onGoBack, onReplace, posterNavigationEnabled) {
            NuvioNavigator(
                backStack = navBackStack,
                onExternalNavigate = onNavigate,
                onExternalBack = onGoBack,
                onExternalReplace = onReplace,
                onLocalNavigate = if (posterNavigationEnabled) posterNavigation::navigate else null,
                onLocalPop = if (posterNavigationEnabled) posterNavigation::clear else null,
            )
        }
        val appUpdaterController = rememberAppUpdaterController()
        LaunchedEffect(ownsAppRuntime) {
            if (ownsAppRuntime) SmartDownloads.observe()
        }
        // Hosted Nuvio feature observers: notifications, collection sync and profile settings
        // sync all read hosted account state, so the Calium shell does not start them.
        if (ownsAppRuntime && !CaliumShellPolicy.caliumSessionEnabled) {
            remember {
                EpisodeReleaseNotificationsRepository.ensureLoaded()
            }
            remember {
                CollectionSyncService.startObserving()
            }
            remember {
                ProfileSettingsSync.startObserving()
            }
        }
        val hapticFeedback = LocalHapticFeedback.current
        val focusManager = LocalFocusManager.current
        val uriHandler = LocalUriHandler.current
        val coroutineScope = rememberCoroutineScope()
        var selectedTab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
        var searchFocusRequestCount by remember { mutableStateOf(0) }
        val homeScrollToTopRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val searchScrollToTopRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val searchListState = rememberLazyListState()
        val libraryScrollToTopRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val settingsRootActionRequests = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
        val currentRoute = navBackStack.lastOrNull() as? AppRoute
        LaunchedEffect(currentRoute, posterNavigationEnabled) {
            val request = posterNavigation.active
            if (!posterNavigationEnabled || (request != null && currentRoute != request.to)) posterNavigation.clear()
        }
        LaunchedEffect(posterNavigation.active?.to) {
            posterNavigation.active?.to?.let { route ->
                MetaDetailsRepository.load(route.type, route.id)
            }
        }
        DisposableEffect(posterNavigation) {
            onDispose { posterNavigation.clear() }
        }
        val liquidGlassNativeTabBarEnabled by remember {
            ThemeSettingsRepository.liquidGlassNativeTabBarEnabled
        }.collectAsStateWithLifecycle()
        val liquidGlassNativeTabBarSupported = remember { isLiquidGlassNativeTabBarSupported() }
        var showExitConfirmation by rememberSaveable { mutableStateOf(false) }
        var selectedPosterActionTarget by remember { mutableStateOf<PosterActionTarget?>(null) }
        var selectedPosterAnchor by remember { mutableStateOf<PosterZoomAnchor?>(null) }
        val posterOverlayHazeState = rememberHazeState()
        var selectedContinueWatchingForActions by remember { mutableStateOf<ContinueWatchingItem?>(null) }
        var selectedContinueWatchingZoomAnchor by remember { mutableStateOf<PosterZoomAnchor?>(null) }
        val libraryDisintegrationRequests = remember { DisintegrationRequestController<String>() }
        val continueWatchingDisintegrationRequests = remember { DisintegrationRequestController<String>() }
        var requestedSettingsPageName by rememberSaveable { mutableStateOf<String?>(null) }
        var showLibraryListPicker by remember { mutableStateOf(false) }
        var pickerItem by remember { mutableStateOf<LibraryItem?>(null) }
        var pickerTitle by remember { mutableStateOf("") }
        var pickerTabs by remember { mutableStateOf<List<TrackingLibraryTab>>(emptyList()) }
        var pickerMembership by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
        var pickerPending by remember { mutableStateOf(false) }
        var pickerError by remember { mutableStateOf<String?>(null) }
        var pendingTrackingRemoval by remember { mutableStateOf<PendingTrackingMembershipRemoval?>(null) }
        val trackingListsUpdateFailedMessage = stringResource(Res.string.tracking_lists_update_failed)
        // Hosted addon manifests are a Nuvio startup; the Calium shell serves catalog, details
        // and streams from CaliumContentProvider and never exposes the addon pages.
        if (!CaliumShellPolicy.caliumSessionEnabled) {
            remember { AddonRepository.initialize() }
        }
        val caliumAccountState = if (CaliumShellPolicy.caliumSessionEnabled) {
            CaliumAccountRuntime.components?.auth?.state?.collectAsStateWithLifecycle()?.value
        } else {
            null
        }
        val caliumRoomAccountKey = caliumAccountState
            ?.takeIf { it.status == CaliumSessionStatus.SignedIn }
            ?.user?.id
        val caliumAccountUsername = caliumAccountState
            ?.takeIf { it.status == CaliumSessionStatus.SignedIn }
            ?.user?.username
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        // One room/social session per signed-in account generation, shared by every composition
        // and route. Guests have no session, and signing out leaves the current room.
        val caliumSocialSession = if (CaliumShellPolicy.caliumSessionEnabled) {
            caliumRoomAccountKey?.let(CaliumSocialSessionHolder::sessionFor)
        } else {
            null
        }
        val caliumRoomRepository = caliumSocialSession?.rooms
        // Real per-account unread count for the Home Social shortcut. The flow is per session and
        // resets to zero when the account changes or signs out.
        var caliumSocialUnreadCount by remember(caliumSocialSession) { mutableIntStateOf(0) }
        LaunchedEffect(caliumSocialSession) {
            val social = caliumSocialSession?.social ?: return@LaunchedEffect
            if (ownsAppRuntime) social.refresh()
            social.state.collect { state -> caliumSocialUnreadCount = state.unreadCount }
        }
        var roomWatchInFlight by remember { mutableStateOf(false) }
        var roomCreateInFlight by remember { mutableStateOf(false) }
        // Guest create intent retained across the Account sign-in surface, mirroring the invite
        // store. `accountSurfaceSeen` makes leaving without a session an explicit dismissal.
        var roomCreateAwaitingSignIn by rememberSaveable { mutableStateOf(false) }
        var roomCreateAccountSurfaceSeen by rememberSaveable { mutableStateOf(false) }
        // Home's Calium "Lists" shortcut opens the same account-bound lists dialog the Library
        // header uses; it is only offered while signed in.
        var showCaliumListsDialog by remember { mutableStateOf(false) }
        // Guest invite retained across the Account sign-in surface. `accountSurfaceSeen` makes the
        // dismissal explicit: the invite is cleared only after the guest actually saw the account
        // screen and then left it without a session.
        var roomInviteAwaitingSignIn by rememberSaveable { mutableStateOf(false) }
        var roomInviteAccountSurfaceSeen by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(caliumRoomAccountKey) {
            if (caliumRoomAccountKey == null) {
                // Losing the account also ends any room-scoped playback immediately.
                val roomPlaybackOnTop = isRoomScopedPlayback(navController)
                if (CaliumShellPolicy.caliumSessionEnabled) {
                    CaliumSocialSessionHolder.leaveCurrent()
                }
                if (roomPlaybackOnTop) {
                    leaveRoomPlayback(navController, useNativeNavigation)
                }
            }
        }

        // A cold-start guest invite is retained until the Calium session is ready. Only the
        // runtime-owning composition opens it, so iOS per-tab hosts cannot push it more than once.
        LaunchedEffect(caliumSocialSession) {
            if (!ownsAppRuntime) return@LaunchedEffect
            if (caliumSocialSession == null) return@LaunchedEffect
            val pendingCode = CaliumRoomInviteStore.peek() ?: return@LaunchedEffect
            CaliumRoomInviteStore.clear()
            roomInviteAwaitingSignIn = false
            roomInviteAccountSurfaceSeen = false
            navController.navigate(CaliumRoomRoute(code = pendingCode)) {
                launchSingleTop = true
            }
        }

        LaunchedEffect(
            currentRoute,
            roomInviteAwaitingSignIn,
            roomInviteAccountSurfaceSeen,
            caliumRoomAccountKey,
        ) {
            if (!ownsAppRuntime || !roomInviteAwaitingSignIn) return@LaunchedEffect
            // Signed in: the session effect above owns the retained invite.
            if (caliumRoomAccountKey != null) return@LaunchedEffect
            val route = currentRoute
            if (route is SettingsPageRoute && route.pageName == "Account") {
                roomInviteAccountSurfaceSeen = true
                return@LaunchedEffect
            }
            if (!roomInviteAccountSurfaceSeen) return@LaunchedEffect
            // Explicit dismissal: the guest left the account surface without signing in.
            CaliumRoomInviteStore.clear()
            roomInviteAwaitingSignIn = false
            roomInviteAccountSurfaceSeen = false
        }

        // A guest create intent is retained until the Calium session is ready, then opened once
        // by the runtime-owning composition. The launch store is in memory only, so a restored
        // route after process death cannot create a second room.
        LaunchedEffect(caliumSocialSession) {
            if (!ownsAppRuntime) return@LaunchedEffect
            if (caliumSocialSession == null) return@LaunchedEffect
            val target = CaliumRoomCreateStore.peek() ?: return@LaunchedEffect
            CaliumRoomCreateStore.clear()
            roomCreateAwaitingSignIn = false
            roomCreateAccountSurfaceSeen = false
            val launchId = CaliumRoomCreateLaunchStore.put(target)
            navController.navigate(
                CaliumRoomCreateRoute(launchId = launchId, title = target.animeName),
            ) {
                launchSingleTop = true
            }
        }

        LaunchedEffect(
            currentRoute,
            roomCreateAwaitingSignIn,
            roomCreateAccountSurfaceSeen,
            caliumRoomAccountKey,
        ) {
            if (!ownsAppRuntime || !roomCreateAwaitingSignIn) return@LaunchedEffect
            // Signed in: the session effect above owns the retained create intent.
            if (caliumRoomAccountKey != null) return@LaunchedEffect
            val route = currentRoute
            if (route is SettingsPageRoute && route.pageName == "Account") {
                roomCreateAccountSurfaceSeen = true
                return@LaunchedEffect
            }
            if (!roomCreateAccountSurfaceSeen) return@LaunchedEffect
            // Explicit dismissal: the guest left the account surface without signing in.
            CaliumRoomCreateStore.clear()
            roomCreateAwaitingSignIn = false
            roomCreateAccountSurfaceSeen = false
        }

        // Terminal room events release the room-scoped player immediately. The collector runs on
        // every MainAppContent host: Android has one, iOS has one per native screen, and each
        // host only acts when its own top route belongs to the room playback.
        LaunchedEffect(caliumRoomRepository) {
            val repository = caliumRoomRepository ?: return@LaunchedEffect
            repository.events.collect { event ->
                when (event) {
                    CaliumRoomEvent.Closed -> {
                        if (isRoomScopedPlayback(navController)) {
                            NuvioToastController.show(getString(Res.string.party_ended))
                            leaveRoomPlayback(navController, useNativeNavigation)
                        }
                    }

                    CaliumRoomEvent.Kicked -> {
                        if (isRoomScopedPlayback(navController)) {
                            NuvioToastController.show(getString(Res.string.party_removed))
                            leaveRoomPlayback(navController, useNativeNavigation)
                        }
                    }

                    // HostLeft keeps the room during the backend grace window; guests stay in a
                    // hostless room until Closed arrives or the room is re-joined.
                    else -> Unit
                }
            }
        }

        val librarySourceMode by remember {
            LibraryRepository.ensureLoaded()
            LibraryRepository.uiState
        }.collectMappedAsState { it.sourceMode }
        val authState by AuthRepository.state.collectAsStateWithLifecycle()
        val openPosterActions: (PosterActionTarget) -> Unit = { target ->
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            focusManager.clearFocus(force = true)
            selectedPosterAnchor = PosterZoomAnchorHolder.consume()
            coroutineScope.launch {
                withFrameNanos { }
                selectedPosterActionTarget = target
            }
        }
        val launchOverlayProfile by ProfileRepository.state.collectMappedAsState { state ->
            state.activeProfile ?: state.profiles.firstOrNull()
        }
        val activeProfileIndex by ProfileRepository.state.collectMappedAsState { it.activeProfile?.profileIndex }
    val playerSettingsUiState by remember {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val streamAutoPlayEnabled by PlayerSettingsRepository.uiState.collectMappedAsState(
        StreamAutoPlayPolicy::isEffectivelyEnabled,
    )
    var visiblePlayerEntries by remember { mutableIntStateOf(0) }
    var streamLandscapeLoadingVisible by remember(currentRoute) { mutableStateOf(false) }
    // Playback owns landscape from the player through the room/source handoff. The player stays
    // in the back stack when a room is created over it, so `visiblePlayerEntries` alone would
    // release the lock and rotate the room lobby to portrait before Watch rotates back.
    val playbackFlowKeepsLandscape = currentRoute.keepsPlaybackLandscape(navBackStack)
    if (playbackFlowKeepsLandscape || visiblePlayerEntries > 0 || streamLandscapeLoadingVisible) {
        LockPlayerToLandscape()
        HidePlayerSystemBars()
    }
    val p2pSettingsUiState by remember {
        P2pSettingsRepository.ensureLoaded()
        P2pSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val fullyWatchedSeriesKeys by WatchedRepository.fullyWatchedSeriesKeys.collectAsStateWithLifecycle()
    val completedDownloads by remember {
        DownloadsRepository.ensureLoaded()
        DownloadsRepository.uiState
    }.collectMappedAsState { it.completedItems }
    val networkCondition by NetworkStatusRepository.uiState.collectMappedAsState { it.condition }
    val playbackAvailability = rememberPlaybackAvailability()
    val playbackUnavailableMessage = stringResource(Res.string.playback_unavailable_message)
    val downloadedProviderLabel = stringResource(Res.string.provider_downloaded)
    val externalPlayerNotConfiguredText = stringResource(Res.string.external_player_not_configured)
    val externalPlayerUnavailableText = stringResource(Res.string.external_player_unavailable)
    val externalPlayerFailedText = stringResource(Res.string.external_player_failed)
    val failedOpenBrowserText = stringResource(Res.string.settings_trakt_failed_open_browser)
    val cloudLibraryPlayFailedText = stringResource(Res.string.cloud_library_play_failed)
    val cloudLibraryPlayDisabledText = stringResource(Res.string.cloud_library_play_disabled)
    val cloudLibraryPlayNotConnectedText = stringResource(Res.string.cloud_library_play_not_connected)
    val nativeTabHomeTitle = stringResource(Res.string.compose_nav_home)
    val nativeTabSearchTitle = stringResource(Res.string.compose_nav_search)
    val nativeTabLibraryTitle = stringResource(Res.string.compose_nav_library)
    val nativeTabSocialTitle = stringResource(Res.string.calium_social_title)
    val nativeTabSettingsTitle = stringResource(Res.string.compose_settings_page_root)
    val nativeSwitchProfileTitle = stringResource(Res.string.compose_settings_root_switch_profile_title)
    val nativeAddProfileTitle = stringResource(Res.string.compose_profile_add_profile)
    val homescreenSettingsTitle = stringResource(Res.string.compose_settings_page_homescreen)
    val metaScreenSettingsTitle = stringResource(Res.string.compose_settings_page_meta_screen)
    val continueWatchingSettingsTitle = stringResource(Res.string.compose_settings_page_continue_watching)
    val debridSettingsTitle = stringResource(Res.string.compose_settings_page_debrid)
    val downloadsTitle = stringResource(Res.string.compose_settings_root_downloads_title)
    val addonsSettingsTitle = stringResource(Res.string.compose_settings_page_addons)
    val pluginsSettingsTitle = stringResource(Res.string.compose_settings_page_plugins)
    val accountSettingsTitle = stringResource(Res.string.compose_settings_page_account)
    val supportersSettingsTitle = stringResource(Res.string.compose_settings_page_supporters_contributors)
    val licensesSettingsTitle = stringResource(Res.string.compose_settings_page_licenses_attributions)
    val collectionsTitle = stringResource(Res.string.collections_header)
    val newCollectionTitle = stringResource(Res.string.collections_new)
    val detailsFallbackTitle = stringResource(Res.string.meta_section_details_title)
    val watchPartyTitle = stringResource(Res.string.party_title)
    val isRemoteLibrarySource = librarySourceMode != LibrarySourceMode.LOCAL
    val appContentGeneration = if (ownsAppRuntime && appGateController != null) {
        val generation by appGateController.contentGeneration.collectAsStateWithLifecycle()
        generation
    } else {
        0
    }
    var initialHomeReady by rememberSaveable(ownsAppRuntime, appContentGeneration) {
        mutableStateOf(!ownsAppRuntime)
    }
    var offlineLaunchRouteHandled by rememberSaveable { mutableStateOf(false) }
    var networkToastBaselineReady by rememberSaveable { mutableStateOf(false) }
    var lastNetworkToastCondition by rememberSaveable { mutableStateOf(NetworkCondition.Unknown.name) }
    var watchSourceReconnectPending by remember { mutableStateOf(false) }
    val serversRevision by remember {
        ServerRepository.ensureLoaded()
        ServerRepository.uiState
    }.collectMappedAsState { it.revision }

    val appLanguage by ThemeSettingsRepository.selectedAppLanguage.collectAsStateWithLifecycle()
    val homeLanguage = if (CaliumShellPolicy.caliumSessionEnabled) caliumDetailLanguage(appLanguage) else null
    LaunchedEffect(appContentGeneration, serversRevision, homeLanguage) {
        if (!ownsAppRuntime) return@LaunchedEffect
        // Calium home is a single provider feed, not an addon catalog composition.
        if (CaliumShellPolicy.caliumSessionEnabled) {
            HomeRepository.refresh(emptyList())
            return@LaunchedEffect
        }
        AddonRepository.uiState
            .map { state -> buildAddonCatalogRefreshSignature(state.addons) }
            .distinctUntilChanged()
            .collectLatest {
                val enabledAddons = AddonRepository.uiState.value.addons.enabledAddons()
                if (enabledAddons.isWaitingForFirstEnabledManifest()) return@collectLatest
                HomeCatalogSettingsRepository.syncCatalogs(enabledAddons)
                HomeRepository.refresh(enabledAddons)
            }
    }

    fun activateTab(tab: AppScreenTab) {
        if (useNativeNavigation && onActivate != null) {
            onActivate(tab)
        } else {
            selectedTab = tab
        }
    }

    fun handleRootTabClick(tab: AppScreenTab) {
        if (selectedTab != tab) {
            activateTab(tab)
            return
        }

        when (tab) {
            AppScreenTab.Home -> homeScrollToTopRequests.tryEmit(Unit)
            AppScreenTab.Search -> {
                searchFocusRequestCount++
                searchScrollToTopRequests.tryEmit(Unit)
            }
            AppScreenTab.Library -> libraryScrollToTopRequests.tryEmit(Unit)
            AppScreenTab.Social -> CaliumSocialHubRequests.requestScrollToTop()
            AppScreenTab.Settings -> settingsRootActionRequests.tryEmit(Unit)
        }
    }

    // A guest can browse Calium, so Social offers the existing Account surface instead of a dead
    // end. The shared store remembers the intent across native tab hosts; signing in returns here.
    fun openSocialAccountSurface() {
        CaliumSocialSignInStore.request()
        activateTab(AppScreenTab.Settings)
        navController.navigate(
            SettingsPageRoute(
                pageName = "Account",
                title = accountSettingsTitle,
            ),
        ) {
            launchSingleTop = true
        }
    }

    fun popToTabRoot() {
        while (navController.currentRoute !is TabsRoute) {
            if (!navController.popBackStack()) break
        }
    }

    // Returning from a successful guest sign-in: select Social and, on the single Android stack,
    // drop the Account page so the tab bar is reachable again. iOS keeps the Account page in the
    // Settings stack, where back is already predictable.
    val socialSignInPending by CaliumSocialSignInStore.pending.collectAsStateWithLifecycle()
    val socialHubScrollRequest by CaliumSocialHubRequests.scrollToTopRequests.collectAsStateWithLifecycle()
    LaunchedEffect(ownsAppRuntime, socialSignInPending, caliumRoomAccountKey) {
        if (!ownsAppRuntime) return@LaunchedEffect
        if (!socialSignInPending || caliumRoomAccountKey == null) return@LaunchedEffect
        CaliumSocialSignInStore.clear()
        // A retained room invite/create may have opened during sign-in. It keeps navigation and
        // the visible tab; the Social door remains available after the room.
        if (isPlaybackFlowOnTop(navController)) return@LaunchedEffect
        if (!useNativeNavigation) popToTabRoot()
        activateTab(AppScreenTab.Social)
    }

    // Leaving the Account surface without a session is an explicit dismissal. The live check
    // keeps a sign-in that is still settling from being treated as a cancel.
    val accountSurfaceActive = currentRoute is SettingsPageRoute &&
        (currentRoute as? SettingsPageRoute)?.pageName == "Account"
    DisposableEffect(accountSurfaceActive) {
        onDispose {
            if (
                accountSurfaceActive &&
                CaliumSocialSignInStore.pending.value &&
                !isCaliumAccountSignedIn()
            ) {
                CaliumSocialSignInStore.clear()
                // Cancelling the guest sign-in returns to the tab that offered it and bumps the
                // social refresh signal so the approved surface re-reads its state.
                CaliumSocialHubRequests.requestScrollToTop()
                activateTab(AppScreenTab.Social)
            }
        }
    }

    // Root Social tab slot. Hosting lives here so the tab can be account-fenced and reselect can
    // reach the approved social surface without moving feature UI into the shell. The screen owns
    // guest/signed states, its own root header (no back at root), room joins and the create card.
    val socialTabContent: @Composable () -> Unit = {
        if (CaliumShellPolicy.caliumSessionEnabled) {
            key(caliumSocialSession) {
                CaliumSocialScreen(
                    repository = caliumSocialSession?.social,
                    roomRepository = caliumSocialSession?.rooms,
                    onBack = null,
                    onOpenRooms = {
                        navController.navigate(CaliumRoomRoute()) {
                            launchSingleTop = true
                        }
                    },
                    onJoinRoom = { code ->
                        navController.navigate(CaliumRoomRoute(code = code)) {
                            launchSingleTop = true
                        }
                    },
                    openProfile = { username ->
                        caliumProfileUsername(username)?.let { valid ->
                            navController.navigate(CaliumProfileRoute(username = valid)) {
                                launchSingleTop = true
                            }
                        }
                    },
                    onSignIn = ::openSocialAccountSurface,
                    refreshSignal = socialHubScrollRequest,
                )
            }
        } else {
            Box(Modifier.fillMaxSize())
        }
    }

    LaunchedEffect(
        liquidGlassNativeTabBarSupported,
        liquidGlassNativeTabBarEnabled,
        useNativeNavigation,
        onActivate,
        initialTab,
        currentRoute,
    ) {
        NativeTabBridge.requestedTabs.collectLatest { requestedTab ->
            val requestedAppTab = requestedTab.toAppScreenTab()
            if (
                useNativeNavigation &&
                currentRoute is TabsRoute &&
                requestedAppTab == selectedTab
            ) {
                handleRootTabClick(requestedAppTab)
            } else if (
                !useNativeNavigation &&
                liquidGlassNativeTabBarSupported &&
                liquidGlassNativeTabBarEnabled
            ) {
                handleRootTabClick(requestedAppTab)
            }
        }
    }

    LaunchedEffect(
        nativeTabHomeTitle,
        nativeTabSearchTitle,
        nativeTabLibraryTitle,
        nativeTabSocialTitle,
        nativeTabSettingsTitle,
        nativeSwitchProfileTitle,
        nativeAddProfileTitle,
        onTabTitles,
    ) {
        NativeTabBridge.publishTabTitles(
            home = nativeTabHomeTitle,
            search = nativeTabSearchTitle,
            library = nativeTabLibraryTitle,
            social = nativeTabSocialTitle,
            profile = nativeTabSettingsTitle,
        )
        onTabTitles?.invoke(
            nativeTabHomeTitle,
            nativeTabSearchTitle,
            nativeTabLibraryTitle,
            nativeTabSocialTitle,
            nativeTabSettingsTitle,
            nativeSwitchProfileTitle,
            nativeAddProfileTitle,
        )
    }

    // The root Social badge counts unread notifications only. The per-account count resets to
    // zero when the session changes, so a signed-out shell never keeps a stale badge.
    LaunchedEffect(caliumSocialUnreadCount, ownsAppRuntime) {
        if (!ownsAppRuntime) return@LaunchedEffect
        NativeTabBridge.publishSocialUnreadBadge(caliumSocialUnreadCount)
    }

    LaunchedEffect(initialTab) {
        snapshotFlow { selectedTab }.collectLatest { tab ->
            NativeTabBridge.publishSelectedTab(tab.toNativeNavigationTab())
            if (tab != AppScreenTab.Search) {
                searchFocusRequestCount = 0
            }
        }
    }

    var profileSwitchLoading by remember { mutableStateOf(false) }

    val rootContentReady = !ownsAppRuntime || (initialHomeReady && !profileSwitchLoading)
    val launchOverlayVisible = ownsAppRuntime && showLaunchOverlay && !rootContentReady
    val launchOverlayState = remember(ownsAppRuntime, showLaunchOverlay) {
        MutableTransitionState(
            launchOverlayVisible,
        )
    }
    launchOverlayState.targetState = launchOverlayVisible

    LaunchedEffect(
        rootContentReady,
        ownsAppRuntime,
        onRootContentReady,
    ) {
        if (ownsAppRuntime) {
            onRootContentReady?.invoke(rootContentReady)
        }
    }

    LaunchedEffect(
        currentRoute,
        liquidGlassNativeTabBarSupported,
        liquidGlassNativeTabBarEnabled,
        initialHomeReady,
        profileSwitchLoading,
        useNativeNavigation,
    ) {
        val visible = !useNativeNavigation &&
            liquidGlassNativeTabBarSupported &&
            liquidGlassNativeTabBarEnabled &&
            initialHomeReady &&
            !profileSwitchLoading &&
            currentRoute is TabsRoute
        NativeTabBridge.publishTabBarVisible(visible)
    }

    DisposableEffect(Unit) {
        onDispose {
            NativeTabBridge.publishTabBarVisible(false)
        }
    }

    LaunchedEffect(appContentGeneration) {
        if (!ownsAppRuntime) return@LaunchedEffect
        NetworkStatusRepository.ensureStarted()
        if (!CaliumShellPolicy.caliumSessionEnabled) {
            EpisodeReleaseNotificationsRepository.refreshAsync()
        }
        kotlinx.coroutines.delay(5_000)
        initialHomeReady = true
    }

    LaunchedEffect(networkCondition) {
        if (!ownsAppRuntime) return@LaunchedEffect
        val condition = networkCondition
        if (!networkToastBaselineReady) {
            networkToastBaselineReady = true
            lastNetworkToastCondition = condition.name
            return@LaunchedEffect
        }

        val previousConditionName = lastNetworkToastCondition
        if (previousConditionName == condition.name) return@LaunchedEffect

        when (condition) {
            NetworkCondition.NoInternet -> {
                NuvioToastController.show(getString(Res.string.network_no_internet_connection))
            }

            NetworkCondition.ServersUnreachable -> {
                NuvioToastController.show(getString(Res.string.network_cannot_reach_servers))
            }

            NetworkCondition.Online -> {
                if (
                    previousConditionName == NetworkCondition.NoInternet.name ||
                    previousConditionName == NetworkCondition.ServersUnreachable.name
                ) {
                    if (!CaliumShellPolicy.caliumSessionEnabled) {
                        MemberAccessRepository.refresh()
                    }
                    NuvioToastController.show(getString(Res.string.network_back_online))
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }

        lastNetworkToastCondition = condition.name
    }

    LaunchedEffect(
        networkCondition,
        (authState as? AuthState.Authenticated)?.userId,
        activeProfileIndex,
    ) {
        if (!ownsAppRuntime) return@LaunchedEffect
        when (networkCondition) {
            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> watchSourceReconnectPending = true

            NetworkCondition.Online -> {
                if (!watchSourceReconnectPending) return@LaunchedEffect

                val profileId = activeProfileIndex
                    ?: ProfileRepository.activeProfileId
                val authenticatedState = authState as? AuthState.Authenticated
                if (authenticatedState != null && !authenticatedState.isAnonymous) {
                    SyncManager.requestForegroundPull(profileId = profileId)
                    watchSourceReconnectPending = false
                } else {
                    val result = WatchProgressSourceCoordinator.refreshActiveSource(
                        profileId = profileId,
                        force = true,
                    )
                    if (result.succeeded) {
                        watchSourceReconnectPending = false
                    }
                }
            }

            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> Unit
        }
    }

    LaunchedEffect(
        initialHomeReady,
        offlineLaunchRouteHandled,
        networkCondition,
        completedDownloads,
    ) {
        if (!ownsAppRuntime) return@LaunchedEffect
        if (!initialHomeReady || offlineLaunchRouteHandled) return@LaunchedEffect

        when (networkCondition) {
            NetworkCondition.Unknown,
            NetworkCondition.Checking,
            -> return@LaunchedEffect

            NetworkCondition.Online -> {
                offlineLaunchRouteHandled = true
            }

            NetworkCondition.NoInternet,
            NetworkCondition.ServersUnreachable,
            -> {
                offlineLaunchRouteHandled = true
                val hasPlayableDownload = completedDownloads.any {
                    DownloadsRepository.playableLocalFileUri(it) != null
                }
                if (hasPlayableDownload) {
                    activateTab(AppScreenTab.Library)
                    navController.navigate(DownloadsRoute(downloadsTitle)) {
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    LaunchedEffect(authState, activeProfileIndex) {
        if (!ownsAppRuntime) return@LaunchedEffect
        val authenticatedState = authState as? AuthState.Authenticated
        val activeProfileId = activeProfileIndex
        val syncProfileId = activeProfileId?.takeIf {
            authenticatedState != null && !authenticatedState.isAnonymous
        }
        syncProfileId?.let(SyncManager::pullAllForProfile)
        try {
            AppForegroundMonitor.events().collect { visibility ->
                when (visibility) {
                    AppVisibility.Foreground -> {
                        NetworkStatusRepository.requestForegroundRefresh()
                        if (!CaliumShellPolicy.caliumSessionEnabled) {
                            DeviceSessionRegistration.registerIfAuthenticated()
                            MemberAccessRepository.refreshIfStale()
                        }
                        if (syncProfileId != null) {
                            SyncManager.startPeriodicNuvioSyncPull(syncProfileId)
                            SyncManager.requestForegroundPull(syncProfileId)
                        } else {
                            SyncManager.stopPeriodicNuvioSyncPull()
                        }
                    }
                    AppVisibility.Background -> SyncManager.stopPeriodicNuvioSyncPull()
                }
            }
        } finally {
            SyncManager.stopPeriodicNuvioSyncPull()
        }
    }
    var resumePromptItem by remember { mutableStateOf<ContinueWatchingItem?>(null) }
    var lastExternalPlayerLaunch by remember { mutableStateOf<PlayerLaunch?>(null) }
    val activePlaybackProfileId = activeProfileIndex ?: ProfileRepository.activeProfileId
    val launchExternalPlayer = rememberExternalPlayerLauncher { result ->
        if (result != null) {
            val fallbackSession = lastExternalPlayerLaunch?.externalPlaybackSession()
            coroutineScope.launch {
                recordExternalPlaybackProgress(result, fallbackSession)
                result.callbackId?.let(infusePlaybackCallbacks::consume)
            }
        }
    }
    val continueWatchingPreferencesUiState by remember {
        ContinueWatchingPreferencesRepository.ensureLoaded()
        ContinueWatchingPreferencesRepository.uiState
    }.collectAsStateWithLifecycle()
    val showResumePromptOnLaunch by ContinueWatchingPreferencesRepository.uiState.collectMappedAsState {
        it.showResumePromptOnLaunch
    }

    LaunchedEffect(
        initialHomeReady,
        profileSwitchLoading,
        activeProfileIndex,
        showResumePromptOnLaunch,
    ) {
        if (!ownsAppRuntime) return@LaunchedEffect
        if (!initialHomeReady || profileSwitchLoading) return@LaunchedEffect
        if (resumePromptItem != null) return@LaunchedEffect
        if (
            currentRoute is StreamRoute ||
            currentRoute is PlayerRoute ||
            currentRoute is PartyRoute ||
            currentRoute is CaliumRoomRoute
        ) {
            return@LaunchedEffect
        }
        if (showResumePromptOnLaunch) {
            resumePromptItem = ResumePromptRepository.consumeResumePrompt()
        }
    }

    LaunchedEffect(currentRoute) {
        val inPlaybackFlow =
            currentRoute is StreamRoute ||
                currentRoute is PlayerRoute ||
                currentRoute is PartyRoute ||
                currentRoute is CaliumRoomRoute
        if (inPlaybackFlow) {
            resumePromptItem = null
        }
    }

        LaunchedEffect(navController) {
            if (!ownsAppRuntime) return@LaunchedEffect
            AppDeepLinkRepository.pendingDeepLink.collectLatest { deepLink ->
                when (deepLink) {
                    is AppDeepLink.Meta -> {
                        activateTab(AppScreenTab.Home)
                        val routeTitle = runCatching {
                            MetaDetailsRepository.fetch(deepLink.type, deepLink.id)?.name
                        }.getOrNull().orEmpty().ifBlank { detailsFallbackTitle }
                        navController.navigate(
                            DetailRoute(
                                type = deepLink.type,
                                id = deepLink.id,
                                title = routeTitle,
                            )
                        ) {
                            launchSingleTop = true
                        }
                        AppDeepLinkRepository.markConsumed(deepLink)
                    }

                    is AppDeepLink.AddonInstall -> {
                        // Hosted addons do not exist on the Calium shell; never install one or
                        // route to the addon settings page.
                        if (!CaliumShellPolicy.caliumSessionEnabled) {
                            activateTab(AppScreenTab.Settings)
                            navController.navigate(AddonsSettingsRoute(addonsSettingsTitle)) {
                                launchSingleTop = true
                            }
                            NuvioToastController.show(getString(Res.string.addons_modal_checking_title))
                            AddonRepository.initialize()
                            when (val result = AddonRepository.addAddon(deepLink.manifestUrl)) {
                                is AddAddonResult.Success -> {
                                    NuvioToastController.show(
                                        getString(Res.string.addons_modal_success_message, result.manifest.name),
                                    )
                                }

                                is AddAddonResult.TrackingConsentRequired -> {
                                    AddonRepository.requestTrackingConsent(result.manifest)
                                }

                                is AddAddonResult.Error -> {
                                    NuvioToastController.show(result.message)
                                }
                            }
                        }
                        AppDeepLinkRepository.markConsumed(deepLink)
                    }

                    AppDeepLink.Downloads -> {
                        activateTab(AppScreenTab.Library)
                        navController.navigate(DownloadsRoute(downloadsTitle)) {
                            launchSingleTop = true
                        }
                        AppDeepLinkRepository.markConsumed(deepLink)
                    }

                    is AppDeepLink.Party -> {
                        // This deep link is the hosted Nuvio party scheme, not a Calium room
                        // code, so the Calium shell must not open the hosted party surface.
                        if (!CaliumShellPolicy.caliumSessionEnabled) {
                            appGateController?.appReady?.first { it }
                            navController.navigate(PartyRoute(code = deepLink.code, title = watchPartyTitle)) {
                                launchSingleTop = true
                            }
                        }
                        AppDeepLinkRepository.markConsumed(deepLink)
                    }

                    is AppDeepLink.CaliumRoom -> {
                        if (CaliumShellPolicy.caliumSessionEnabled) {
                            val signedIn = CaliumRuntimeHolder.current != null &&
                                CaliumAccountRuntime.components?.auth?.state?.value?.status ==
                                CaliumSessionStatus.SignedIn
                            activateTab(AppScreenTab.Settings)
                            if (signedIn) {
                                CaliumRoomInviteStore.clear()
                                roomInviteAwaitingSignIn = false
                                roomInviteAccountSurfaceSeen = false
                                CaliumRoomCreateStore.clear()
                                roomCreateAwaitingSignIn = false
                                roomCreateAccountSurfaceSeen = false
                                navController.navigate(CaliumRoomRoute(code = deepLink.code)) {
                                    launchSingleTop = true
                                }
                            } else {
                                // Keep the validated code; the guest authenticates on the existing
                                // Account settings surface and the retention effect opens the room.
                                // Leaving that surface without a session is an explicit dismissal.
                                CaliumRoomInviteStore.remember(deepLink.code)
                                roomInviteAwaitingSignIn = true
                                roomInviteAccountSurfaceSeen = false
                                CaliumRoomCreateStore.clear()
                                roomCreateAwaitingSignIn = false
                                roomCreateAccountSurfaceSeen = false
                                navController.navigate(
                                    SettingsPageRoute(
                                        pageName = "Account",
                                        title = accountSettingsTitle,
                                    ),
                                ) {
                                    launchSingleTop = true
                                }
                            }
                        }
                        AppDeepLinkRepository.markConsumed(deepLink)
                    }

                    is AppDeepLink.CaliumSocial -> {
                        if (CaliumShellPolicy.caliumSessionEnabled) {
                            // Wait for the native gate so activateTab is not dropped while the
                            // app is still becoming ready (iOS ignores non-home tab switches
                            // until then).
                            appGateController?.appReady?.first { it }
                            val signedIn = isCaliumAccountSignedIn()
                            val playbackOnTop = isPlaybackFlowOnTop(navController)
                            // Both outcomes select the Social tab; a guest stays there and sees
                            // the in-tab sign-in CTA instead of being moved to Account. A live
                            // room/player keeps the screen it is on.
                            CaliumSocialSignInStore.clear()
                            if (!playbackOnTop) {
                                activateTab(AppScreenTab.Social)
                                if (!useNativeNavigation) popToTabRoot()
                                if (signedIn) {
                                    // Signed-in social notification: Activity segment at the
                                    // top. No pushed CaliumSocialRoute and no hidden navbar.
                                    CaliumSocialHubRequests.requestScrollToTop()
                                }
                            }
                        }
                        AppDeepLinkRepository.markConsumed(deepLink)
                    }

                    null -> Unit
                }
            }
        }

        suspend fun openExternalPlayback(launch: PlayerLaunch): Boolean {
            lastExternalPlayerLaunch = launch

            val bingeGroup = launch.bingeGroup
            if (bingeGroup != null && launch.parentMetaId.isNotBlank()) {
                BingeGroupCacheRepository.save(launch.parentMetaId, bingeGroup)
            }

            val baseRequest = launch.toExternalPlayerPlaybackRequest()
            val shouldForwardSubtitles = playerSettingsUiState.externalPlayerForwardSubtitles &&
                !playerSettingsUiState.preferredSubtitleLanguage.equals(SubtitleLanguageOption.NONE, ignoreCase = true)
            val shouldSendSkipSegments = playerSettingsUiState.externalPlayerSendSkipSegments
            if (shouldForwardSubtitles) {
                StreamsRepository.setOverlayVisible(true, getString(Res.string.streams_loading_subtitles))
            } else if (shouldSendSkipSegments) {
                StreamsRepository.setOverlayVisible(true, getString(Res.string.streams_loading_skip_segments))
            }
            val enrichedRequest = prepareExternalPlayerLaunch(
                request = baseRequest,
                type = launch.contentType ?: launch.parentMetaType,
                videoId = launch.videoId ?: launch.parentMetaId,
                contentId = launch.parentMetaId,
                sourceTiming = launch.sourceTiming,
                forwardSubtitles = playerSettingsUiState.externalPlayerForwardSubtitles,
                sendSkipSegments = shouldSendSkipSegments,
                preferredLanguage = playerSettingsUiState.preferredSubtitleLanguage,
                secondaryLanguage = playerSettingsUiState.secondaryPreferredSubtitleLanguage,
                subtitleExtras = launch.subtitleExtras,
                onOverlayMessage = { message -> StreamsRepository.setOverlayVisible(true, message) },
            )
            StreamsRepository.setOverlayVisible(false)
            return when (
                val intentResult = ExternalPlayerPlatform.buildIntent(
                    request = enrichedRequest,
                    playerId = playerSettingsUiState.externalPlayerId,
                )
            ) {
                is ExternalPlayerIntentResult.Success -> {
                    val launched = launchExternalPlayer(intentResult)
                    if (!launched) {
                        NuvioToastController.show(externalPlayerFailedText)
                    }
                    launched
                }
                ExternalPlayerIntentResult.NotConfigured -> {
                    NuvioToastController.show(externalPlayerNotConfiguredText)
                    false
                }
                ExternalPlayerIntentResult.Failed -> {
                    NuvioToastController.show(externalPlayerFailedText)
                    false
                }
            }
        }

        fun openDownloadedItem(item: DownloadItem) {
            val sourceUrl = DownloadsRepository.playableLocalFileUri(item) ?: return
            val resumeEntry = item.videoId
                .takeIf { it.isNotBlank() }
                ?.let(WatchProgressRepository::progressForVideo)
                ?.takeIf { it.isResumable }

            val playerLaunch = PlayerLaunch(
                profileId = activePlaybackProfileId,
                title = item.title,
                sourceUrl = sourceUrl,
                sourceHeaders = emptyMap(),
                sourceResponseHeaders = emptyMap(),
                externalSubtitles = DownloadSubtitles.localSubtitles(sourceUrl),
                streamType = null,
                logo = item.logo,
                poster = item.poster,
                background = item.background,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber,
                episodeTitle = item.episodeTitle,
                episodeThumbnail = item.episodeThumbnail,
                streamTitle = item.streamTitle,
                streamSubtitle = item.streamSubtitle,
                providerName = item.providerName,
                providerAddonId = item.providerAddonId,
                contentType = item.contentType,
                videoId = item.videoId,
                parentMetaId = item.parentMetaId,
                parentMetaType = item.parentMetaType,
                initialPositionMs = resumeEntry?.lastPositionMs?.takeIf { it > 0L } ?: 0L,
                initialProgressFraction = resumeEntry?.progressFraction?.takeIf { it > 0f },
            )
            if (playerSettingsUiState.externalPlayerEnabled) {
                coroutineScope.launch { openExternalPlayback(playerLaunch) }
                return
            }
            val launchId = PlayerLaunchStore.put(playerLaunch)
            navController.navigate(PlayerRoute(launchId = launchId, title = playerLaunch.title))
        }

        fun openExternalStreamUrl(url: String): Boolean {
            val opened = runCatching {
                uriHandler.openUri(url)
            }.isSuccess
            if (!opened) {
                NuvioToastController.show(failedOpenBrowserText)
            }
            return opened
        }

        suspend fun launchCloudLibraryFile(
            item: CloudLibraryItem,
            file: CloudLibraryFile,
            resumePositionMs: Long? = null,
            resumeProgressFraction: Float? = null,
            startFromBeginning: Boolean = false,
        ): Boolean {
            return when (
                val resolved = CloudLibraryRepository.resolvePlayback(
                    item = item,
                    file = file,
                )
            ) {
                is CloudLibraryPlaybackResult.Success -> {
                    val playbackTitle = resolved.filename
                        ?.takeIf { it.isNotBlank() }
                        ?: file.name.ifBlank { item.name }
                    val playerLaunch = PlayerLaunch(
                        profileId = activePlaybackProfileId,
                        title = playbackTitle,
                        sourceUrl = resolved.url,
                        streamTitle = playbackTitle,
                        streamSubtitle = item.name.takeIf { it != playbackTitle },
                        providerName = item.providerName,
                        providerAddonId = "cloud:${item.providerId}",
                        poster = item.providerPosterUrl(),
                        contentType = CloudLibraryContentType,
                        videoId = item.playbackVideoId(file),
                        parentMetaId = item.stableKey,
                        parentMetaType = CloudLibraryContentType,
                        initialPositionMs = if (startFromBeginning) 0L else (resumePositionMs ?: 0L),
                        initialProgressFraction = if (startFromBeginning) null else resumeProgressFraction,
                    )
                    if (playerSettingsUiState.externalPlayerEnabled) {
                        openExternalPlayback(playerLaunch)
                        true
                    } else {
                        val launchId = PlayerLaunchStore.put(playerLaunch)
                        navController.navigate(PlayerRoute(launchId = launchId, title = playerLaunch.title))
                        true
                    }
                }

                else -> false
            }
        }

        fun launchPlaybackWithDownloadPreference(
            type: String,
            videoId: String,
            parentMetaId: String,
            parentMetaType: String,
            title: String,
            logo: String?,
            poster: String?,
            background: String?,
            seasonNumber: Int?,
            episodeNumber: Int?,
            episodeTitle: String?,
            episodeThumbnail: String?,
            pauseDescription: String?,
            resumePositionMs: Long?,
            resumeProgressFraction: Float?,
            manualSelection: Boolean,
            startFromBeginning: Boolean,
        ) {
            val targetResumePositionMs = if (startFromBeginning) 0L else (resumePositionMs ?: 0L)
            val targetResumeProgressFraction = if (startFromBeginning) null else resumeProgressFraction

            if (!manualSelection) {
                val downloadedItem = findAutomaticDownloadRendition(
                    parentMetaId = parentMetaId,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    videoId = videoId,
                    settings = playerSettingsUiState,
                )
                val localSourceUrl = downloadedItem?.let(DownloadsRepository::playableLocalFileUri)
                if (!localSourceUrl.isNullOrBlank()) {
                    val playerLaunch = PlayerLaunch(
                        profileId = activePlaybackProfileId,
                        title = title,
                        sourceUrl = localSourceUrl,
                        sourceHeaders = emptyMap(),
                        sourceResponseHeaders = emptyMap(),
                        externalSubtitles = DownloadSubtitles.localSubtitles(localSourceUrl),
                        logo = logo,
                        poster = poster,
                        background = background,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber,
                        episodeTitle = episodeTitle,
                        episodeThumbnail = episodeThumbnail,
                        streamTitle = downloadedItem.streamTitle.ifBlank { title },
                        streamSubtitle = downloadedItem.streamSubtitle,
                        pauseDescription = pauseDescription,
                        providerName = downloadedItem.providerName.ifBlank { downloadedProviderLabel },
                        providerAddonId = downloadedItem.providerAddonId,
                        contentType = type,
                        videoId = videoId,
                        parentMetaId = parentMetaId,
                        parentMetaType = parentMetaType,
                        initialPositionMs = targetResumePositionMs,
                        initialProgressFraction = targetResumeProgressFraction,
                    )
                    if (playerSettingsUiState.externalPlayerEnabled) {
                        coroutineScope.launch { openExternalPlayback(playerLaunch) }
                        return
                    }
                    val launchId = PlayerLaunchStore.put(playerLaunch)
                    navController.navigate(PlayerRoute(launchId = launchId, title = playerLaunch.title))
                    return
                }
            }

            if (!PlaybackAvailability.current().canStream(type, videoId)) {
                NuvioToastController.show(playbackUnavailableMessage)
                return
            }

            val streamLaunchId = StreamLaunchStore.put(
                StreamLaunch(
                    profileId = activePlaybackProfileId,
                    type = type,
                    videoId = videoId,
                    parentMetaId = parentMetaId,
                    parentMetaType = parentMetaType,
                    title = title,
                    logo = logo,
                    poster = poster,
                    background = background,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle,
                    episodeThumbnail = episodeThumbnail,
                    pauseDescription = pauseDescription,
                    resumePositionMs = if (startFromBeginning) 0L else resumePositionMs,
                    resumeProgressFraction = targetResumeProgressFraction,
                    manualSelection = manualSelection,
                    startFromBeginning = startFromBeginning,
                ),
            )
            navController.navigate(
                StreamRoute(launchId = streamLaunchId, title = title),
            )
        }

        fun openPartyMedia(media: PartyMedia) {
            if (navController.currentRoute is PlayerRoute) navController.popBackStack()
            val resumePositionMs = PartyRepository.playback.value
                ?.takeIf { it.mediaKey == null || it.mediaKey == media.key }
                ?.let { PartySync.expectedPositionMs(it, PartyRepository.nowMs()) }
            launchPlaybackWithDownloadPreference(
                type = media.type,
                videoId = media.videoId ?: media.metaId,
                parentMetaId = media.metaId,
                parentMetaType = media.metaType,
                title = media.title,
                logo = media.logo,
                poster = media.poster,
                background = media.background,
                seasonNumber = media.season,
                episodeNumber = media.episode,
                episodeTitle = media.episodeTitle,
                episodeThumbnail = null,
                pauseDescription = null,
                resumePositionMs = resumePositionMs,
                resumeProgressFraction = null,
                manualSelection = true,
                startFromBeginning = resumePositionMs == null,
            )
        }

        // Calium room playback. The room carries raw Anizium ids only, so the episode is
        // resolved against the Calium content DTOs and every member starts its own stream
        // through the existing StreamRoute. No host URL crosses this boundary.
        fun openCaliumRoomPlayback(room: CaliumRoomDetail) {
            if (roomWatchInFlight) return
            roomWatchInFlight = true
            coroutineScope.launch {
                try {
                    val target = resolveCaliumRoomPlayback(room) ?: return@launch
                    val season = target.seasonNumber
                    val episode = target.episodeNumber
                    if (season == null || episode == null) {
                        navController.navigate(
                            DetailRoute(
                                type = target.metaType,
                                id = target.contentId,
                                title = target.title,
                            ),
                        )
                        return@launch
                    }
                    val videoId = CaliumContentIds.episodeVideoId(target.contentId, season, episode)
                    // A player-created room carries the exact position the host was watching.
                    // It is room-bound and only the room host (the creating account) consumes it;
                    // guests never inherit it and ordinary details-created rooms have none.
                    val exactStartMs = CaliumRoomStartPositionStore.take(
                        roomId = room.id,
                        accountKey = caliumRoomAccountKey,
                    )
                    val launchId = StreamLaunchStore.put(
                        StreamLaunch(
                            profileId = activePlaybackProfileId,
                            type = target.metaType,
                            videoId = videoId,
                            parentMetaId = target.contentId,
                            parentMetaType = target.metaType,
                            title = target.title,
                            poster = target.poster,
                            seasonNumber = season,
                            episodeNumber = episode,
                            episodeTitle = target.episodeTitle,
                            episodeThumbnail = target.episodeThumbnail,
                            resumePositionMs = exactStartMs,
                            resumePositionIsExact = exactStartMs != null,
                        ),
                    )
                    // Route-bound, one-shot room authority: only this Stream launch, for this
                    // account, while this room is still joined, can attach room control. If the
                    // room ended while resolving, the launch stays ordinary playback.
                    CaliumSocialSessionHolder.preparePlayback(
                        launchId = launchId,
                        roomId = room.id,
                        videoId = videoId,
                    )
                    navController.navigate(
                        StreamRoute(launchId = launchId, title = target.title),
                    )
                } finally {
                    roomWatchInFlight = false
                }
            }
        }

        // Room creation from a title/player selection. The source carries stable Nuvio ids;
        // resolve them to the raw Anizium ids the room API stores before either gating or
        // navigating. A guest is sent to the existing Account surface and the payload is
        // replayed once after sign-in.
        fun openCaliumRoomCreate(source: CaliumRoomCreateSource) {
            if (roomCreateInFlight) return
            roomCreateInFlight = true
            coroutineScope.launch {
                try {
                    val target = resolveCaliumRoomCreateTarget(source)
                    if (target == null) {
                        // No accurate raw ids: open the title instead of creating a room against
                        // guessed episode ids.
                        val rawAnimeId = caliumRoomRawAnimeId(source.contentId)
                        if (rawAnimeId != null) {
                            navController.navigate(
                                DetailRoute(
                                    type = source.contentType?.takeIf { it.isNotBlank() } ?: "series",
                                    id = CaliumContentIds.contentId(rawAnimeId),
                                    title = source.contentTitle.takeIf { it.isNotBlank() },
                                ),
                            ) {
                                launchSingleTop = true
                            }
                        }
                        return@launch
                    }
                    if (caliumRoomAccountKey == null) {
                        CaliumRoomInviteStore.clear()
                        roomInviteAwaitingSignIn = false
                        CaliumRoomCreateStore.remember(target)
                        roomCreateAwaitingSignIn = true
                        roomCreateAccountSurfaceSeen = false
                        activateTab(AppScreenTab.Settings)
                        navController.navigate(
                            SettingsPageRoute(
                                pageName = "Account",
                                title = accountSettingsTitle,
                            ),
                        ) {
                            launchSingleTop = true
                        }
                    } else {
                        val launchId = CaliumRoomCreateLaunchStore.put(target)
                        navController.navigate(
                            CaliumRoomCreateRoute(launchId = launchId, title = target.animeName),
                        ) {
                            launchSingleTop = true
                        }
                    }
                } finally {
                    roomCreateInFlight = false
                }
            }
        }

        // The player/detail owner calls CaliumRoomCreation.open(...) with the selected
        // title/episode. Only the runtime-owning composition installs the handler, and the
        // account key is part of the key so the installed closure never keeps a stale guest
        // state after sign-in.
        DisposableEffect(ownsAppRuntime, navController, caliumRoomAccountKey) {
            val uninstall = if (ownsAppRuntime && CaliumShellPolicy.caliumSessionEnabled) {
                CaliumRoomCreation.install(::openCaliumRoomCreate)
            } else {
                null
            }
            onDispose { uninstall?.invoke() }
        }

        val onPlay: ContentPlayAction =
            { type, videoId, parentMetaId, parentMetaType, title, logo, poster, background, seasonNumber, episodeNumber, episodeTitle, episodeThumbnail, pauseDescription, resumePositionMs ->
                launchPlaybackWithDownloadPreference(
                    type = type,
                    videoId = videoId,
                    parentMetaId = parentMetaId,
                    parentMetaType = parentMetaType,
                    title = title,
                    logo = logo,
                    poster = poster,
                    background = background,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle,
                    episodeThumbnail = episodeThumbnail,
                    pauseDescription = pauseDescription,
                    resumePositionMs = resumePositionMs,
                    resumeProgressFraction = null,
                    manualSelection = false,
                    startFromBeginning = false,
                )
            }

        val onPlayManually: ContentPlayAction =
            { type, videoId, parentMetaId, parentMetaType, title, logo, poster, background, seasonNumber, episodeNumber, episodeTitle, episodeThumbnail, pauseDescription, resumePositionMs ->
                launchPlaybackWithDownloadPreference(
                    type = type,
                    videoId = videoId,
                    parentMetaId = parentMetaId,
                    parentMetaType = parentMetaType,
                    title = title,
                    logo = logo,
                    poster = poster,
                    background = background,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeTitle = episodeTitle,
                    episodeThumbnail = episodeThumbnail,
                    pauseDescription = pauseDescription,
                    resumePositionMs = resumePositionMs,
                    resumeProgressFraction = null,
                    manualSelection = true,
                    startFromBeginning = false,
                )
            }

        LaunchedEffect(Unit) {
            if (!ownsAppRuntime) return@LaunchedEffect
            PartyRepository.events.collect { event ->
                val message = when (event) {
                    is PartyEvent.MemberJoined -> getString(Res.string.party_member_joined, event.name)
                    is PartyEvent.MemberLeft -> getString(Res.string.party_member_left, event.name)
                    PartyEvent.Removed -> getString(Res.string.party_removed)
                    PartyEvent.Ended -> getString(Res.string.party_ended)
                    is PartyEvent.MediaChanged -> getString(Res.string.party_media_changed, event.media.title)
                    is PartyEvent.ControlChanged -> getString(
                        if (event.hostOnly) Res.string.party_control_host_only else Res.string.party_control_everyone,
                    )
                }
                NuvioToastController.show(message)
            }
        }

        val onCatalogClick: (HomeCatalogSection) -> Unit = { section ->
            val launchId = CatalogLaunchStore.put(
                CatalogLaunch(
                    title = section.title,
                    subtitle = section.subtitle,
                    target = section.target,
                ),
            )
            navController.navigate(
                CatalogRoute(
                    launchId = launchId,
                    title = section.title,
                    subtitle = section.subtitle,
                ),
            )
        }

        val librarySectionSubtitle = when (librarySourceMode) {
            LibrarySourceMode.LOCAL -> stringResource(Res.string.compose_catalog_subtitle_library)
            LibrarySourceMode.TRAKT -> stringResource(Res.string.compose_catalog_subtitle_trakt_library)
            LibrarySourceMode.SIMKL -> stringResource(Res.string.compose_catalog_subtitle_simkl_library)
                                    LibrarySourceMode.MDBLIST -> stringResource(Res.string.library_mdblist_title)
        }

        val resolveLibrarySectionTitle = rememberLibrarySectionTitleResolver()

        val onLibrarySectionViewAllClick: (LibrarySection, LibrarySortOption) -> Unit = { section, sortOption ->
            val sectionTitle = resolveLibrarySectionTitle(section.type, section.displayTitle)
            val launchId = CatalogLaunchStore.put(
                CatalogLaunch(
                    title = sectionTitle,
                    subtitle = librarySectionSubtitle,
                    target = CatalogTarget.Library(
                        contentType = section.items.firstOrNull()?.type ?: "movie",
                        sectionType = section.type,
                        sortOption = sortOption,
                    ),
                ),
            )
            navController.navigate(
                CatalogRoute(
                    launchId = launchId,
                    title = sectionTitle,
                    subtitle = librarySectionSubtitle,
                ),
            )
        }

        fun canPlayContinueWatching(item: ContinueWatchingItem): Boolean =
            item.isCloudLibraryContinueWatchingItem() || playbackAvailability.canPlay(
                type = item.parentMetaType,
                videoId = item.videoId,
                parentMetaId = item.parentMetaId,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber,
            )

        fun canSelectContinueWatchingStreams(item: ContinueWatchingItem): Boolean =
            !item.isCloudLibraryContinueWatchingItem() &&
                playbackAvailability.canStream(item.parentMetaType, item.videoId)

        val openContinueWatching: (ContinueWatchingItem, Boolean, Boolean) -> Unit = { item, manualSelection, startFromBeginning ->
            resumePromptItem = null
            if (item.isCloudLibraryContinueWatchingItem()) {
                coroutineScope.launch {
                    when (
                        val lookup = CloudLibraryRepository.findPlaybackTargetForProgressResult(
                            contentId = item.parentMetaId,
                            videoId = item.videoId,
                        )
                    ) {
                        is CloudLibraryPlaybackTargetLookupResult.Found -> {
                            val launched = launchCloudLibraryFile(
                                item = lookup.target.item,
                                file = lookup.target.file,
                                resumePositionMs = item.resumePositionMs,
                                resumeProgressFraction = item.resumeProgressFraction,
                                startFromBeginning = startFromBeginning,
                            )
                            if (!launched) {
                                NuvioToastController.show(cloudLibraryPlayFailedText)
                            }
                        }

                        CloudLibraryPlaybackTargetLookupResult.Disabled -> {
                            NuvioToastController.show(cloudLibraryPlayDisabledText)
                        }

                        is CloudLibraryPlaybackTargetLookupResult.NotConnected -> {
                            val providerName = lookup.providerName?.takeIf { it.isNotBlank() }
                            NuvioToastController.show(
                                providerName?.let { name ->
                                    getString(Res.string.cloud_library_play_provider_not_connected, name)
                                }
                                    ?: cloudLibraryPlayNotConnectedText,
                            )
                        }

                        CloudLibraryPlaybackTargetLookupResult.NotFound -> {
                            NuvioToastController.show(cloudLibraryPlayFailedText)
                        }
                    }
                }
            } else {
                launchPlaybackWithDownloadPreference(
                    type = item.parentMetaType,
                    videoId = item.videoId,
                    parentMetaId = item.parentMetaId,
                    parentMetaType = item.parentMetaType,
                    title = item.title,
                    logo = item.logo,
                    poster = item.poster,
                    background = item.background,
                    seasonNumber = item.seasonNumber,
                    episodeNumber = item.episodeNumber,
                    episodeTitle = item.episodeTitle,
                    episodeThumbnail = item.episodeThumbnail,
                    pauseDescription = item.pauseDescription,
                    resumePositionMs = item.resumePositionMs,
                    resumeProgressFraction = item.resumeProgressFraction,
                    manualSelection = manualSelection,
                    startFromBeginning = startFromBeginning,
                )
            }
        }

        val onContinueWatchingClick: (ContinueWatchingItem) -> Unit = { item ->
            if (
                !item.isCloudLibraryContinueWatchingItem() &&
                continueWatchingPreferencesUiState.clickAction.opensDetails(item)
            ) {
                navController.navigate(
                    DetailRoute(
                        type = item.parentMetaType,
                        id = item.parentMetaId,
                        title = item.title,
                    ),
                )
            } else {
                openContinueWatching(item, false, false)
            }
        }

        val onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit = { item ->
            openContinueWatching(item, false, true)
        }

        val onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit = { item ->
            openContinueWatching(item, true, false)
        }

        val onContinueWatchingRemove: (ContinueWatchingItem) -> Unit = { item ->
            continueWatchingDisintegrationRequests.arm(continueWatchingItemKey(item))
            if (item.isNextUp) {
                ContinueWatchingPreferencesRepository.addDismissedNextUpKey(
                    nextUpDismissKey(
                        item.parentMetaId,
                        item.nextUpSeedSeasonNumber,
                        item.nextUpSeedEpisodeNumber,
                    ),
                )
            } else {
                WatchProgressRepository.removeProgress(contentId = item.parentMetaId)
            }
        }

        val onContinueWatchingMarkWatched: (ContinueWatchingItem) -> Unit = { item ->
            continueWatchingDisintegrationRequests.arm(continueWatchingItemKey(item))
            WatchingActions.markContinueWatchingWatched(item)
        }

        val onContinueWatchingLongPress: (ContinueWatchingItem) -> Unit = { item ->
            hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
            val zoomAnchor = PosterZoomAnchorHolder.consume()
            selectedContinueWatchingZoomAnchor = zoomAnchor
            selectedContinueWatchingForActions = item
        }

        AppUpdaterHost(
            controller = appUpdaterController,
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.nuvio.colors.background),
            ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (selectedPosterActionTarget != null || selectedContinueWatchingZoomAnchor != null) {
                            Modifier.hazeSource(state = posterOverlayHazeState)
                        } else {
                            Modifier
                        },
                    )
                    .background(MaterialTheme.nuvio.colors.background),
            ) {
            val verticalBarPadding = LocalVerticalBarPadding.current
            // Keep the whole playback flow edge-to-edge. During the player exit frame the top
            // route is already the room/stream destination, but the player (and its HUD) is
            // still composing, so applying the shell's vertical-bar padding there would shrink
            // the HUD to the player/video bounds.
            val drawsUnderVerticalBar = playbackFlowKeepsLandscape ||
                visiblePlayerEntries > 0 ||
                currentRoute.drawsUnderVerticalBar(selectedTab)
            SharedTransitionLayout {
                CompositionLocalProvider(
                    LocalPosterClickAnchor provides if (posterNavigationEnabled) posterNavigation::prepare else null,
                    LocalUseNativeNavigation provides useNativeNavigation,
                    LocalNativeNavigationBarHidden provides (currentRoute?.hidesNavigationBar == true),
                    LocalVerticalBarPadding provides if (drawsUnderVerticalBar) verticalBarPadding else PaddingValues(),
                ) {
                NavDisplay(
                    backStack = navBackStack,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(if (drawsUnderVerticalBar) PaddingValues() else verticalBarPadding),
                    onBack = { navController.popBackStack() },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator<NavKey>(),
                        routeDisposalDecorator,
                    ),
                    sharedTransitionScope = this@SharedTransitionLayout,
                    entryProvider = entryProvider<NavKey> {
                entry<TabsRoute> {
                    MainTabsDestination(
                        selectedTab = selectedTab,
                        initialHomeReady = initialHomeReady,
                        rootRouteActive = currentRoute is TabsRoute,
                        useTabletFloatingTabBar = useTabletFloatingTabBar,
                        useNativeNavigation = useNativeNavigation,
                        useNativeTabBar = useNativeTabBar,
                        liquidGlassNativeTabBarSupported = liquidGlassNativeTabBarSupported,
                        liquidGlassNativeTabBarEnabled = liquidGlassNativeTabBarEnabled,
                        requests = remember(
                            homeScrollToTopRequests,
                            searchScrollToTopRequests,
                            libraryScrollToTopRequests,
                            settingsRootActionRequests,
                        ) {
                            AppTabRequests(
                                homeScrollToTopRequests = homeScrollToTopRequests,
                                searchScrollToTopRequests = searchScrollToTopRequests,
                                libraryScrollToTopRequests = libraryScrollToTopRequests,
                                settingsRootActionRequests = settingsRootActionRequests,
                            )
                        },
                        state = remember(
                            searchListState,
                            appContentGeneration,
                            activeProfileIndex,
                            searchFocusRequestCount,
                            currentRoute is TabsRoute,
                            libraryDisintegrationRequests.current,
                            continueWatchingDisintegrationRequests.current,
                            requestedSettingsPageName,
                            caliumSocialUnreadCount,
                        ) {
                            AppTabState(
                                searchListState = searchListState,
                                homeContentGeneration = appContentGeneration,
                                profileId = activeProfileIndex,
                                searchFocusRequestCount = searchFocusRequestCount,
                                rootActionsEnabled = currentRoute is TabsRoute,
                                animateHomeCollectionGifs = currentRoute is TabsRoute,
                                libraryDisintegrationRequest = libraryDisintegrationRequests.current,
                                continueWatchingDisintegrationRequest = continueWatchingDisintegrationRequests.current,
                                requestedSettingsPageName = requestedSettingsPageName,
                                socialUnreadCount = caliumSocialUnreadCount,
                            )
                        },
                        actions = { isTabletLayout ->
                            AppTabActions(
                                onCatalogClick = onCatalogClick,
                                onPosterClick = navController::openPreview,
                                onPosterLongClick = { meta ->
                                    openPosterActions(PosterActionTarget(preview = meta))
                                },
                                onLibraryPosterClick = { item ->
                                    navController.navigate(
                                        DetailRoute(type = item.type, id = item.id, title = item.name),
                                    )
                                },
                                onLibraryPosterLongClick = { item, section ->
                                    openPosterActions(
                                        PosterActionTarget(
                                            preview = item.toMetaPreview(),
                                            libraryItem = item,
                                            libraryListKey = section.type,
                                        ),
                                    )
                                },
                                onLibrarySectionViewAllClick = onLibrarySectionViewAllClick,
                                onLibraryHistoryResume = { entry ->
                                    openContinueWatching(
                                        entry.toContinueWatchingItem(),
                                        false,
                                        !entry.isResumable,
                                    )
                                },
                                onCaliumListClick = { listId ->
                                    caliumListId(listId)?.let { valid ->
                                        navController.navigate(
                                            CaliumListRoute(listId = valid),
                                        ) {
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                onCloudFilePlay = { item, file ->
                                    coroutineScope.launch {
                                        val resumeItem = WatchProgressRepository
                                            .progressForVideo(
                                                videoId = item.playbackVideoId(file),
                                                parentMetaId = item.id,
                                            )
                                            ?.takeIf { it.isResumable }
                                            ?.toContinueWatchingItem()
                                        if (
                                            !launchCloudLibraryFile(
                                                item = item,
                                                file = file,
                                                resumePositionMs = resumeItem?.resumePositionMs,
                                                resumeProgressFraction = resumeItem?.resumeProgressFraction,
                                            )
                                        ) {
                                            NuvioToastController.show(cloudLibraryPlayFailedText)
                                        }
                                    }
                                },
                                onConnectCloudClick = {
                                    if (useNativeNavigation && !isTabletLayout) {
                                        activateTab(AppScreenTab.Settings)
                                        navController.navigate(
                                            SettingsPageRoute(
                                                pageName = "Debrid",
                                                title = debridSettingsTitle,
                                            )
                                        )
                                    } else {
                                        requestedSettingsPageName = "Debrid"
                                        activateTab(AppScreenTab.Settings)
                                    }
                                },
                                onDownloadsClick = { navController.navigate(DownloadsRoute(downloadsTitle)) },
                                onListsClick = if (
                                    CaliumShellPolicy.caliumSessionEnabled &&
                                    caliumRoomAccountKey != null
                                ) {
                                    { showCaliumListsDialog = true }
                                } else {
                                    null
                                },
                                onHomeProfileClick = if (CaliumShellPolicy.caliumSessionEnabled) {
                                    {
                                        val username = caliumAccountUsername
                                        if (username != null) {
                                            navController.navigate(
                                                CaliumProfileRoute(username = username),
                                            ) {
                                                launchSingleTop = true
                                            }
                                        } else {
                                            requestedSettingsPageName = "Account"
                                            activateTab(AppScreenTab.Settings)
                                        }
                                    }
                                } else {
                                    null
                                },
                                homeProfileLabel = caliumAccountUsername?.let { "@$it" }
                                    ?: accountSettingsTitle,
                                // Social is a root tab now; the Home chip and the Settings row
                                // would be duplicate doors to the same destination.
                                onHomeSocialClick = null,
                                onCalendarClick = if (CaliumShellPolicy.caliumSessionEnabled) {
                                    {
                                        navController.navigate(CaliumCalendarRoute) {
                                            launchSingleTop = true
                                        }
                                    }
                                } else {
                                    null
                                },
                                onContinueWatchingClick = onContinueWatchingClick,
                                onContinueWatchingLongPress = onContinueWatchingLongPress,
                                onSwitchProfile = onSwitchProfile,
                                onSettingsPageClick = if (useNativeNavigation && !isTabletLayout) {
                                    { pageName, title ->
                                        navController.navigate(SettingsPageRoute(pageName, title))
                                    }
                                } else {
                                    null
                                },
                                onHomescreenSettingsClick = { navController.navigate(HomescreenSettingsRoute(homescreenSettingsTitle)) },
                                onMetaScreenSettingsClick = { navController.navigate(MetaScreenSettingsRoute(metaScreenSettingsTitle)) },
                                onContinueWatchingSettingsClick = { navController.navigate(ContinueWatchingSettingsRoute(continueWatchingSettingsTitle)) },
                                onAddonsSettingsClick = { navController.navigate(AddonsSettingsRoute(addonsSettingsTitle)) },
                                onPluginsSettingsClick = {
                                    if (AppFeaturePolicy.pluginsEnabled) {
                                        navController.navigate(PluginsSettingsRoute(pluginsSettingsTitle))
                                    }
                                },
                                onAccountSettingsClick = { navController.navigate(AccountSettingsRoute(accountSettingsTitle)) },
                                onSocialSettingsClick = null,
                                onSupportersContributorsSettingsClick = {
                                    if (AppFeaturePolicy.supportersContributorsPageEnabled) {
                                        navController.navigate(SupportersContributorsSettingsRoute(supportersSettingsTitle))
                                    }
                                },
                                onLicensesAttributionsSettingsClick = {
                                    navController.navigate(LicensesAttributionsSettingsRoute(licensesSettingsTitle))
                                },
                                onCheckForUpdatesClick = if (AppFeaturePolicy.inAppUpdaterEnabled) {
                                    {
                                        appUpdaterController.checkForUpdates(
                                            force = true,
                                            showNoUpdateFeedback = true,
                                        )
                                    }
                                } else {
                                    null
                                },
                                onTestUpdateBannerClick = if (
                                    AppFeaturePolicy.inAppUpdaterEnabled && AppUpdaterPlatform.isDebugBuild
                                ) {
                                    appUpdaterController::showDebugTestUpdate
                                } else {
                                    null
                                },
                                onCollectionsSettingsClick = { navController.navigate(CollectionsRoute(collectionsTitle)) },
                                onWatchPartySettingsClick = { navController.navigate(PartyRoute(title = watchPartyTitle)) },
                                onFolderClick = { collectionId, folderId ->
                                    val folderTitle = CollectionRepository.collections.value
                                        .firstOrNull { it.id == collectionId }
                                        ?.folders
                                        ?.firstOrNull { it.id == folderId }
                                        ?.title
                                        .orEmpty()
                                    navController.navigate(
                                        FolderDetailRoute(
                                            collectionId = collectionId,
                                            folderId = folderId,
                                            title = folderTitle.ifBlank { collectionsTitle },
                                        )
                                    )
                                },
                                onRequestedSettingsPageConsumed = {
                                    requestedSettingsPageName = null
                                },
                                onInitialHomeContentRendered = { initialHomeReady = true },
                            )
                        },
                        onBack = {
                            // A peer root tab: back at the Social root leaves the app, like Home,
                            // instead of teleporting to Home. Other tabs keep the existing
                            // "back returns Home" behavior.
                            when (selectedTab) {
                                AppScreenTab.Home,
                                AppScreenTab.Social,
                                -> showExitConfirmation = !showExitConfirmation

                                else -> activateTab(AppScreenTab.Home)
                            }
                        },
                        onTabSelected = ::handleRootTabClick,
                        socialTabContent = socialTabContent,
                    )
                }
                entry<DetailRoute> { route ->
                    DetailsDestination(
                        route = route,
                        navController = navController,
                        onPlay = onPlay,
                        onPlayManually = onPlayManually,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = LocalNavAnimatedContentScope.current,
                    )
                }
                entry<PersonDetailRoute> { route ->
                    PersonDestination(
                        route = route,
                        navController = navController,
                        sharedTransitionScope = this@SharedTransitionLayout,
                        animatedVisibilityScope = LocalNavAnimatedContentScope.current,
                    )
                }
                entry<EntityBrowseRoute> { route ->
                    EntityDestination(route = route, navController = navController)
                }
                entry<StreamRoute> { route ->
                    StreamDestination(
                        route = route,
                        onLandscapeLoadingChanged = { visible ->
                            if (currentRoute == route) streamLandscapeLoadingVisible = visible
                        },
                        navController = navController,
                        p2pEnabled = p2pSettingsUiState.p2pEnabled,
                        openExternalPlayback = ::openExternalPlayback,
                        openExternalStreamUrl = ::openExternalStreamUrl,
                    )
                }
                entry<PlayerRoute>(
                    metadata = if (isIos) {
                        NavDisplay.transitionSpec {
                            fadeIn(animationSpec = tween(220)) togetherWith
                                fadeOut(animationSpec = tween(220))
                        } + NavDisplay.popTransitionSpec {
                            fadeIn(animationSpec = tween(220)) togetherWith
                                fadeOut(animationSpec = tween(220))
                        }
                    } else {
                        emptyMap()
                    },
                ) { route ->
                    if (!isIos) {
                        DisposableEffect(route) {
                            visiblePlayerEntries += 1
                            onDispose { visiblePlayerEntries -= 1 }
                        }
                    }
                    PlayerDestination(
                        route = route,
                        navController = navController,
                        externalPlayerId = playerSettingsUiState.externalPlayerId,
                        externalPlayerNotConfiguredText = externalPlayerNotConfiguredText,
                        externalPlayerFailedText = externalPlayerFailedText,
                        onExternalPlayerLaunch = { launch -> lastExternalPlayerLaunch = launch },
                        launchExternalPlayer = launchExternalPlayer,
                        openExternalStreamUrl = ::openExternalStreamUrl,
                        onOpenPartyMedia = ::openPartyMedia,
                    )
                }
                entry<CatalogRoute> { route ->
                    CatalogDestination(
                        route = route,
                        navController = navController,
                        onPosterLongClick = openPosterActions,
                    )
                }
                entry<HomescreenSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        HomescreenSettingsScreen(onBack = onBack)
                    }
                }
                entry<MetaScreenSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        MetaScreenSettingsScreen(onBack = onBack)
                    }
                }
                entry<ContinueWatchingSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        ContinueWatchingSettingsScreen(onBack = onBack)
                    }
                }
                entry<SettingsPageRoute> { route ->
                    SettingsRootDestination(
                        route = route,
                        navController = navController,
                        useNativeNavigation = useNativeNavigation,
                        collectionsTitle = collectionsTitle,
                        onCheckForUpdates = if (AppFeaturePolicy.inAppUpdaterEnabled) {
                            { appUpdaterController.checkForUpdates(force = true, showNoUpdateFeedback = true) }
                        } else null,
                        onTestUpdateBanner = if (
                            AppFeaturePolicy.inAppUpdaterEnabled && AppUpdaterPlatform.isDebugBuild
                        ) appUpdaterController::showDebugTestUpdate else null,
                    )
                }
                entry<DownloadsRoute> { route ->
                    DownloadsDestination(
                        route = route,
                        navController = navController,
                        useNativeNavigation = useNativeNavigation,
                        onOpenDownload = ::openDownloadedItem,
                    )
                }
                entry<DownloadShowRoute> { route ->
                    DownloadShowDestination(
                        route = route,
                        navController = navController,
                        onOpenDownload = ::openDownloadedItem,
                    )
                }
                entry<AddonsSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        AddonsSettingsScreen(onBack = onBack)
                    }
                }
                if (AppFeaturePolicy.pluginsEnabled) {
                    entry<PluginsSettingsRoute> { route ->
                        SettingsDestination(route, navController) { onBack ->
                            PluginsSettingsScreen(onBack = onBack)
                        }
                    }
                }
                entry<PartyRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        PartyScreen(
                            initialCode = route.code,
                            onBack = onBack,
                            onWatch = ::openPartyMedia,
                        )
                    }
                }
                if (CaliumShellPolicy.caliumSessionEnabled) {
                    entry<CaliumRoomRoute> { route ->
                        val onBack = rememberGuardedPopBackStack(navController, route)
                        val roomRepository = caliumRoomRepository
                        if (roomRepository == null) {
                            LaunchedEffect(route) { onBack() }
                        } else {
                            CaliumRoomScreen(
                                repository = roomRepository,
                                initialCode = route.code,
                                createRequest = null,
                                onBack = onBack,
                                onWatch = ::openCaliumRoomPlayback,
                                caliumOrigin = CaliumRuntimeHolder.current?.environment?.apiOrigin,
                            )
                        }
                    }
                    entry<CaliumRoomCreateRoute> { route ->
                        val onBack = rememberGuardedPopBackStack(navController, route)
                        val roomRepository = caliumRoomRepository
                        // One-shot payload: a restored route after process death has no target and
                        // closes instead of creating a duplicate room. A configuration change
                        // after creation keeps the repository's already-joined room.
                        val target = remember(route.launchId) {
                            CaliumRoomCreateLaunchStore.take(route.launchId)
                        }
                        val existingRoom = roomRepository?.state?.value?.room
                        if (roomRepository == null || (target == null && existingRoom == null)) {
                            LaunchedEffect(route) { onBack() }
                        } else {
                            CaliumRoomScreen(
                                repository = roomRepository,
                                initialCode = "",
                                createRequest = target?.toCaliumRoomCreateRequest(),
                                onBack = onBack,
                                onWatch = ::openCaliumRoomPlayback,
                                caliumOrigin = CaliumRuntimeHolder.current?.environment?.apiOrigin,
                                createStartPositionMs = target?.startPositionMs,
                                createAccountKey = caliumRoomAccountKey,
                            )
                        }
                    }
                    entry<CaliumSocialRoute> { route ->
                        val onBack = rememberGuardedPopBackStack(navController, route)
                        val socialSession = caliumSocialSession
                        if (socialSession == null) {
                            LaunchedEffect(route) { onBack() }
                        } else {
                            CaliumSocialScreen(
                                repository = socialSession.social,
                                onBack = onBack,
                                onOpenRooms = {
                                    navController.navigate(CaliumRoomRoute()) {
                                        launchSingleTop = true
                                    }
                                },
                                onJoinRoom = { code ->
                                    navController.navigate(CaliumRoomRoute(code = code)) {
                                        launchSingleTop = true
                                    }
                                },
                                openProfile = { username ->
                                    caliumProfileUsername(username)?.let { valid ->
                                        navController.navigate(
                                            CaliumProfileRoute(username = valid),
                                        ) {
                                            launchSingleTop = true
                                        }
                                    }
                                },
                            )
                        }
                    }
                    entry<CaliumProfileRoute> { route ->
                        val onBack = rememberGuardedPopBackStack(navController, route)
                        val socialSession = caliumSocialSession
                        val username = caliumProfileUsername(route.username)
                        if (socialSession == null || username == null) {
                            LaunchedEffect(route) { onBack() }
                        } else {
                            key(socialSession) {
                                CaliumPublicProfileScreen(
                                    repository = socialSession.social,
                                    username = username,
                                    onBack = onBack,
                                    openProfile = { other ->
                                        caliumProfileUsername(other)?.let { valid ->
                                            if (valid != username) {
                                                navController.navigate(
                                                    CaliumProfileRoute(username = valid),
                                                ) {
                                                    launchSingleTop = true
                                                }
                                            }
                                        }
                                    },
                                    openList = { listId ->
                                        caliumListId(listId)?.let { valid ->
                                            navController.navigate(CaliumListRoute(listId = valid)) {
                                                launchSingleTop = true
                                            }
                                        }
                                    },
                                    openAnime = { animeId ->
                                        caliumAnimeContentId(animeId)?.let { contentId ->
                                            navController.navigate(
                                                DetailRoute(type = "series", id = contentId),
                                            ) {
                                                launchSingleTop = true
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                    entry<CaliumListRoute> { route ->
                        val onBack = rememberGuardedPopBackStack(navController, route)
                        val socialSession = caliumSocialSession
                        val listId = caliumListId(route.listId)
                        if (socialSession == null || listId == null) {
                            LaunchedEffect(route) { onBack() }
                        } else {
                            key(socialSession) {
                                CaliumPublicListScreen(
                                    repository = socialSession.social,
                                    listId = listId,
                                    onBack = onBack,
                                    openAnime = { animeId ->
                                        caliumAnimeContentId(animeId)?.let { contentId ->
                                            navController.navigate(
                                                DetailRoute(type = "series", id = contentId),
                                            ) {
                                                launchSingleTop = true
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                    entry<CaliumCalendarRoute> { route ->
                        val onBack = rememberGuardedPopBackStack(navController, route)
                        CaliumCalendarScreen(
                            onBack = onBack,
                            onOpenDetail = navController::openPreview,
                        )
                    }
                }
                entry<AccountSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        AccountSettingsScreen(onBack = onBack)
                    }
                }
                entry<SupportersContributorsSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        if (AppFeaturePolicy.supportersContributorsPageEnabled) {
                            SupportersContributorsSettingsScreen(onBack = onBack)
                        } else {
                            LaunchedEffect(Unit) { onBack() }
                        }
                    }
                }
                entry<LicensesAttributionsSettingsRoute> { route ->
                    SettingsDestination(route, navController) { onBack ->
                        LicensesAttributionsSettingsScreen(onBack = onBack)
                    }
                }
                entry<CollectionsRoute> { route ->
                    CollectionsDestination(
                        route = route,
                        navController = navController,
                        newCollectionTitle = newCollectionTitle,
                    )
                }
                entry<CollectionEditorRoute> { route ->
                    CollectionEditorDestination(
                        route = route,
                        navController = navController,
                        useNativeNavigation = useNativeNavigation,
                    )
                }
                entry<CollectionEditorPageRoute> { route ->
                    CollectionEditorPageDestination(
                        route = route,
                        navController = navController,
                    )
                }
                entry<FolderDetailRoute> { route ->
                    FolderDestination(
                        route = route,
                        navController = navController,
                        onCatalogClick = onCatalogClick,
                    )
                }
                    }.let { provider ->
                        { key ->
                            routeDisposalDecorator.register(
                                key = key,
                                entry = if (posterNavigationEnabled) {
                                    posterNavigationEntry(key, provider(key), posterNavigation)
                                } else {
                                    provider(key)
                                },
                            )
                        }
                    },
                )
                }
            }
            }

            selectedPosterActionTarget?.let { posterActionTarget ->
                key(posterActionTarget) {
                    val preview = posterActionTarget.preview
                    val isSaved = LibraryRepository.isSaved(preview.id, preview.type)
                    val isWatched = WatchingState.isPosterWatched(
                        watchedKeys = watchedUiState.watchedKeys,
                        item = preview,
                        fullyWatchedSeriesKeys = fullyWatchedSeriesKeys,
                    )
                    val removesFromLibrary = isSaved &&
                        (posterActionTarget.libraryItem != null || !isRemoteLibrarySource)
                    NuvioPosterZoomActionOverlay(
                        imageUrl = selectedPosterAnchor?.imageUrl ?: preview.poster,
                        title = preview.name,
                        subtitle = preview.releaseInfo
                            ?.takeIf { it.isNotBlank() }
                            ?.let { formatReleaseDateForDisplay(it) }
                            ?: preview.type.replaceFirstChar { char ->
                                if (char.isLowerCase()) char.titlecase() else char.toString()
                            },
                        isWatched = isWatched,
                        anchor = selectedPosterAnchor,
                        actions = listOf(
                            PosterZoomOverlayAction(
                                icon = if (isSaved) Icons.Default.DeleteOutline else Icons.Default.Add,
                                label = if (isSaved) {
                                    stringResource(Res.string.hero_remove_from_library)
                                } else {
                                    stringResource(Res.string.hero_add_to_library)
                                },
                                isDestructive = removesFromLibrary,
                                exitAnimation = if (removesFromLibrary && !isRemoteLibrarySource) {
                                    PosterZoomOverlayExitAnimation.DISINTEGRATE
                                } else {
                                    PosterZoomOverlayExitAnimation.COLLAPSE
                                },
                                onSelected = {
                                    val libraryItem = posterActionTarget.libraryItem
                                        ?: preview.toLibraryItem(savedAtEpochMs = 0L)
                                    if (posterActionTarget.libraryItem != null) {
                                        val animationKey = posterActionTarget.libraryListKey
                                            ?.let { listKey -> librarySectionItemKey(listKey, libraryItem) }
                                        if (isRemoteLibrarySource) {
                                            coroutineScope.launch {
                                                val listKey = posterActionTarget.libraryListKey
                                                val removeMembership: suspend (Set<TrackingProviderId>) ->
                                                    TrackingMembershipApplyResult = { confirmedProviders ->
                                                    if (listKey.isNullOrBlank()) {
                                                        val currentMembership = LibraryRepository.getMembershipSnapshot(libraryItem)
                                                        LibraryRepository.applyMembershipChanges(
                                                            item = libraryItem,
                                                            desiredMembership = currentMembership.mapValues { false },
                                                            confirmedRemovalProviders = confirmedProviders,
                                                        )
                                                    } else {
                                                        LibraryRepository.removeFromList(
                                                            item = libraryItem,
                                                            listKey = listKey,
                                                            confirmedRemovalProviders = confirmedProviders,
                                                        )
                                                    }
                                                }
                                                val removeMembershipWithAnimation:
                                                    suspend (Set<TrackingProviderId>) -> TrackingMembershipApplyResult =
                                                    { confirmedProviders ->
                                                        val request = if (removesFromLibrary) {
                                                            animationKey?.let(libraryDisintegrationRequests::arm)
                                                        } else {
                                                            null
                                                        }
                                                        try {
                                                            removeMembership(confirmedProviders).also { result ->
                                                                if (result.requiresRemovalConfirmation && request != null) {
                                                                    libraryDisintegrationRequests.cancel(request)
                                                                }
                                                            }
                                                        } catch (error: Throwable) {
                                                            request?.let(libraryDisintegrationRequests::cancel)
                                                            throw error
                                                        }
                                                    }
                                                executeTrackingMembershipOperation(
                                                    operation = { removeMembershipWithAnimation(emptySet()) },
                                                    onSuccess = { result ->
                                                        if (result.requiresRemovalConfirmation) {
                                                            pendingTrackingRemoval = PendingTrackingMembershipRemoval(
                                                                itemTitle = libraryItem.name,
                                                                confirmations = result.requiredRemovalConfirmations,
                                                                retry = removeMembershipWithAnimation,
                                                                onApplied = {},
                                                                onFailure = { error ->
                                                                    NuvioToastController.show(
                                                                        error.message
                                                                            ?: trackingListsUpdateFailedMessage,
                                                                    )
                                                                },
                                                            )
                                                        }
                                                    },
                                                    onFailure = { error ->
                                                        NuvioToastController.show(
                                                            error.message ?: trackingListsUpdateFailedMessage,
                                                        )
                                                    },
                                                )
                                            }
                                        } else {
                                            if (removesFromLibrary) {
                                                animationKey?.let(libraryDisintegrationRequests::arm)
                                            }
                                            LibraryRepository.remove(libraryItem.id)
                                        }
                                    } else {
                                        if (!isRemoteLibrarySource) {
                                            LibraryRepository.toggleLocalSaved(libraryItem)
                                        } else {
                                            pickerItem = libraryItem
                                            pickerTitle = preview.name
                                            pickerTabs = LibraryRepository.libraryListTabs(libraryItem)
                                            pickerMembership = pickerTabs.associate { it.key to false }
                                            pickerPending = true
                                            pickerError = null
                                            showLibraryListPicker = true
                                            coroutineScope.launch {
                                                runCatching {
                                                    val snapshot = LibraryRepository.getMembershipSnapshot(libraryItem)
                                                    val tabs = LibraryRepository.libraryListTabs(libraryItem)
                                                    pickerTabs = tabs
                                                    pickerMembership = tabs.associate { tab ->
                                                        tab.key to (snapshot[tab.key] == true)
                                                    }
                                                }.onFailure { error ->
                                                    pickerError = error.message ?: getString(Res.string.trakt_lists_load_failed)
                                                }
                                                pickerPending = false
                                            }
                                        }
                                    }
                                },
                            ),
                            PosterZoomOverlayAction(
                                icon = if (isWatched) Icons.Default.CheckCircle else Icons.Default.CheckCircleOutline,
                                label = if (isWatched) {
                                    stringResource(Res.string.hero_mark_unwatched)
                                } else {
                                    stringResource(Res.string.hero_mark_watched)
                                },
                                onSelected = {
                                    coroutineScope.launch {
                                        WatchingActions.togglePosterWatched(preview)
                                    }
                                },
                            ),
                        ),
                        hazeState = posterOverlayHazeState,
                        onDismissed = {
                            selectedPosterActionTarget = null
                            selectedPosterAnchor = null
                        },
                    )
                }
            }

            selectedContinueWatchingForActions?.let { item ->
                selectedContinueWatchingZoomAnchor?.let { anchor ->
                    key(item.videoId, anchor) {
                        val showManualPlayOption = streamAutoPlayEnabled && canSelectContinueWatchingStreams(item)
                        val showDetailsOption = !item.isCloudLibraryContinueWatchingItem()
                        NuvioPosterZoomActionOverlay(
                            imageUrl = cloudLibraryDisplayArtworkUrl(anchor.imageUrl ?: item.poster ?: item.imageUrl),
                            title = item.title,
                            subtitle = localizedContinueWatchingSubtitle(item),
                            blurred = item.shouldBlurContinueWatchingArtwork(
                                blurUnwatchedEpisodes = continueWatchingPreferencesUiState.blurNextUp,
                                useEpisodeThumbnails = continueWatchingPreferencesUiState.useEpisodeThumbnails,
                                artworkUrl = anchor.imageUrl ?: item.poster ?: item.imageUrl,
                            ),
                            depthSurface = NuvioCardDepthSurface.ContinueWatching,
                            anchor = anchor,
                            actions = buildList {
                                if (showDetailsOption) {
                                    add(
                                        PosterZoomOverlayAction(
                                            icon = Icons.Default.Info,
                                            label = stringResource(Res.string.cw_action_go_to_details),
                                            onSelected = {
                                                navController.navigate(
                                                    DetailRoute(
                                                        type = item.parentMetaType,
                                                        id = item.parentMetaId,
                                                        title = item.title,
                                                    ),
                                                )
                                            },
                                        ),
                                    )
                                }
                                if (showManualPlayOption) {
                                    add(
                                        PosterZoomOverlayAction(
                                            icon = Icons.Default.PlayArrow,
                                            label = stringResource(Res.string.play_manually),
                                            onSelected = { onContinueWatchingPlayManually(item) },
                                        ),
                                    )
                                }
                                if (!item.isNextUp && canPlayContinueWatching(item)) {
                                    add(
                                        PosterZoomOverlayAction(
                                            icon = Icons.Default.Replay,
                                            label = stringResource(Res.string.cw_action_start_from_beginning),
                                            onSelected = { onContinueWatchingStartFromBeginning(item) },
                                        ),
                                    )
                                }
                                if (item.canMarkWatched()) {
                                    add(
                                        PosterZoomOverlayAction(
                                            icon = Icons.Default.CheckCircle,
                                            label = stringResource(Res.string.hero_mark_watched),
                                            onSelected = { onContinueWatchingMarkWatched(item) },
                                        ),
                                    )
                                }
                                add(
                                    PosterZoomOverlayAction(
                                        icon = Icons.Default.DeleteOutline,
                                        label = stringResource(Res.string.cw_action_remove),
                                        isDestructive = true,
                                        onSelected = { onContinueWatchingRemove(item) },
                                    ),
                                )
                            },
                            hazeState = posterOverlayHazeState,
                            onDismissed = {
                                selectedContinueWatchingForActions = null
                                selectedContinueWatchingZoomAnchor = null
                            },
                        )
                    }
                }
            }

            NuvioContinueWatchingActionSheet(
                item = selectedContinueWatchingForActions.takeIf { selectedContinueWatchingZoomAnchor == null },
                showManualPlayOption = streamAutoPlayEnabled &&
                    selectedContinueWatchingForActions?.let(::canSelectContinueWatchingStreams) == true,
                showDetailsOption = selectedContinueWatchingForActions?.isCloudLibraryContinueWatchingItem() != true,
                onDismiss = { selectedContinueWatchingForActions = null },
                onOpenDetails = {
                    selectedContinueWatchingForActions?.let { item ->
                        navController.navigate(
                            DetailRoute(
                                type = item.parentMetaType,
                                id = item.parentMetaId,
                                title = item.title,
                            ),
                        )
                    }
                },
                onStartFromBeginning = selectedContinueWatchingForActions
                    ?.takeIf { !it.isNextUp && canPlayContinueWatching(it) }
                    ?.let { item -> { onContinueWatchingStartFromBeginning(item) } },
                onPlayManually = selectedContinueWatchingForActions
                    ?.let { item -> { onContinueWatchingPlayManually(item) } },
                onMarkWatched = selectedContinueWatchingForActions
                    ?.takeIf { it.canMarkWatched() }
                    ?.let { item -> { onContinueWatchingMarkWatched(item) } },
                onRemove = {
                    selectedContinueWatchingForActions?.let(onContinueWatchingRemove)
                },
            )

            TrackingListPickerDialog(
                visible = showLibraryListPicker,
                title = pickerTitle,
                tabs = pickerTabs,
                membership = pickerMembership,
                isPending = pickerPending,
                errorMessage = pickerError,
                onToggle = { listKey ->
                    pickerMembership = toggleTrackingLibraryMembership(
                        tabs = pickerTabs,
                        membership = pickerMembership,
                        key = listKey,
                    )
                },
                onDismiss = {
                    if (!pickerPending) {
                        showLibraryListPicker = false
                        pickerItem = null
                        pickerError = null
                    }
                },
                onSave = {
                    val item = pickerItem ?: return@TrackingListPickerDialog
                    coroutineScope.launch {
                        pickerPending = true
                        pickerError = null
                        val desiredMembership = pickerMembership.toMap()
                        val applyMembership: suspend (Set<TrackingProviderId>) ->
                            TrackingMembershipApplyResult = { confirmedProviders ->
                            LibraryRepository.applyMembershipChanges(
                                item = item,
                                desiredMembership = desiredMembership,
                                confirmedRemovalProviders = confirmedProviders,
                            )
                        }
                        val completeMembershipUpdate: suspend (TrackingMembershipApplyResult) -> Unit = { result ->
                            showTrackingMembershipRewriteFeedback(result)
                            showLibraryListPicker = false
                            pickerItem = null
                            pickerError = null
                        }
                        executeTrackingMembershipOperation(
                            operation = { applyMembership(emptySet()) },
                            onSuccess = { result ->
                                if (result.requiresRemovalConfirmation) {
                                    pendingTrackingRemoval = PendingTrackingMembershipRemoval(
                                        itemTitle = item.name,
                                        confirmations = result.requiredRemovalConfirmations,
                                        retry = applyMembership,
                                        onApplied = completeMembershipUpdate,
                                        onFailure = { error ->
                                            pickerError = error.message ?: trackingListsUpdateFailedMessage
                                        },
                                    )
                                } else {
                                    completeMembershipUpdate(result)
                                }
                            },
                            onFailure = { error ->
                                pickerError = error.message ?: trackingListsUpdateFailedMessage
                            },
                        )
                        pickerPending = false
                    }
                },
            )

            TrackingMembershipRemovalConfirmationHost(
                pending = pendingTrackingRemoval,
                onPendingChange = { pendingTrackingRemoval = it },
            )

            if (showCaliumListsDialog) {
                CaliumListsDialog(
                    onDismiss = { showCaliumListsDialog = false },
                    onOpenList = { listId ->
                        caliumListId(listId)?.let { valid ->
                            showCaliumListsDialog = false
                            navController.navigate(
                                CaliumListRoute(listId = valid),
                            ) {
                                launchSingleTop = true
                            }
                        }
                    },
                )
            }

            NuvioStatusModal(
                title = stringResource(Res.string.app_exit_title),
                message = stringResource(Res.string.app_exit_message),
                isVisible = showExitConfirmation,
                confirmText = stringResource(Res.string.action_yes),
                dismissText = stringResource(Res.string.action_no),
                onConfirm = {
                    showExitConfirmation = false
                    platformExitApp()
                },
                onDismiss = {
                    showExitConfirmation = false
                },
            )

            androidx.compose.animation.AnimatedVisibility(
                visibleState = launchOverlayState,
                enter = fadeIn(),
                exit = fadeOut(androidx.compose.animation.core.tween(400)),
            ) {
                AppLaunchOverlay(
                    profile = launchOverlayProfile,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (profileSwitchLoading) {
                LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(1200)
                    profileSwitchLoading = false
                }
            }

            NuvioFloatingPrompt(
                visible = resumePromptItem != null,
                imageUrl = resumePromptItem?.poster ?: resumePromptItem?.imageUrl,
                title = resumePromptItem?.title.orEmpty(),
                subtitle = resumePromptItem?.let { localizedContinueWatchingSubtitle(it) }.orEmpty(),
                progressFraction = resumePromptItem?.progressFraction ?: 0f,
                actionLabel = stringResource(Res.string.resume_prompt_action),
                onAction = {
                    val item = resumePromptItem ?: return@NuvioFloatingPrompt
                    resumePromptItem = null
                    openContinueWatching(item, false, false)
                },
                onDismiss = { resumePromptItem = null },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(15f),
            )

            NuvioToastHost(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(20f),
            )

            }
        }
}

private fun AppRoute?.drawsUnderVerticalBar(selectedTab: AppScreenTab): Boolean =
    when (this) {
        is DetailRoute, is StreamRoute, is PlayerRoute -> true
        is TabsRoute -> selectedTab == AppScreenTab.Home || selectedTab == AppScreenTab.Library
        else -> false
    }

/**
 * True when the current top route is playback that the room started.
 *
 * The player launch carries the shell-supplied room session and the stream chooser carries the
 * launch id the room armed. Neither check depends on the room still existing, which is exactly
 * what lets the shell react to the room ending.
 */
private fun isRoomScopedPlayback(navController: NuvioNavigator): Boolean =
    when (val route = navController.currentRoute) {
        is PlayerRoute -> PlayerLaunchStore.get(route.launchId)?.roomSession != null
        is StreamRoute -> CaliumSocialSessionHolder.isRoomPlaybackLaunch(route.launchId)
        else -> false
    }

/** Live Calium account check, used where a stale composition value would misread a transition. */
private fun isCaliumAccountSignedIn(): Boolean =
    CaliumRuntimeHolder.current != null &&
        CaliumAccountRuntime.components?.auth?.state?.value?.status == CaliumSessionStatus.SignedIn

/** Room/player surfaces a notification tap must not pop out from under the member. */
private fun isPlaybackFlowOnTop(navController: NuvioNavigator): Boolean =
    when (navController.currentRoute) {
        is StreamRoute,
        is PlayerRoute,
        is PartyRoute,
        is CaliumRoomRoute,
        is CaliumRoomCreateRoute,
        -> true
        else -> false
    }

/**
 * Leaves the room's playback routes after the room is gone.
 *
 * Android keeps the whole stack in Compose, so step back from the player and its chooser until
 * only `CaliumRoomRoute` remains; that route renders its lobby because the repository already
 * cleared the room. Native (iOS) hosts each own one screen and cannot tell which of them is
 * frontmost, so they never pop here: the released controls let the member back out once, and the
 * chooser/room screens follow the repository state.
 */
private fun leaveRoomPlayback(
    navController: NuvioNavigator,
    useNativeNavigation: Boolean,
) {
    if (useNativeNavigation) return
    repeat(RoomPlaybackRoutePopLimit) {
        when (navController.currentRoute) {
            is PlayerRoute, is StreamRoute -> {
                if (!navController.popBackStack()) return
            }

            else -> return
        }
    }
}

private const val RoomPlaybackRoutePopLimit = 4

/** Stable Calium identity and episode coordinates derived from a watch room. */
private data class CaliumRoomPlaybackTarget(
    val contentId: String,
    val metaType: String,
    val title: String,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val episodeTitle: String?,
    val episodeThumbnail: String?,
    val poster: String?,
)

/**
 * Resolves a room's raw Anizium ids against the Calium content DTOs.
 *
 * Room payloads carry `animeId` and `episodeId` exactly as the web client received them. The
 * canonical content id and the episode's season/episode numbers come from the detail response,
 * so playback keeps Nuvio's stable `calium:<anime>:<season>:<episode>` identity. A movie room
 * stores the backend's `film` sentinel instead of an episode id, so it is played as the single
 * feature (season 1, episode 1) like the web client does. When any other episode cannot be
 * matched (or the detail request fails) the caller opens the detail surface instead of guessing
 * a stream.
 */
private suspend fun resolveCaliumRoomPlayback(
    room: CaliumRoomDetail,
): CaliumRoomPlaybackTarget? {
    val rawAnimeId = CaliumContentIds.animeId(room.animeId) ?: room.animeId.trim()
    if (rawAnimeId.isEmpty()) return null
    val contentId = CaliumContentIds.contentId(rawAnimeId)
    val detail = runCatching { CaliumContentProvider.source?.details(contentId) }.getOrNull()
    val metaType = when (detail?.type?.trim()?.lowercase()) {
        "movie", "film" -> "movie"
        else -> "series"
    }

    var seasonNumber: Int? = null
    var episodeNumber: Int? = null
    var matchedEpisodeName: String? = null
    var matchedEpisodeThumbnail: String? = null
    detail?.seasons?.forEachIndexed { seasonIndex, season ->
        if (episodeNumber != null) return@forEachIndexed
        val seasonNo = season.number?.takeIf { it > 0 } ?: (seasonIndex + 1)
        season.episodes.forEachIndexed { episodeIndex, episode ->
            if (episodeNumber != null || episode.id != room.episodeId) return@forEachIndexed
            seasonNumber = seasonNo
            episodeNumber = episode.number?.takeIf { it > 0 } ?: (episodeIndex + 1)
            matchedEpisodeName = episode.name.takeIf { it.isNotBlank() }
            matchedEpisodeThumbnail = caliumShellMediaUrl(episode.bannerLink)
        }
    }
    if (episodeNumber == null) {
        // A movie room records the `film` sentinel, which no detail episode carries. The room
        // record itself authorises the single feature, exactly as the web client plays it.
        caliumRoomSentinelEpisode(room.episodeId)?.let { (season, episode) ->
            seasonNumber = season
            episodeNumber = episode
        }
    }

    return CaliumRoomPlaybackTarget(
        contentId = contentId,
        metaType = metaType,
        title = detail?.name?.takeIf { it.isNotBlank() } ?: room.animeName,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeTitle = room.episodeName?.takeIf { it.isNotBlank() } ?: matchedEpisodeName,
        episodeThumbnail = matchedEpisodeThumbnail,
        poster = caliumShellMediaUrl(room.poster?.takeIf { it.isNotBlank() } ?: detail?.poster),
    )
}

/** Resolves a Calium media path through the installed runtime, or drops an unusable value. */
private fun caliumShellMediaUrl(value: String?): String? {
    val path = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching {
        val runtime = CaliumRuntimeHolder.current ?: return@runCatching null
        CaliumMediaUrlResolver(runtime.environment).resolve(path)
    }.getOrNull()
}
