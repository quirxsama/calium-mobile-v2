package com.nuvio.app.features.caliumtracking

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.NuvioProgressBar
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_tracking_episode_progress
import nuvio.composeapp.generated.resources.calium_tracking_episode_progress_no_total
import nuvio.composeapp.generated.resources.calium_tracking_error_already_linked
import nuvio.composeapp.generated.resources.calium_tracking_error_busy
import nuvio.composeapp.generated.resources.calium_tracking_error_cancelled
import nuvio.composeapp.generated.resources.calium_tracking_error_conflict
import nuvio.composeapp.generated.resources.calium_tracking_error_deletion_confirmation
import nuvio.composeapp.generated.resources.calium_tracking_error_denied
import nuvio.composeapp.generated.resources.calium_tracking_error_expired
import nuvio.composeapp.generated.resources.calium_tracking_error_generic
import nuvio.composeapp.generated.resources.calium_tracking_error_identity
import nuvio.composeapp.generated.resources.calium_tracking_error_last_login
import nuvio.composeapp.generated.resources.calium_tracking_error_mapping_confirmation
import nuvio.composeapp.generated.resources.calium_tracking_error_mapping_exists
import nuvio.composeapp.generated.resources.calium_tracking_error_mapping_in_use
import nuvio.composeapp.generated.resources.calium_tracking_error_network
import nuvio.composeapp.generated.resources.calium_tracking_error_not_configured
import nuvio.composeapp.generated.resources.calium_tracking_error_not_found
import nuvio.composeapp.generated.resources.calium_tracking_error_pending
import nuvio.composeapp.generated.resources.calium_tracking_error_rate_limited
import nuvio.composeapp.generated.resources.calium_tracking_library_offline_message
import nuvio.composeapp.generated.resources.calium_tracking_progress_decrease
import nuvio.composeapp.generated.resources.calium_tracking_progress_increase
import nuvio.composeapp.generated.resources.calium_tracking_error_reauth
import nuvio.composeapp.generated.resources.calium_tracking_error_request
import nuvio.composeapp.generated.resources.calium_tracking_error_session
import nuvio.composeapp.generated.resources.calium_tracking_error_timeout
import nuvio.composeapp.generated.resources.calium_tracking_status_completed
import nuvio.composeapp.generated.resources.calium_tracking_status_dropped
import nuvio.composeapp.generated.resources.calium_tracking_status_none
import nuvio.composeapp.generated.resources.calium_tracking_status_on_hold
import nuvio.composeapp.generated.resources.calium_tracking_status_planned
import nuvio.composeapp.generated.resources.calium_tracking_status_watching
import org.jetbrains.compose.resources.stringResource

/**
 * Presentation helpers shared by the tracking library tab and the title sheet.
 *
 * They only translate typed [CaliumTrackingState] values into copy and colours; no request is
 * made here and no second tracking store is kept.
 */

/** Status order used by the "Kütüphanem" screen (matches the Flutter client and the web copy). */
internal val caliumTrackingStatusOrder: List<CaliumTrackingStatus> = listOf(
    CaliumTrackingStatus.WATCHING,
    CaliumTrackingStatus.PLAN_TO_WATCH,
    CaliumTrackingStatus.COMPLETED,
    CaliumTrackingStatus.DROPPED,
    CaliumTrackingStatus.ON_HOLD,
)

@Composable
internal fun caliumTrackingStatusLabel(status: CaliumTrackingStatus?): String = when (status) {
    CaliumTrackingStatus.WATCHING -> stringResource(Res.string.calium_tracking_status_watching)
    CaliumTrackingStatus.PLAN_TO_WATCH -> stringResource(Res.string.calium_tracking_status_planned)
    CaliumTrackingStatus.COMPLETED -> stringResource(Res.string.calium_tracking_status_completed)
    CaliumTrackingStatus.DROPPED -> stringResource(Res.string.calium_tracking_status_dropped)
    CaliumTrackingStatus.ON_HOLD -> stringResource(Res.string.calium_tracking_status_on_hold)
    null -> stringResource(Res.string.calium_tracking_status_none)
}

@Composable
internal fun caliumTrackingStatusColor(status: CaliumTrackingStatus?): Color {
    val tokens = MaterialTheme.nuvio
    return when (status) {
        CaliumTrackingStatus.WATCHING -> tokens.colors.info
        CaliumTrackingStatus.PLAN_TO_WATCH -> tokens.colors.accent
        CaliumTrackingStatus.COMPLETED -> tokens.colors.success
        CaliumTrackingStatus.DROPPED -> tokens.colors.danger
        CaliumTrackingStatus.ON_HOLD -> tokens.colors.warning
        null -> tokens.colors.textMuted
    }
}

