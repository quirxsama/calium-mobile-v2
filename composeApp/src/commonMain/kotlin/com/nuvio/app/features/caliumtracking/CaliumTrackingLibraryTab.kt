package com.nuvio.app.features.caliumtracking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.Menu
import com.nuvio.app.core.ui.MenuItem
import com.nuvio.app.core.ui.NuvioIconActionButton
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.SkeletonBlock
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.core.ui.withVerticalBar
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import com.nuvio.app.features.caliumaccount.CaliumAccountState
import com.nuvio.app.features.caliumaccount.CaliumSessionStatus
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_tracking_cancel
import nuvio.composeapp.generated.resources.calium_tracking_conflict_badge
import nuvio.composeapp.generated.resources.calium_tracking_filter_all
import nuvio.composeapp.generated.resources.calium_tracking_filter_completed
import nuvio.composeapp.generated.resources.calium_tracking_filter_dropped
import nuvio.composeapp.generated.resources.calium_tracking_filter_planned
import nuvio.composeapp.generated.resources.calium_tracking_filter_watching
import nuvio.composeapp.generated.resources.calium_tracking_library_clear_filters
import nuvio.composeapp.generated.resources.calium_tracking_library_empty_message
import nuvio.composeapp.generated.resources.calium_tracking_library_empty_title
import nuvio.composeapp.generated.resources.calium_tracking_library_load_failed_title
import nuvio.composeapp.generated.resources.calium_tracking_library_loading
import nuvio.composeapp.generated.resources.calium_tracking_library_no_results_message
import nuvio.composeapp.generated.resources.calium_tracking_library_no_results_title
import nuvio.composeapp.generated.resources.calium_tracking_library_offline_title
import nuvio.composeapp.generated.resources.calium_tracking_library_retry
import nuvio.composeapp.generated.resources.calium_tracking_library_search_clear
import nuvio.composeapp.generated.resources.calium_tracking_library_search_hint
import nuvio.composeapp.generated.resources.calium_tracking_library_sign_in_message
import nuvio.composeapp.generated.resources.calium_tracking_library_sign_in_title
import nuvio.composeapp.generated.resources.calium_tracking_options
import nuvio.composeapp.generated.resources.calium_tracking_remove
import nuvio.composeapp.generated.resources.calium_tracking_remove_message
import nuvio.composeapp.generated.resources.calium_tracking_remove_title
import nuvio.composeapp.generated.resources.calium_tracking_sync
import nuvio.composeapp.generated.resources.calium_tracking_title
import nuvio.composeapp.generated.resources.calium_tracking_transport_missing
import nuvio.composeapp.generated.resources.compose_calium_account_expired
import org.jetbrains.compose.resources.stringResource

/**
 * "Kütüphanem" tab: the cross-device Calium tracking library (status + progress + score).
 *
 * The original Flutter `_TrackingLibraryTab` is the reference: search, status filter, per-entry
 * status menu, ±1 episode progress, score badge, remove confirmation, sync and explicit
 * loading/empty/error states. Everything is driven by the shared
 * [CaliumTrackingRuntimeHolder] repository; this composable never builds its own client and
 * never duplicates entries locally.
 *
 * Host integration (owned by the library lane, deliberately not touched here): render this
 * composable inside the existing library tab area. The host owns insets and navigation; this
 * tab fills the available height and opens [CaliumTrackingTitleSheet] for title actions.
 *
 * Sign-in is owned by the account lane. When the Calium session is signed out or expired the
 * tab shows an explicit gate and loads as soon as the session becomes signed in; it does not
 * open the account screen itself.
 */
@Composable
internal fun CaliumTrackingLibraryTab(modifier: Modifier = Modifier) {
    val repository = remember { CaliumTrackingRuntimeHolder.ensureInstalled() }
    val components = CaliumAccountRuntime.components
    if (repository == null || components == null) {
        CaliumTrackingLibraryStatusCard(
            title = stringResource(Res.string.calium_tracking_title),
            message = stringResource(Res.string.calium_tracking_transport_missing),
            modifier = modifier.fillMaxSize(),
        )
        return
    }
    val authState by components.auth.state.collectAsStateWithLifecycle()
    CaliumTrackingLibraryTabContent(
        repository = repository,
        authState = authState,
        modifier = modifier,
    )
}

