package com.nuvio.app.features.caliumtracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.nuvio
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_tracking_cancel
import nuvio.composeapp.generated.resources.calium_tracking_connect
import nuvio.composeapp.generated.resources.calium_tracking_connected_as
import nuvio.composeapp.generated.resources.calium_tracking_disconnect
import nuvio.composeapp.generated.resources.calium_tracking_disconnect_message
import nuvio.composeapp.generated.resources.calium_tracking_disconnect_title
import nuvio.composeapp.generated.resources.calium_tracking_error_generic
import nuvio.composeapp.generated.resources.calium_tracking_last_sync
import nuvio.composeapp.generated.resources.calium_tracking_loading
import nuvio.composeapp.generated.resources.calium_tracking_never
import nuvio.composeapp.generated.resources.calium_tracking_not_configured
import nuvio.composeapp.generated.resources.calium_tracking_not_configured_description
import nuvio.composeapp.generated.resources.calium_tracking_reconnect
import nuvio.composeapp.generated.resources.calium_tracking_refresh
import nuvio.composeapp.generated.resources.calium_tracking_status_connected
import nuvio.composeapp.generated.resources.calium_tracking_status_disabled
import nuvio.composeapp.generated.resources.calium_tracking_status_disconnected
import nuvio.composeapp.generated.resources.calium_tracking_status_reconnect
import nuvio.composeapp.generated.resources.calium_tracking_status_retrying
import nuvio.composeapp.generated.resources.calium_tracking_status_unavailable
import nuvio.composeapp.generated.resources.calium_tracking_subtitle
import nuvio.composeapp.generated.resources.calium_tracking_sync
import nuvio.composeapp.generated.resources.calium_tracking_syncing
import nuvio.composeapp.generated.resources.calium_tracking_title
import nuvio.composeapp.generated.resources.calium_tracking_transport_missing
import org.jetbrains.compose.resources.stringResource

/**
 * Compact Calium tracking card for the account settings screen.
 *
 * Staged only: drop this file into the caliumtracking lane and the two `calium_tracking.xml`
 * files into `composeResources/values` and `values-tr`. The caller owns the repository instance
 * (`CaliumTrackingRuntimeHolder.ensureInstalled()`), the Calium sign-in state and the browser.
 *
 * - `repository == null` renders an honest "transport not installed" card with no actions.
 * - `connection.configured == false` renders the server limitation and no connect/sync action;
 *   a disconnect action stays available when a row already exists.
 * - Reauth uses the same link flow; disconnect upgrades to `reauthenticateAndDisconnect` when
 *   the server returns `reauth_required`, so no password prompt is invented.
 */
@Composable
internal fun CaliumTrackingSettingsCard(
    repository: CaliumTrackingRepository?,
    modifier: Modifier = Modifier,
    openAuthorizationUrl: (suspend (String) -> Boolean)? = null,
) {
    if (repository == null) {
        CaliumTrackingUnavailableCard(modifier)
        return
    }
    CaliumTrackingSettingsCardContent(
        repository = repository,
        modifier = modifier,
        openAuthorizationUrl = openAuthorizationUrl,
    )
}

@Composable
private fun CaliumTrackingUnavailableCard(modifier: Modifier) {
    val tokens = MaterialTheme.nuvio
    NuvioSurfaceCard(modifier) {
        Text(
            text = stringResource(Res.string.calium_tracking_title),
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(Res.string.calium_tracking_transport_missing),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
        )
    }
}

