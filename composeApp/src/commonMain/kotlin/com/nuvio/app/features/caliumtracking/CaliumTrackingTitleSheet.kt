package com.nuvio.app.features.caliumtracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioBottomSheetDivider
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioModalBottomSheet
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.Slider
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioSafeBottomPadding
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import com.nuvio.app.features.caliumaccount.CaliumSessionStatus
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_tracking_cancel
import nuvio.composeapp.generated.resources.calium_tracking_close
import nuvio.composeapp.generated.resources.calium_tracking_conflict_confirm_delete
import nuvio.composeapp.generated.resources.calium_tracking_conflict_delete_message
import nuvio.composeapp.generated.resources.calium_tracking_conflict_title
import nuvio.composeapp.generated.resources.calium_tracking_library_retry
import nuvio.composeapp.generated.resources.calium_tracking_library_sign_in_message
import nuvio.composeapp.generated.resources.calium_tracking_remove
import nuvio.composeapp.generated.resources.calium_tracking_remove_message
import nuvio.composeapp.generated.resources.calium_tracking_remove_title
import nuvio.composeapp.generated.resources.calium_tracking_score
import nuvio.composeapp.generated.resources.calium_tracking_score_step
import nuvio.composeapp.generated.resources.calium_tracking_score_summary
import nuvio.composeapp.generated.resources.calium_tracking_sheet_account_changed
import nuvio.composeapp.generated.resources.calium_tracking_sheet_add_completed
import nuvio.composeapp.generated.resources.calium_tracking_sheet_add_planned
import nuvio.composeapp.generated.resources.calium_tracking_sheet_add_watching
import nuvio.composeapp.generated.resources.calium_tracking_sheet_manage
import nuvio.composeapp.generated.resources.calium_tracking_sheet_status_section
import nuvio.composeapp.generated.resources.calium_tracking_sheet_missing_id
import nuvio.composeapp.generated.resources.calium_tracking_sheet_not_tracked
import nuvio.composeapp.generated.resources.calium_tracking_sheet_progress_section
import nuvio.composeapp.generated.resources.calium_tracking_transport_missing
import org.jetbrains.compose.resources.stringResource

private const val CALIUM_SHEET_MAX_HEIGHT_DP = 560