@Composable
private fun CaliumTrackingLibraryTabContent(
    repository: CaliumTrackingRepository,
    authState: CaliumAccountState,
    modifier: Modifier,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val signedIn = authState.status == CaliumSessionStatus.SignedIn

    LaunchedEffect(repository, signedIn, state.loaded) {
        if (signedIn && !repository.state.value.loaded && !repository.state.value.loading) {
            repository.refresh()
        }
    }

    when (authState.status) {
        CaliumSessionStatus.Loading -> CaliumTrackingLibraryLoading(modifier)

        CaliumSessionStatus.SignedOut,
        CaliumSessionStatus.Expired -> {
            val expired = authState.status == CaliumSessionStatus.Expired
            CaliumTrackingLibraryStatusCard(
                title = stringResource(Res.string.calium_tracking_library_sign_in_title),
                message = stringResource(Res.string.calium_tracking_library_sign_in_message) +
                    if (expired) {
                        "\n\n" + stringResource(Res.string.compose_calium_account_expired)
                    } else {
                        ""
                    },
                modifier = modifier.fillMaxSize(),
            )
        }

        CaliumSessionStatus.SignedIn -> CaliumTrackingLibraryContent(
            state = state,
            accountOffline = authState.offline,
            onRefresh = { scope.launch { repository.refresh() } },
            onSync = { scope.launch { repository.requestSync() } },
            onSetStatus = { entryId, status ->
                scope.launch { repository.setStatus(entryId, status) }
            },
            onSetProgress = { entryId, progress ->
                scope.launch { repository.setProgress(entryId, progress) }
            },
            onRemove = { entryId -> scope.launch { repository.removeEntry(entryId) } },
            modifier = modifier,
        )
    }
}

@Composable
private fun CaliumTrackingLibraryLoading(modifier: Modifier) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(tokens.spacing.screenHorizontal),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            NuvioLoadingIndicator()
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(Res.string.calium_tracking_library_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
            )
        }
    }
}