/** POINT_100 score rendered the way the Flutter client does: `85 -> "8.5"`. */
internal fun caliumTrackingScoreText(score: Int): String {
    val bounded = score.coerceIn(0, 100)
    return "${bounded / 10}.${bounded % 10}"
}

@Composable
internal fun caliumTrackingProgressText(progress: Int, totalEpisodes: Int?): String {
    val safeProgress = progress.coerceAtLeast(0)
    return if (totalEpisodes != null && totalEpisodes > 0) {
        stringResource(Res.string.calium_tracking_episode_progress, safeProgress, totalEpisodes)
    } else {
        stringResource(Res.string.calium_tracking_episode_progress_no_total, safeProgress)
    }
}

/**
 * Highest write resolution among the usable providers (MAL uses 10, AniList 1).
 *
 * The server rounds MAL writes; normalising here keeps the optimistic draft equal to the value
 * the entry will carry after the refresh.
 */
internal fun caliumTrackingScoreStep(state: CaliumTrackingState): Int =
    state.connections
        .filter { it.isUsable }
        .maxOfOrNull { it.capabilities.scoreStep }
        ?.coerceIn(1, 100)
        ?: 1

/** Local search + status filter; deleted rows are never shown even if a snapshot carries them. */
internal fun caliumTrackingFilteredEntries(
    entries: List<CaliumTrackingEntry>,
    status: CaliumTrackingStatus?,
    query: String,
): List<CaliumTrackingEntry> {
    val normalizedQuery = query.trim().lowercase()
    return entries.filter { entry ->
        !entry.deleted &&
            (status == null || entry.value.status == status) &&
            (normalizedQuery.isEmpty() || entry.title.lowercase().contains(normalizedQuery))
    }
}

internal val CaliumTrackingFailure.isOffline: Boolean
    get() = code == CaliumTrackingErrorCode.NETWORK || code == CaliumTrackingErrorCode.TIMEOUT

/** Localized copy for a typed tracking failure. Never shows a raw server string. */
@Composable
internal fun caliumTrackingFailureText(failure: CaliumTrackingFailure): String = when (failure.code) {
    CaliumTrackingErrorCode.UNAUTHORIZED ->
        stringResource(Res.string.calium_tracking_error_session)
    CaliumTrackingErrorCode.NOT_CONFIGURED ->
        stringResource(Res.string.calium_tracking_error_not_configured)
    CaliumTrackingErrorCode.RATE_LIMITED ->
        stringResource(Res.string.calium_tracking_error_rate_limited)
    CaliumTrackingErrorCode.VERSION_CONFLICT,
    CaliumTrackingErrorCode.CONFLICT ->
        stringResource(Res.string.calium_tracking_error_conflict)
    CaliumTrackingErrorCode.MAPPING_CONFIRMATION_REQUIRED ->
        stringResource(Res.string.calium_tracking_error_mapping_confirmation)
    CaliumTrackingErrorCode.MAPPING_IN_USE ->
        stringResource(Res.string.calium_tracking_error_mapping_in_use)
    CaliumTrackingErrorCode.MAPPING_ALREADY_EXISTS ->
        stringResource(Res.string.calium_tracking_error_mapping_exists)
    CaliumTrackingErrorCode.DELETION_CONFIRMATION_REQUIRED ->
        stringResource(Res.string.calium_tracking_error_deletion_confirmation)
    CaliumTrackingErrorCode.REAUTH_REQUIRED ->
        stringResource(Res.string.calium_tracking_error_reauth)
    CaliumTrackingErrorCode.LAST_LOGIN_METHOD ->
        stringResource(Res.string.calium_tracking_error_last_login)
    CaliumTrackingErrorCode.INTEGRATION_BUSY ->
        stringResource(Res.string.calium_tracking_error_busy)
    CaliumTrackingErrorCode.ALREADY_LINKED,
    CaliumTrackingErrorCode.PROVIDER_ALREADY_CONNECTED ->
        stringResource(Res.string.calium_tracking_error_already_linked)
    CaliumTrackingErrorCode.IDENTITY_MISMATCH ->
        stringResource(Res.string.calium_tracking_error_identity)
    CaliumTrackingErrorCode.INVALID_TRANSACTION,
    CaliumTrackingErrorCode.EXPIRED,
    CaliumTrackingErrorCode.ALREADY_CONSUMED ->
        stringResource(Res.string.calium_tracking_error_expired)
    CaliumTrackingErrorCode.AUTHORIZATION_DENIED,
    CaliumTrackingErrorCode.AUTHORIZATION_FAILED ->
        stringResource(Res.string.calium_tracking_error_denied)
    CaliumTrackingErrorCode.PENDING ->
        stringResource(Res.string.calium_tracking_error_pending)
    CaliumTrackingErrorCode.CANCELLED ->
        stringResource(Res.string.calium_tracking_error_cancelled)
    CaliumTrackingErrorCode.NETWORK ->
        stringResource(Res.string.calium_tracking_error_network)
    CaliumTrackingErrorCode.TIMEOUT ->
        stringResource(Res.string.calium_tracking_error_timeout)
    CaliumTrackingErrorCode.NOT_FOUND ->
        stringResource(Res.string.calium_tracking_error_not_found)
    CaliumTrackingErrorCode.INVALID_ORIGIN,
    CaliumTrackingErrorCode.INVALID_REQUEST ->
        stringResource(Res.string.calium_tracking_error_request)
    CaliumTrackingErrorCode.INVALID_RESPONSE,
    CaliumTrackingErrorCode.BUSY,
    CaliumTrackingErrorCode.UNKNOWN ->
        stringResource(Res.string.calium_tracking_error_generic)
}

