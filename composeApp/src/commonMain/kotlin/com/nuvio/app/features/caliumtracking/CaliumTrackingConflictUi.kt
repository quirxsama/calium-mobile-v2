package com.nuvio.app.features.caliumtracking

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_tracking_conflict_badge
import nuvio.composeapp.generated.resources.calium_tracking_conflict_fields
import nuvio.composeapp.generated.resources.calium_tracking_conflict_keep_local
import nuvio.composeapp.generated.resources.calium_tracking_conflict_keep_remote
import nuvio.composeapp.generated.resources.calium_tracking_conflict_local
import nuvio.composeapp.generated.resources.calium_tracking_conflict_provider_unknown
import nuvio.composeapp.generated.resources.calium_tracking_conflict_remote
import nuvio.composeapp.generated.resources.calium_tracking_conflict_remote_deleted
import nuvio.composeapp.generated.resources.calium_tracking_field_completed_at
import nuvio.composeapp.generated.resources.calium_tracking_field_deletion
import nuvio.composeapp.generated.resources.calium_tracking_field_poster
import nuvio.composeapp.generated.resources.calium_tracking_field_progress
import nuvio.composeapp.generated.resources.calium_tracking_field_score
import nuvio.composeapp.generated.resources.calium_tracking_field_started_at
import nuvio.composeapp.generated.resources.calium_tracking_field_status
import nuvio.composeapp.generated.resources.calium_tracking_status_none
import org.jetbrains.compose.resources.stringResource

/**
 * Conflict presentation for one tracking entry.
 *
 * Values come from the typed `CaliumTrackingConflict` (base = this device, remote = provider).
 * Resolution stays in the sheet; this file only renders the comparison and the two choices.
 */

@Composable
internal fun caliumTrackingConflictFieldsText(fields: List<String>): String =
    fields.map { caliumTrackingFieldLabel(it) }.joinToString(", ")

@Composable
private fun caliumTrackingFieldLabel(field: String): String = when (field.trim().lowercase()) {
    "status" -> stringResource(Res.string.calium_tracking_field_status)
    "progress" -> stringResource(Res.string.calium_tracking_field_progress)
    "score" -> stringResource(Res.string.calium_tracking_field_score)
    "poster" -> stringResource(Res.string.calium_tracking_field_poster)
    "startedat" -> stringResource(Res.string.calium_tracking_field_started_at)
    "completedat" -> stringResource(Res.string.calium_tracking_field_completed_at)
    "deletion", "deleted" -> stringResource(Res.string.calium_tracking_field_deletion)
    else -> field
}

@Composable
internal fun CaliumTrackingConflictBlock(
    conflict: CaliumTrackingConflict,
    busy: Boolean,
    onKeepLocal: () -> Unit,
    onKeepRemote: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .background(tokens.colors.surfaceCard)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = conflict.provider?.displayName ?: conflict.providerWireValue,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(Res.string.calium_tracking_conflict_badge),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.warning,
            )
        }
        if (conflict.fields.isNotEmpty()) {
            Text(
                text = stringResource(
                    Res.string.calium_tracking_conflict_fields,
                    caliumTrackingConflictFieldsText(conflict.fields),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                NuvioSectionLabel(text = stringResource(Res.string.calium_tracking_conflict_local))
                CaliumTrackingConflictValueLines(conflict.base)
            }
            Column(modifier = Modifier.weight(1f)) {
                NuvioSectionLabel(text = stringResource(Res.string.calium_tracking_conflict_remote))
                if (conflict.remote == null) {
                    Text(
                        text = stringResource(Res.string.calium_tracking_conflict_remote_deleted),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.warning,
                    )
                } else {
                    CaliumTrackingConflictValueLines(conflict.remote)
                }
            }
        }
        when {
            conflict.provider == null -> Text(
                text = stringResource(Res.string.calium_tracking_conflict_provider_unknown),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )

            busy -> NuvioLoadingIndicator(modifier = Modifier.size(20.dp))

            else -> {
                NuvioBottomSheetActionRow(
                    icon = Icons.Rounded.Smartphone,
                    title = stringResource(Res.string.calium_tracking_conflict_keep_local),
                    onClick = onKeepLocal,
                )
                NuvioBottomSheetActionRow(
                    icon = Icons.Rounded.Cloud,
                    title = stringResource(Res.string.calium_tracking_conflict_keep_remote),
                    onClick = onKeepRemote,
                )
            }
        }
    }
}

@Composable
internal fun CaliumTrackingConflictValueLines(value: CaliumTrackingValue?) {
    val tokens = MaterialTheme.nuvio
    val lines = if (value == null) {
        emptyList()
    } else {
        listOf(
            "${stringResource(Res.string.calium_tracking_field_status)}: " +
                caliumTrackingStatusLabel(value.status),
            "${stringResource(Res.string.calium_tracking_field_progress)}: ${value.progress}",
            "${stringResource(Res.string.calium_tracking_field_score)}: " +
                if (value.score > 0) caliumTrackingScoreText(value.score) else "—",
        )
    }
    if (lines.isEmpty()) {
        Text(
            text = stringResource(Res.string.calium_tracking_status_none),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
        )
    } else {
        lines.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textSecondary,
            )
        }
    }
}