@Composable
private fun CaliumTrackingLibraryContent(
    state: CaliumTrackingState,
    accountOffline: Boolean,
    onRefresh: () -> Unit,
    onSync: () -> Unit,
    onSetStatus: (String, CaliumTrackingStatus) -> Unit,
    onSetProgress: (String, Int) -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier,
) {
    val tokens = MaterialTheme.nuvio
    var query by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf(CaliumLibraryFilter.ALL.name) }
    val filter = remember(filterName) {
        CaliumLibraryFilter.entries.firstOrNull { it.name == filterName } ?: CaliumLibraryFilter.ALL
    }
    var managingEntryId by remember { mutableStateOf<String?>(null) }
    var pendingRemoval by remember { mutableStateOf<CaliumTrackingEntry?>(null) }

    val visibleEntries = remember(state.entries) { state.entries.filter { !it.deleted } }
    val filteredEntries = remember(visibleEntries, filter, query) {
        caliumTrackingFilteredEntries(visibleEntries, filter.status, query)
    }
    val managingEntry = managingEntryId?.let { state.entryById(it) }
    val failure = state.lastFailure
    val offline = accountOffline || failure?.isOffline == true

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = tokens.spacing.screenHorizontal)
                .padding(top = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NuvioInputField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = stringResource(Res.string.calium_tracking_library_search_hint),
                    modifier = Modifier.weight(1f),
                    textStyle = MaterialTheme.typography.bodyMedium,
                    trailingContent = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(
                                        Res.string.calium_tracking_library_search_clear,
                                    ),
                                    tint = tokens.colors.textMuted,
                                )
                            }
                        }
                    },
                )
                if (state.syncing) {
                    NuvioLoadingIndicator(modifier = Modifier.size(24.dp))
                } else {
                    NuvioIconActionButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = stringResource(Res.string.calium_tracking_sync),
                        tint = tokens.colors.textSecondary,
                        onClick = onSync,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CaliumLibraryFilter.entries.forEach { option ->
                    Chip(
                        label = option.label(),
                        selected = filter == option,
                        onClick = { filterName = option.name },
                    )
                }
            }

            if (visibleEntries.isNotEmpty() && (failure != null || accountOffline)) {
                Spacer(modifier = Modifier.height(8.dp))
                CaliumTrackingFailureBanner(
                    failure = failure,
                    offline = offline,
                    onRetry = onRefresh,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when {
                visibleEntries.isEmpty() && failure != null -> CaliumTrackingLibraryStatusCard(
                    title = if (offline) {
                        stringResource(Res.string.calium_tracking_library_offline_title)
                    } else {
                        stringResource(Res.string.calium_tracking_library_load_failed_title)
                    },
                    message = caliumTrackingFailureMessage(failure, offline),
                    actionLabel = stringResource(Res.string.calium_tracking_library_retry),
                    onAction = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                )

                visibleEntries.isEmpty() && !state.loaded -> CaliumTrackingLibrarySkeleton()

                visibleEntries.isEmpty() -> CaliumTrackingLibraryStatusCard(
                    title = stringResource(Res.string.calium_tracking_library_empty_title),
                    message = stringResource(Res.string.calium_tracking_library_empty_message),
                    actionLabel = stringResource(Res.string.calium_tracking_library_retry),
                    onAction = onRefresh,
                    modifier = Modifier.fillMaxSize(),
                )

                filteredEntries.isEmpty() -> CaliumTrackingLibraryStatusCard(
                    title = stringResource(Res.string.calium_tracking_library_no_results_title),
                    message = stringResource(Res.string.calium_tracking_library_no_results_message),
                    actionLabel = stringResource(Res.string.calium_tracking_library_clear_filters),
                    onAction = {
                        query = ""
                        filterName = CaliumLibraryFilter.ALL.name
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                else -> CaliumTrackingEntryList(
                    entries = filteredEntries,
                    state = state,
                    onOpen = { entry -> managingEntryId = entry.id },
                    onSetStatus = onSetStatus,
                    onSetProgress = onSetProgress,
                    onRemoveRequest = { entry -> pendingRemoval = entry },
                )
            }
        }
    }

    managingEntry?.let { entry ->
        CaliumTrackingTitleSheet(
            animeId = entry.sourceId.orEmpty(),
            animeName = entry.title,
            poster = entry.value.poster,
            totalEpisodes = entry.totalEpisodes,
            onDismiss = { managingEntryId = null },
        )
    }

    pendingRemoval?.let { entry ->
        NuvioStatusModal(
            title = stringResource(Res.string.calium_tracking_remove_title),
            message = stringResource(Res.string.calium_tracking_remove_message, entry.title),
            isVisible = true,
            destructive = true,
            confirmText = stringResource(Res.string.calium_tracking_remove),
            dismissText = stringResource(Res.string.calium_tracking_cancel),
            onConfirm = {
                pendingRemoval = null
                onRemove(entry.id)
            },
            onDismiss = { pendingRemoval = null },
        )
    }
}

@Composable
private fun CaliumTrackingFailureBanner(
    failure: CaliumTrackingFailure?,
    offline: Boolean,
    onRetry: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = if (offline) tokens.colors.warning else tokens.colors.danger,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
            text = caliumTrackingFailureMessage(failure, offline),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
        )
        TextButton(onClick = onRetry) {
            Text(
                text = stringResource(Res.string.calium_tracking_library_retry),
                style = MaterialTheme.typography.labelLarge,
                color = tokens.colors.accent,
            )
        }
    }
}

@Composable
private fun CaliumTrackingLibrarySkeleton() {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = MaterialTheme.nuvio.spacing.screenHorizontal,
            end = MaterialTheme.nuvio.spacing.screenHorizontal,
            top = 4.dp,
            bottom = 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false,
    ) {
        items(count = 5) {
            SkeletonBlock(
                modifier = Modifier.fillMaxWidth(),
                height = 104.dp,
                cornerRadius = 12.dp,
            )
        }
    }
}

@Composable
private fun CaliumTrackingLibraryStatusCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = modifier.padding(
            start = tokens.spacing.screenHorizontal,
            end = tokens.spacing.screenHorizontal,
            top = 8.dp,
            bottom = 24.dp,
        ),
        contentAlignment = Alignment.Center,
    ) {
        NuvioSurfaceCard {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = tokens.colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(16.dp))
                NuvioPrimaryButton(text = actionLabel, onClick = onAction)
            }
        }
    }
}