/**
 * Calium tracking quick actions for one title.
 *
 * `animeId` is the raw Calium anime id (`calium:42` is accepted and normalised). The sheet
 * resolves the existing entry from the shared repository; when the title is not tracked it can
 * add it as planned, watching or completed. `totalEpisodes` is forwarded to
 * `CaliumTrackingEntryCreate` when the caller knows it, so a created row can auto-complete and
 * show a bounded progress bar. Status, ±1 progress, POINT_100 score, conflicts and removal are
 * the same operations as the Flutter details surface and go through the versioned repository.
 *
 * The sheet is fenced to the Calium account that opened it: after an account switch it refuses
 * to mutate and asks the caller to reopen it.
 *
 * Sign-in belongs to the account lane: a signed-out sheet explains where to sign in instead of
 * opening a second auth flow.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CaliumTrackingTitleSheet(
    animeId: String,
    animeName: String,
    poster: String?,
    totalEpisodes: Int? = null,
    onDismiss: () -> Unit,
) {
    val repository = remember { CaliumTrackingRuntimeHolder.ensureInstalled() }
    val components = CaliumAccountRuntime.components
    if (repository == null || components == null) {
        CaliumTrackingSheetFrame(onDismiss) {
            CaliumTrackingSheetMessage(stringResource(Res.string.calium_tracking_transport_missing))
        }
        return
    }

    val authState by components.auth.state.collectAsStateWithLifecycle()
    val state by repository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val rawId = remember(animeId) { caliumTrackingRawSourceId(animeId.trim()) }
    val signedIn = authState.status == CaliumSessionStatus.SignedIn
    val currentAccountId = authState.user?.id
    var openedAccountId by remember(animeId) { mutableStateOf<String?>(null) }
    val accountChanged = openedAccountId != null && openedAccountId != currentAccountId
    val entry = if (state.loaded) {
        state.entryFor(rawId.takeIf { it.isNotBlank() }, animeName)
    } else {
        null
    }
    val busy = entry != null && entry.id in state.busyEntryIds

    var actionFailure by remember { mutableStateOf<CaliumTrackingFailure?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmingRemove by remember { mutableStateOf(false) }
    var pendingDeletion by remember { mutableStateOf<CaliumTrackingConflict?>(null) }

    LaunchedEffect(repository, signedIn, state.loaded) {
        if (signedIn && !repository.state.value.loaded && !repository.state.value.loading) {
            repository.refresh()
        }
    }

    LaunchedEffect(signedIn, currentAccountId) {
        if (signedIn && currentAccountId != null && openedAccountId == null) {
            openedAccountId = currentAccountId
        }
    }

    LaunchedEffect(accountChanged) {
        if (accountChanged) {
            adding = false
            confirmingRemove = false
            pendingDeletion = null
        }
    }

    val addEntry: (CaliumTrackingStatus) -> Unit = { status ->
        if (rawId.isBlank() || animeName.isBlank()) {
            actionFailure = CaliumTrackingFailure(CaliumTrackingErrorCode.INVALID_REQUEST)
        } else if (!adding) {
            adding = true
            actionFailure = null
            scope.launch {
                val result = repository.addEntry(
                    CaliumTrackingEntryCreate(
                        title = animeName.trim(),
                        sourceId = rawId,
                        totalEpisodes = totalEpisodes?.takeIf { it > 0 },
                        value = CaliumTrackingValuePatch(
                            status = status,
                            poster = poster?.takeIf { it.isNotBlank() },
                        ),
                    ),
                )
                if (result is CaliumTrackingResult.Failure) {
                    actionFailure = result.error.toFailure()
                }
                adding = false
            }
        }
    }

    // One immediate retry path for the sheet: no debounce, no deferred effect.
    val retry: () -> Unit = {
        actionFailure = null
        scope.launch { repository.refresh() }
    }
    val runAction: (suspend () -> CaliumTrackingResult<*>) -> Unit = { block ->
        actionFailure = null
        scope.launch {
            val result = block()
            if (result is CaliumTrackingResult.Failure) {
                actionFailure = result.error.toFailure()
            }
        }
    }

    CaliumTrackingSheetFrame(onDismiss) {
        CaliumTrackingSheetHeader(
            animeName = animeName,
            poster = entry?.value?.poster ?: poster,
            status = entry?.value?.status,
        )
        NuvioBottomSheetDivider()

        when {
            !signedIn -> {
                CaliumTrackingSheetMessage(
                    stringResource(Res.string.calium_tracking_library_sign_in_message),
                )
            }

            accountChanged -> {
                CaliumTrackingSheetMessage(
                    stringResource(Res.string.calium_tracking_sheet_account_changed),
                )
            }

            !state.loaded -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    NuvioLoadingIndicator()
                }
                val failure = actionFailure ?: state.lastFailure
                if (failure != null) {
                    CaliumTrackingSheetFailure(failure, retry)
                }
            }

            entry == null -> {
                CaliumTrackingSheetMessage(
                    stringResource(Res.string.calium_tracking_sheet_not_tracked),
                )
                if (rawId.isNotBlank() && animeName.isNotBlank()) {
                    NuvioBottomSheetActionRow(
                        icon = Icons.Rounded.BookmarkAdd,
                        title = stringResource(Res.string.calium_tracking_sheet_add_planned),
                        onClick = { addEntry(CaliumTrackingStatus.PLAN_TO_WATCH) },
                    )
                    NuvioBottomSheetActionRow(
                        icon = Icons.Rounded.PlayArrow,
                        title = stringResource(Res.string.calium_tracking_sheet_add_watching),
                        onClick = { addEntry(CaliumTrackingStatus.WATCHING) },
                    )
                    NuvioBottomSheetActionRow(
                        icon = Icons.Rounded.CheckCircle,
                        title = stringResource(Res.string.calium_tracking_sheet_add_completed),
                        onClick = { addEntry(CaliumTrackingStatus.COMPLETED) },
                    )
                } else {
                    CaliumTrackingSheetMessage(
                        stringResource(Res.string.calium_tracking_sheet_missing_id),
                        danger = true,
                    )
                }
                if (adding) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        NuvioLoadingIndicator(modifier = Modifier.size(24.dp))
                    }
                }
                (actionFailure ?: state.lastFailure)?.let { failure ->
                    CaliumTrackingSheetFailure(failure, retry)
                }
            }

            else -> {
                CaliumTrackingSheetManage(
                    entry = entry,
                    state = state,
                    busy = busy,
                    actionFailure = actionFailure ?: state.lastFailure,
                    onRefresh = retry,
                    onSetStatus = { status -> runAction { repository.setStatus(entry.id, status) } },
                    onSetProgress = { progress -> runAction { repository.setProgress(entry.id, progress) } },
                    onSetScore = { score -> runAction { repository.setScore(entry.id, score) } },
                    onRemove = { confirmingRemove = true },
                    onResolve = { conflict, choice, confirmDeletion ->
                        val provider = conflict.provider
                        if (provider == null) {
                            actionFailure = CaliumTrackingFailure(CaliumTrackingErrorCode.UNKNOWN)
                        } else {
                            runAction {
                                repository.resolveConflict(
                                    entryId = entry.id,
                                    provider = provider,
                                    choice = choice,
                                    confirmDeletion = confirmDeletion,
                                )
                            }
                        }
                    },
                    onRemoteChoice = { conflict ->
                        val provider = conflict.provider
                        when {
                            conflict.isDeletion || conflict.remote == null -> pendingDeletion = conflict
                            provider == null -> actionFailure =
                                CaliumTrackingFailure(CaliumTrackingErrorCode.UNKNOWN)
                            else -> runAction {
                                repository.resolveConflict(
                                    entryId = entry.id,
                                    provider = provider,
                                    choice = CaliumTrackingChoice.REMOTE,
                                    confirmDeletion = false,
                                )
                            }
                        }
                    },
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        NuvioBottomSheetActionRow(
            title = stringResource(Res.string.calium_tracking_close),
            onClick = onDismiss,
        )
    }

    if (entry != null && confirmingRemove && !accountChanged) {
        NuvioStatusModal(
            title = stringResource(Res.string.calium_tracking_remove_title),
            message = stringResource(Res.string.calium_tracking_remove_message, entry.title),
            isVisible = true,
            destructive = true,
            confirmText = stringResource(Res.string.calium_tracking_remove),
            dismissText = stringResource(Res.string.calium_tracking_cancel),
            onConfirm = {
                confirmingRemove = false
                actionFailure = null
                scope.launch {
                    when (val result = repository.removeEntry(entry.id)) {
                        is CaliumTrackingResult.Success -> onDismiss()
                        is CaliumTrackingResult.Failure -> actionFailure = result.error.toFailure()
                    }
                }
            },
            onDismiss = { confirmingRemove = false },
        )
    }

    pendingDeletion?.let { conflict ->
        val provider = conflict.provider
        if (provider != null && !accountChanged) {
            NuvioStatusModal(
                title = stringResource(Res.string.calium_tracking_conflict_title),
                message = stringResource(Res.string.calium_tracking_conflict_delete_message),
                isVisible = true,
                destructive = true,
                confirmText = stringResource(Res.string.calium_tracking_conflict_confirm_delete),
                dismissText = stringResource(Res.string.calium_tracking_cancel),
                onConfirm = {
                    pendingDeletion = null
                    actionFailure = null
                    val activeEntry = entry
                    if (activeEntry != null) {
                        scope.launch {
                            val result = repository.resolveConflict(
                                entryId = activeEntry.id,
                                provider = provider,
                                choice = CaliumTrackingChoice.REMOTE,
                                confirmDeletion = true,
                            )
                            if (result is CaliumTrackingResult.Failure) {
                                actionFailure = result.error.toFailure()
                            }
                        }
                    }
                },
                onDismiss = { pendingDeletion = null },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaliumTrackingSheetFrame(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    NuvioModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = CALIUM_SHEET_MAX_HEIGHT_DP.dp)
                .verticalScroll(rememberScrollState())
                .padding(bottom = nuvioSafeBottomPadding(8.dp)),
            content = content,
        )
    }
}

@Composable
private fun CaliumTrackingSheetHeader(
    animeName: String,
    poster: String?,
    status: CaliumTrackingStatus?,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CaliumTrackingPoster(
            poster = poster,
            title = animeName,
            width = 52.dp,
            height = 74.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(Res.string.calium_tracking_sheet_manage),
                style = MaterialTheme.typography.titleMedium,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = animeName,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (status != null) {
                Spacer(modifier = Modifier.height(6.dp))
                CaliumTrackingStatusPill(status)
            }
        }
    }
}

@Composable
private fun CaliumTrackingSheetManage(
    entry: CaliumTrackingEntry,
    state: CaliumTrackingState,
    busy: Boolean,
    actionFailure: CaliumTrackingFailure?,
    onRefresh: () -> Unit,
    onSetStatus: (CaliumTrackingStatus) -> Unit,
    onSetProgress: (Int) -> Unit,
    onSetScore: (Int) -> Unit,
    onRemove: () -> Unit,
    onResolve: (CaliumTrackingConflict, CaliumTrackingChoice, Boolean) -> Unit,
    onRemoteChoice: (CaliumTrackingConflict) -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val status = entry.value.status
    val progress = entry.value.progress.coerceAtLeast(0)
    val total = entry.totalEpisodes?.takeIf { it > 0 }
    val scoreStep = caliumTrackingScoreStep(state)
    val sliderSteps = (100 / scoreStep) - 1
    var draftScore by remember(entry.id) { mutableStateOf(entry.value.score.coerceIn(0, 100)) }
    val conflicts = state.conflictsFor(entry.id)

    LaunchedEffect(entry.version, entry.value.score) {
        draftScore = entry.value.score.coerceIn(0, 100)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
    ) {
        Text(
            text = stringResource(Res.string.calium_tracking_sheet_status_section),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        CaliumTrackingStatusChips(
            selected = status,
            enabled = !busy,
            onSelect = onSetStatus,
        )

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(Res.string.calium_tracking_sheet_progress_section),
            style = MaterialTheme.typography.labelMedium,
            color = tokens.colors.textMuted,
            fontWeight = FontWeight.Bold,
        )
        CaliumTrackingProgressControls(
            progress = progress,
            totalEpisodes = total,
            enabled = !busy,
            onProgress = onSetProgress,
        )

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = tokens.colors.warning,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = stringResource(Res.string.calium_tracking_score),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                color = tokens.colors.textMuted,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (draftScore > 0) {
                    stringResource(
                        Res.string.calium_tracking_score_summary,
                        caliumTrackingScoreText(draftScore),
                    )
                } else {
                    "—"
                },
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textSecondary,
            )
        }
        Slider(
            value = draftScore / 100f,
            onValueChange = { fraction ->
                draftScore = caliumTrackingSnapScore((fraction * 100f).roundToInt(), scoreStep)
            },
            onValueChangeFinished = {
                if (draftScore != entry.value.score) onSetScore(draftScore)
            },
            enabled = !busy,
            valueRange = 0f..1f,
            steps = sliderSteps.coerceAtLeast(0),
        )
        if (scoreStep > 1) {
            Text(
                text = stringResource(Res.string.calium_tracking_score_step, scoreStep),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
        }

        if (conflicts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(Res.string.calium_tracking_conflict_title),
                style = MaterialTheme.typography.titleSmall,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(6.dp))
            conflicts.forEach { conflict ->
                CaliumTrackingConflictBlock(
                    conflict = conflict,
                    busy = busy,
                    onKeepLocal = {
                        onResolve(conflict, CaliumTrackingChoice.LOCAL, false)
                    },
                    onKeepRemote = { onRemoteChoice(conflict) },
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        actionFailure?.let { failure ->
            Spacer(modifier = Modifier.height(8.dp))
            CaliumTrackingSheetFailure(failure, onRefresh)
        }

        Spacer(modifier = Modifier.height(6.dp))
        NuvioBottomSheetActionRow(
            icon = Icons.Rounded.Delete,
            title = stringResource(Res.string.calium_tracking_remove),
            onClick = onRemove,
        )
    }
}

@Composable
private fun CaliumTrackingSheetFailure(
    failure: CaliumTrackingFailure,
    onRetry: () -> Unit,
) {
    CaliumTrackingSheetMessage(caliumTrackingFailureText(failure), danger = true)
    NuvioBottomSheetActionRow(
        title = stringResource(Res.string.calium_tracking_library_retry),
        onClick = onRetry,
    )
}

@Composable
private fun CaliumTrackingSheetMessage(
    text: String,
    danger: Boolean = false,
) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = if (danger) {
            MaterialTheme.nuvio.colors.danger
        } else {
            MaterialTheme.nuvio.colors.textMuted
        },
    )
}

/** Rounds a POINT_100 draft to the provider write step (MAL 10, AniList 1). */
internal fun caliumTrackingSnapScore(score: Int, step: Int): Int =
    CaliumTrackingCapabilities(scoreStep = step.coerceIn(1, 100)).normalizeScore(score)