/** Status selector used by the title sheet (the tab's filter chips are a separate axis). */
@Composable
internal fun CaliumTrackingStatusChips(
    selected: CaliumTrackingStatus?,
    enabled: Boolean,
    onSelect: (CaliumTrackingStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        caliumTrackingStatusOrder.forEach { status ->
            Chip(
                label = caliumTrackingStatusLabel(status),
                selected = status == selected,
                enabled = enabled,
                onClick = { onSelect(status) },
            )
        }
    }
}

/**
 * ±1 episode stepper with the episode count and the progress bar.
 *
 * Shared by the library row and the title sheet so bounds (`0`, `totalEpisodes`) and the
 * disabled styling cannot drift between the two surfaces.
 */
@Composable
internal fun CaliumTrackingProgressControls(
    progress: Int,
    totalEpisodes: Int?,
    enabled: Boolean,
    onProgress: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val safeProgress = progress.coerceAtLeast(0)
    val total = totalEpisodes?.takeIf { it > 0 }
    val canDecrease = enabled && safeProgress > 0
    val canIncrease = enabled && (total == null || safeProgress < total)

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProgressStepButton(
            positive = false,
            enabled = canDecrease,
            onClick = { onProgress(safeProgress - 1) },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (total != null) {
                NuvioProgressBar(progress = safeProgress.toFloat() / total.toFloat())
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(
                text = caliumTrackingProgressText(safeProgress, total),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ProgressStepButton(
            positive = true,
            enabled = canIncrease,
            onClick = { onProgress(safeProgress + 1) },
        )
    }
}

@Composable
private fun ProgressStepButton(
    positive: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(40.dp),
    ) {
        Icon(
            imageVector = if (positive) Icons.Rounded.Add else Icons.Rounded.Remove,
            contentDescription = stringResource(
                if (positive) {
                    Res.string.calium_tracking_progress_increase
                } else {
                    Res.string.calium_tracking_progress_decrease
                },
            ),
            tint = if (enabled) tokens.colors.textPrimary else tokens.colors.textDisabled,
        )
    }
}

/** One copy source for a failed read, so the banner, card and sheet cannot disagree. */
@Composable
internal fun caliumTrackingFailureMessage(
    failure: CaliumTrackingFailure?,
    offline: Boolean,
): String = if (offline) {
    stringResource(Res.string.calium_tracking_library_offline_message)
} else {
    failure?.let { caliumTrackingFailureText(it) }
        ?: stringResource(Res.string.calium_tracking_error_generic)
}

/** Small poster with a stable placeholder; shared by the library rows and the title sheet. */
@Composable
internal fun CaliumTrackingPoster(
    poster: String?,
    title: String,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    Box(
        modifier = modifier
            .size(width = width, height = height)
            .clip(tokens.shapes.compactCard)
            .background(tokens.colors.surfaceElevated),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Movie,
            contentDescription = null,
            tint = tokens.colors.textMuted,
        )
        if (!poster.isNullOrBlank()) {
            AsyncImage(
                model = poster,
                contentDescription = title,
                modifier = Modifier.size(width = width, height = height),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
internal fun CaliumTrackingStatusPill(status: CaliumTrackingStatus?) {
    val tokens = MaterialTheme.nuvio
    val color = caliumTrackingStatusColor(status)
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = tokens.shapes.chip,
    ) {
        Text(
            text = caliumTrackingStatusLabel(status),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