@Composable
private fun CaliumTrackingEntryList(
    entries: List<CaliumTrackingEntry>,
    state: CaliumTrackingState,
    onOpen: (CaliumTrackingEntry) -> Unit,
    onSetStatus: (String, CaliumTrackingStatus) -> Unit,
    onSetProgress: (String, Int) -> Unit,
    onRemoveRequest: (CaliumTrackingEntry) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = tokens.spacing.screenHorizontal,
            end = tokens.spacing.screenHorizontal,
            bottom = nuvioSafeBottomPadding(24.dp),
        ).withVerticalBar(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(entries, key = { it.id }) { entry ->
            CaliumTrackingEntryCard(
                entry = entry,
                busy = entry.id in state.busyEntryIds,
                hasConflict = state.conflictsFor(entry.id).isNotEmpty(),
                onOpen = { onOpen(entry) },
                onSetStatus = { status -> onSetStatus(entry.id, status) },
                onSetProgress = { progress -> onSetProgress(entry.id, progress) },
                onRemove = { onRemoveRequest(entry) },
            )
        }
    }
}

@Composable
private fun CaliumTrackingEntryCard(
    entry: CaliumTrackingEntry,
    busy: Boolean,
    hasConflict: Boolean,
    onOpen: () -> Unit,
    onSetStatus: (CaliumTrackingStatus) -> Unit,
    onSetProgress: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val status = entry.value.status
    val progress = entry.value.progress.coerceAtLeast(0)
    val total = entry.totalEpisodes?.takeIf { it > 0 }
    val score = entry.value.score.coerceIn(0, 100)

    NuvioSurfaceCard(modifier = Modifier.clickable(onClick = onOpen)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CaliumTrackingPoster(
                poster = entry.value.poster,
                title = entry.title,
                width = 64.dp,
                height = 92.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = entry.title,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        color = tokens.colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (score > 0) {
                        Spacer(modifier = Modifier.size(6.dp))
                        CaliumTrackingScoreBadge(score)
                    }
                    CaliumTrackingEntryMenu(
                        status = status,
                        busy = busy,
                        onSetStatus = onSetStatus,
                        onRemove = onRemove,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CaliumTrackingStatusPill(status)
                    Spacer(modifier = Modifier.weight(1f))
                    if (hasConflict) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = stringResource(
                                Res.string.calium_tracking_conflict_badge,
                            ),
                            tint = tokens.colors.warning,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                CaliumTrackingProgressControls(
                    progress = progress,
                    totalEpisodes = total,
                    enabled = !busy,
                    onProgress = onSetProgress,
                )
            }
        }
    }
}

@Composable
private fun CaliumTrackingScoreBadge(score: Int) {
    val tokens = MaterialTheme.nuvio
    Surface(
        color = tokens.colors.warning.copy(alpha = 0.14f),
        shape = tokens.shapes.chip,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = tokens.colors.warning,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = caliumTrackingScoreText(score),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.warning,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun CaliumTrackingEntryMenu(
    status: CaliumTrackingStatus?,
    busy: Boolean,
    onSetStatus: (CaliumTrackingStatus) -> Unit,
    onRemove: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            enabled = !busy,
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(Res.string.calium_tracking_options),
                tint = tokens.colors.textSecondary,
            )
        }
        Menu(expanded = expanded, onDismissRequest = { expanded = false }) {
            caliumTrackingStatusOrder.forEach { option ->
                MenuItem(
                    text = caliumTrackingStatusLabel(option),
                    selected = option == status,
                    enabled = !busy,
                    onClick = {
                        expanded = false
                        if (option != status) onSetStatus(option)
                    },
                )
            }
            HorizontalDivider(color = tokens.colors.borderSubtle)
            MenuItem(
                text = stringResource(Res.string.calium_tracking_remove),
                enabled = !busy,
                onClick = {
                    expanded = false
                    onRemove()
                },
            )
        }
    }
}

private enum class CaliumLibraryFilter(val status: CaliumTrackingStatus?) {
    ALL(null),
    WATCHING(CaliumTrackingStatus.WATCHING),
    PLANNED(CaliumTrackingStatus.PLAN_TO_WATCH),
    COMPLETED(CaliumTrackingStatus.COMPLETED),
    DROPPED(CaliumTrackingStatus.DROPPED),
}

@Composable
private fun CaliumLibraryFilter.label(): String = when (this) {
    CaliumLibraryFilter.ALL -> stringResource(Res.string.calium_tracking_filter_all)
    CaliumLibraryFilter.WATCHING -> stringResource(Res.string.calium_tracking_filter_watching)
    CaliumLibraryFilter.PLANNED -> stringResource(Res.string.calium_tracking_filter_planned)
    CaliumLibraryFilter.COMPLETED -> stringResource(Res.string.calium_tracking_filter_completed)
    CaliumLibraryFilter.DROPPED -> stringResource(Res.string.calium_tracking_filter_dropped)
}