@Composable
private fun CaliumTrackingSettingsCardContent(
    repository: CaliumTrackingRepository,
    modifier: Modifier,
    openAuthorizationUrl: (suspend (String) -> Boolean)?,
) {
    val tokens = MaterialTheme.nuvio
    val state by repository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val openBrowser: suspend (String) -> Boolean = openAuthorizationUrl ?: { url ->
        runCatching { uriHandler.openUri(url) }.isSuccess
    }
    var busyProvider by remember { mutableStateOf<CaliumTrackingProvider?>(null) }
    var actionFailure by remember { mutableStateOf<TrackingActionFailure?>(null) }
    var confirmDisconnect by remember { mutableStateOf<CaliumTrackingProvider?>(null) }

    LaunchedEffect(repository, state.loaded) {
        if (!state.loaded && !state.loading) {
            repository.refresh()
        }
    }

    val actionsEnabled = !state.loading && !state.syncing && busyProvider == null
    val providers = CaliumTrackingProvider.entries

    NuvioSurfaceCard(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.calium_tracking_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(Res.string.calium_tracking_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            }
            if (state.loading) {
                NuvioLoadingIndicator(
                    modifier = Modifier.size(18.dp),
                    color = tokens.colors.textSecondary,
                )
            } else {
                IconButton(
                    enabled = busyProvider == null,
                    onClick = {
                        actionFailure = null
                        scope.launch { repository.refresh() }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(Res.string.calium_tracking_refresh),
                        tint = tokens.colors.textSecondary,
                    )
                }
            }
        }

        val headerFailure = state.lastFailure.takeIf { actionFailure == null }
        if (headerFailure != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = caliumTrackingFailureText(headerFailure),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        providers.forEachIndexed { index, provider ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = tokens.colors.borderSubtle,
                )
            }
            CaliumTrackingProviderSection(
                provider = provider,
                connection = state.connections.firstOrNull { it.provider == provider },
                loaded = state.loaded,
                loading = state.loading || state.lastFailure == null,
                syncing = state.syncing,
                actionsEnabled = actionsEnabled,
                actionFailure = actionFailure?.takeIf { it.provider == provider }?.failure,
                onConnect = {
                    scope.launch {
                        busyProvider = provider
                        actionFailure = null
                        val result = repository.link(provider, openBrowser)
                        if (result is CaliumTrackingResult.Failure) {
                            actionFailure = TrackingActionFailure(provider, result.error.toFailure())
                        }
                        busyProvider = null
                    }
                },
                onSync = {
                    scope.launch {
                        actionFailure = null
                        val result = repository.requestSync()
                        if (result is CaliumTrackingResult.Failure) {
                            actionFailure = TrackingActionFailure(provider, result.error.toFailure())
                        }
                    }
                },
                onDisconnect = { confirmDisconnect = provider },
            )
        }
    }

    confirmDisconnect?.let { provider ->
        NuvioStatusModal(
            title = stringResource(Res.string.calium_tracking_disconnect_title, provider.displayName),
            message = stringResource(
                Res.string.calium_tracking_disconnect_message,
                provider.displayName,
            ),
            isVisible = true,
            destructive = true,
            confirmText = stringResource(Res.string.calium_tracking_disconnect),
            dismissText = stringResource(Res.string.calium_tracking_cancel),
            onConfirm = {
                confirmDisconnect = null
                scope.launch {
                    busyProvider = provider
                    actionFailure = null
                    var result = repository.disconnect(provider)
                    if (
                        result is CaliumTrackingResult.Failure &&
                        result.error.code == CaliumTrackingErrorCode.REAUTH_REQUIRED
                    ) {
                        result = repository.reauthenticateAndDisconnect(provider, openBrowser)
                    }
                    if (result is CaliumTrackingResult.Failure) {
                        actionFailure = TrackingActionFailure(provider, result.error.toFailure())
                    }
                    busyProvider = null
                }
            },
            onDismiss = { confirmDisconnect = null },
        )
    }
}

