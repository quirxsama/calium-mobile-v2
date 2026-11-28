package com.nuvio.app.features.caliumnotifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import com.nuvio.app.features.caliumaccount.CaliumSessionStatus
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsSection
import com.nuvio.app.features.settings.SettingsSwitchRow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_notifications_settings_account_pending
import nuvio.composeapp.generated.resources.calium_notifications_settings_alerts_description
import nuvio.composeapp.generated.resources.calium_notifications_settings_alerts_title
import nuvio.composeapp.generated.resources.calium_notifications_settings_auto_download_description
import nuvio.composeapp.generated.resources.calium_notifications_settings_auto_download_title
import nuvio.composeapp.generated.resources.calium_notifications_settings_permission_denied
import nuvio.composeapp.generated.resources.calium_notifications_settings_permission_disable
import nuvio.composeapp.generated.resources.calium_notifications_settings_permission_retry
import nuvio.composeapp.generated.resources.calium_notifications_settings_section
import nuvio.composeapp.generated.resources.calium_notifications_settings_signed_out
import org.jetbrains.compose.resources.stringResource

/**
 * Calium-owned notification settings body.
 *
 * The settings shell only has to host this `LazyListScope` extension for
 * `SettingsPage.Notifications` on the Calium shell; all rows, state and strings belong to this
 * lane. Toggles are disabled until the notification state belongs to the signed-in account, so a
 * switch during an account transition can never write another account's preferences.
 */
internal fun LazyListScope.caliumNotificationsSettingsContent(isTablet: Boolean) {
    item(key = "calium-notifications-settings") {
        CaliumNotificationsSettingsCard(isTablet = isTablet)
    }
}

@Composable
private fun CaliumNotificationsSettingsCard(isTablet: Boolean) {
    val components = CaliumAccountRuntime.components
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }

    if (components == null) {
        SettingsSection(
            title = stringResource(Res.string.calium_notifications_settings_section),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsStatusText(
                    text = stringResource(Res.string.calium_notifications_settings_signed_out),
                    isTablet = isTablet,
                )
            }
        }
        return
    }

    val authState by components.auth.state.collectAsStateWithLifecycle()
    val notificationState by components.notifications.state.collectAsStateWithLifecycle()
    val currentAccountId = authState.user?.id
    val signedIn = authState.status == CaliumSessionStatus.SignedIn && currentAccountId != null
    val isCurrentAccount = isCurrentNotificationAccount(
        signedIn = signedIn,
        authAccountId = currentAccountId,
        notificationAccountId = notificationState.accountId,
    )
    val togglesEnabled = isCurrentAccount && !busy
    val permissionRevoked = isCurrentAccount &&
        notificationState.notificationsEnabled &&
        !notificationState.permissionGranted

    SettingsSection(
        title = stringResource(Res.string.calium_notifications_settings_section),
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            SettingsSwitchRow(
                title = stringResource(Res.string.calium_notifications_settings_alerts_title),
                description = stringResource(Res.string.calium_notifications_settings_alerts_description),
                checked = notificationState.notificationsEnabled,
                enabled = togglesEnabled,
                isTablet = isTablet,
                onCheckedChange = { enabled ->
                    busy = true
                    scope.launch {
                        try {
                            val applied = components.notifications.setNotificationsEnabled(enabled)
                            permissionDenied = enabled && !applied
                        } finally {
                            busy = false
                        }
                    }
                },
            )
            SettingsGroupDivider(isTablet = isTablet)
            SettingsSwitchRow(
                title = stringResource(Res.string.calium_notifications_settings_auto_download_title),
                description = stringResource(Res.string.calium_notifications_settings_auto_download_description),
                checked = notificationState.autoDownloadEnabled,
                enabled = togglesEnabled,
                isTablet = isTablet,
                onCheckedChange = { enabled ->
                    busy = true
                    scope.launch {
                        try {
                            components.notifications.setAutoDownloadEnabled(enabled)
                        } finally {
                            busy = false
                        }
                    }
                },
            )
            if (permissionRevoked) {
                SettingsGroupDivider(isTablet = isTablet)
                NotificationPermissionActions(
                    isTablet = isTablet,
                    enabled = !busy,
                    onRetry = {
                        busy = true
                        scope.launch {
                            try {
                                permissionDenied = !components.notifications.requestPermission()
                            } finally {
                                busy = false
                            }
                        }
                    },
                    onDisable = {
                        busy = true
                        scope.launch {
                            try {
                                components.notifications.setNotificationsEnabled(false)
                                permissionDenied = false
                            } finally {
                                busy = false
                            }
                        }
                    },
                )
            }
        }
    }

    when {
        !signedIn -> SettingsStatusText(
            text = stringResource(Res.string.calium_notifications_settings_signed_out),
            isTablet = isTablet,
        )

        !isCurrentAccount -> SettingsStatusText(
            text = stringResource(Res.string.calium_notifications_settings_account_pending),
            isTablet = isTablet,
        )

        permissionDenied || permissionRevoked ->
            SettingsStatusText(
                text = stringResource(Res.string.calium_notifications_settings_permission_denied),
                isTablet = isTablet,
                isError = true,
            )
    }
}

@Composable
private fun NotificationPermissionActions(
    isTablet: Boolean,
    enabled: Boolean,
    onRetry: () -> Unit,
    onDisable: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isTablet) 20.dp else 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onRetry, enabled = enabled) {
            Text(stringResource(Res.string.calium_notifications_settings_permission_retry))
        }
        TextButton(onClick = onDisable, enabled = enabled) {
            Text(stringResource(Res.string.calium_notifications_settings_permission_disable))
        }
    }
}

@Composable
private fun SettingsStatusText(
    text: String,
    isTablet: Boolean,
    isError: Boolean = false,
) {
    Text(
        text = text,
        modifier = Modifier.padding(
            horizontal = if (isTablet) 20.dp else 16.dp,
            vertical = 12.dp,
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = if (isError) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}