@Composable
private fun CaliumTrackingProviderSection(
    provider: CaliumTrackingProvider,
    connection: CaliumTrackingConnection?,
    loaded: Boolean,
    loading: Boolean,
    syncing: Boolean,
    actionsEnabled: Boolean,
    actionFailure: CaliumTrackingFailure?,
    onConnect: () -> Unit,
    onSync: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = provider.displayName,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (loaded && connection != null) {
                val status = trackingStatus(connection)
                TrackingStatusPill(text = status.first, color = status.second)
            }
        }

        if (!loaded) {
            Text(
                text = if (loading) {
                    stringResource(Res.string.calium_tracking_loading)
                } else {
                    stringResource(Res.string.calium_tracking_status_unavailable)
                },
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
            return@Column
        }

        if (connection == null) {
            Text(
                text = stringResource(Res.string.calium_tracking_status_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
            return@Column
        }

        connection.username?.takeIf { it.isNotBlank() }?.let { username ->
            Text(
                text = stringResource(Res.string.calium_tracking_connected_as, username),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textSecondary,
            )
        }
        Text(
            text = stringResource(
                Res.string.calium_tracking_last_sync,
                connection.lastSyncedAt?.take(10) ?: stringResource(Res.string.calium_tracking_never),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.textMuted,
        )

        if (!connection.configured) {
            Text(
                text = stringResource(Res.string.calium_tracking_not_configured),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.warning,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(Res.string.calium_tracking_not_configured_description),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
        }

        trackingServerErrorText(connection.error)?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        }
        actionFailure?.let { failure ->
            Text(
                text = caliumTrackingFailureText(failure),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        }

        Spacer(modifier = Modifier.height(2.dp))
        when {
            !connection.configured -> {
                if (connection.connected) {
                    DisconnectButton(enabled = actionsEnabled, onClick = onDisconnect)
                }
            }

            connection.requiresReauth -> {
                NuvioPrimaryButton(
                    text = stringResource(Res.string.calium_tracking_reconnect),
                    enabled = actionsEnabled,
                    onClick = onConnect,
                )
                DisconnectButton(enabled = actionsEnabled, onClick = onDisconnect)
            }

            connection.status == CaliumTrackingConnectionStatus.DISABLED -> {
                DisconnectButton(enabled = actionsEnabled, onClick = onDisconnect)
            }

            connection.connected -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NuvioPrimaryButton(
                        text = if (syncing) {
                            stringResource(Res.string.calium_tracking_syncing)
                        } else {
                            stringResource(Res.string.calium_tracking_sync)
                        },
                        modifier = Modifier.weight(1f),
                        enabled = actionsEnabled,
                        onClick = onSync,
                    )
                    DisconnectButton(enabled = actionsEnabled, onClick = onDisconnect)
                }
            }

            else -> {
                NuvioPrimaryButton(
                    text = stringResource(Res.string.calium_tracking_connect),
                    enabled = actionsEnabled,
                    onClick = onConnect,
                )
            }
        }
    }
}

@Composable
private fun DisconnectButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    TextButton(enabled = enabled, onClick = onClick) {
        Text(
            text = stringResource(Res.string.calium_tracking_disconnect),
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) tokens.colors.danger else tokens.colors.textDisabled,
        )
    }
}

@Composable
private fun TrackingStatusPill(text: String, color: Color) {
    val tokens = MaterialTheme.nuvio
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = tokens.shapes.chip,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun trackingStatus(connection: CaliumTrackingConnection): Pair<String, Color> {
    val tokens = MaterialTheme.nuvio
    return when {
        !connection.configured ->
            stringResource(Res.string.calium_tracking_not_configured) to tokens.colors.warning

        connection.requiresReauth ->
            stringResource(Res.string.calium_tracking_status_reconnect) to tokens.colors.warning

        connection.status == CaliumTrackingConnectionStatus.RETRYING ->
            stringResource(Res.string.calium_tracking_status_retrying) to tokens.colors.warning

        connection.status == CaliumTrackingConnectionStatus.DISABLED ->
            stringResource(Res.string.calium_tracking_status_disabled) to tokens.colors.textMuted

        connection.connected ->
            stringResource(Res.string.calium_tracking_status_connected) to tokens.colors.success

        else ->
            stringResource(Res.string.calium_tracking_status_disconnected) to tokens.colors.textMuted
    }
}

@Composable
private fun trackingServerErrorText(code: String?): String? {
    if (code.isNullOrBlank()) return null
    val parsed = CaliumTrackingErrorCode.fromWire(code)
        ?: return stringResource(Res.string.calium_tracking_error_generic)
    return caliumTrackingFailureText(CaliumTrackingFailure(parsed))
}

private data class TrackingActionFailure(
    val provider: CaliumTrackingProvider,
    val failure: CaliumTrackingFailure,
)
