package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.caliumaccount.CaliumAccountComponents
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import com.nuvio.app.features.caliumaccount.CaliumAccountSignInPanel
import com.nuvio.app.features.caliumaccount.CaliumAccountState
import com.nuvio.app.features.caliumaccount.CaliumAvatarRejection
import com.nuvio.app.features.caliumaccount.CaliumAvatarRules
import com.nuvio.app.features.caliumaccount.CaliumAvatarUpdate
import com.nuvio.app.features.caliumaccount.CaliumProfileUpdate
import com.nuvio.app.features.caliumaccount.CaliumSessionStatus
import com.nuvio.app.features.caliumtracking.CaliumTrackingRuntimeHolder
import com.nuvio.app.features.caliumtracking.CaliumTrackingSettingsCard
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.calium_account_avatar_invalid_url
import nuvio.composeapp.generated.resources.calium_account_avatar_too_large
import nuvio.composeapp.generated.resources.calium_account_avatar_unsupported
import nuvio.composeapp.generated.resources.calium_account_bio
import nuvio.composeapp.generated.resources.calium_account_change_password
import nuvio.composeapp.generated.resources.calium_account_confirm_password
import nuvio.composeapp.generated.resources.calium_account_current_password
import nuvio.composeapp.generated.resources.calium_account_delete_confirm_password
import nuvio.composeapp.generated.resources.calium_account_delete_password
import nuvio.composeapp.generated.resources.calium_account_display_name
import nuvio.composeapp.generated.resources.calium_account_new_password
import nuvio.composeapp.generated.resources.calium_account_password_changed
import nuvio.composeapp.generated.resources.calium_account_password_mismatch
import nuvio.composeapp.generated.resources.calium_account_password_title
import nuvio.composeapp.generated.resources.calium_account_password_too_short
import nuvio.composeapp.generated.resources.calium_account_privacy_comments
import nuvio.composeapp.generated.resources.calium_account_privacy_history
import nuvio.composeapp.generated.resources.calium_account_privacy_lists
import nuvio.composeapp.generated.resources.calium_account_privacy_private
import nuvio.composeapp.generated.resources.calium_account_privacy_profile
import nuvio.composeapp.generated.resources.calium_account_privacy_title
import nuvio.composeapp.generated.resources.calium_account_profile_title
import nuvio.composeapp.generated.resources.calium_account_recover
import nuvio.composeapp.generated.resources.calium_account_save
import nuvio.composeapp.generated.resources.calium_account_save_failed
import nuvio.composeapp.generated.resources.calium_account_saved
import nuvio.composeapp.generated.resources.calium_account_saving
import nuvio.composeapp.generated.resources.compose_settings_page_account
import nuvio.composeapp.generated.resources.auth_account_deletion_failed
import nuvio.composeapp.generated.resources.settings_account_delete_account
import nuvio.composeapp.generated.resources.settings_account_delete_account_description
import nuvio.composeapp.generated.resources.settings_account_delete_confirm_message
import nuvio.composeapp.generated.resources.settings_account_delete_confirm_title
import nuvio.composeapp.generated.resources.settings_account_email
import nuvio.composeapp.generated.resources.settings_account_not_signed_in
import nuvio.composeapp.generated.resources.settings_account_sign_out
import nuvio.composeapp.generated.resources.settings_account_sign_out_confirm_message
import nuvio.composeapp.generated.resources.settings_account_sign_out_confirm_title
import nuvio.composeapp.generated.resources.settings_account_status
import nuvio.composeapp.generated.resources.settings_account_status_anonymous
import nuvio.composeapp.generated.resources.settings_account_status_expired
import nuvio.composeapp.generated.resources.settings_account_status_offline
import nuvio.composeapp.generated.resources.settings_account_status_signed_in
import nuvio.composeapp.generated.resources.settings_account_username
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.accountSettingsContent(
    isTablet: Boolean,
) {
    item {
        AccountSettingsBody(isTablet = isTablet)
    }
}

@Composable
private fun AccountSettingsBody(
    isTablet: Boolean,
) {
    val calium = CaliumAccountRuntime.components
    if (calium != null) {
        CaliumAccountSettingsBody(components = calium, isTablet = isTablet)
    } else {
        HostedAccountSettingsBody(isTablet = isTablet)
    }
}

/**
 * Calium account settings: identity, editable profile/privacy, password, expiry recovery and
 * sign-out. Deletion is linked because the real `POST /api/account/delete` contract and tests
 * exist; it requires an explicit warning and the account password.
 */
@Composable
private fun CaliumAccountSettingsBody(
    components: CaliumAccountComponents,
    isTablet: Boolean,
) {
    val authState by components.auth.state.collectAsStateWithLifecycle()
    val authError by components.auth.error.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDeletePassword by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var recovering by remember { mutableStateOf(false) }
    val restoreError = stringResource(Res.string.calium_account_save_failed)
    val signedIn = authState.status == CaliumSessionStatus.SignedIn
    val signedInOrExpired = signedIn || authState.status == CaliumSessionStatus.Expired

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NuvioSurfaceCard {
            Text(
                text = stringResource(Res.string.compose_settings_page_account),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(14.dp))

            when (authState.status) {
                CaliumSessionStatus.SignedIn,
                CaliumSessionStatus.Expired -> {
                    val statusText = when {
                        authState.status == CaliumSessionStatus.Expired ->
                            stringResource(Res.string.settings_account_status_expired)
                        authState.offline -> stringResource(Res.string.settings_account_status_offline)
                        else -> stringResource(Res.string.settings_account_status_signed_in)
                    }
                    AccountInfoRow(
                        label = stringResource(Res.string.settings_account_status),
                        value = statusText,
                        valueColor = MaterialTheme.colorScheme.primary,
                    )
                    authState.user?.username?.takeIf { it.isNotBlank() }?.let { username ->
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountInfoRow(
                            label = stringResource(Res.string.settings_account_username),
                            value = username,
                        )
                    }
                    authState.user?.email?.takeIf { it.isNotBlank() }?.let { email ->
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountInfoRow(
                            label = stringResource(Res.string.settings_account_email),
                            value = email,
                        )
                    }
                    if (signedIn && authState.offline) {
                        Spacer(modifier = Modifier.height(14.dp))
                        NuvioPrimaryButton(
                            text = stringResource(Res.string.calium_account_recover),
                            enabled = !recovering,
                            onClick = {
                                recovering = true
                                scope.launch {
                                    components.auth.refreshCurrentUser()
                                    recovering = false
                                }
                            },
                        )
                    }
                    if (authState.status == CaliumSessionStatus.Expired) {
                        Spacer(modifier = Modifier.height(14.dp))
                        CaliumAccountSignInPanel(
                            auth = components.auth,
                            isExpired = true,
                            cachedUser = authState.user,
                        )
                    }
                }
                CaliumSessionStatus.SignedOut -> {
                    Text(
                        text = stringResource(Res.string.settings_account_not_signed_in),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    CaliumAccountSignInPanel(
                        auth = components.auth,
                        isExpired = false,
                        cachedUser = authState.user,
                    )
                }
                CaliumSessionStatus.Loading -> {
                    Text(
                        text = "…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (signedIn) {
            CaliumTrackingSettingsCard(
                repository = CaliumTrackingRuntimeHolder.ensureInstalled(),
            )
            CaliumProfileEditor(
                components = components,
                authState = authState,
                isTablet = isTablet,
                authError = authError,
            )
            CaliumPasswordEditor(
                components = components,
                authError = authError,
            )
            DeleteAccountCard(
                errorMessage = deleteError,
                onDeleteClick = {
                    deleteError = null
                    showDeleteConfirm = true
                },
            )
        }

        if (signedInOrExpired) {
            NuvioPrimaryButton(
                text = stringResource(Res.string.settings_account_sign_out),
                onClick = { showSignOutConfirm = true },
            )
        }
    }

    NuvioStatusModal(
        title = stringResource(Res.string.settings_account_sign_out_confirm_title),
        message = stringResource(Res.string.settings_account_sign_out_confirm_message),
        isVisible = showSignOutConfirm,
        confirmText = stringResource(Res.string.settings_account_sign_out),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            showSignOutConfirm = false
            scope.launch { components.auth.signOut() }
        },
        onDismiss = { showSignOutConfirm = false },
    )

    NuvioStatusModal(
        title = stringResource(Res.string.settings_account_delete_confirm_title),
        message = stringResource(Res.string.settings_account_delete_confirm_message),
        isVisible = showDeleteConfirm,
        destructive = true,
        confirmText = stringResource(Res.string.settings_account_delete_account),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            showDeleteConfirm = false
            deleteError = null
            showDeletePassword = true
        },
        onDismiss = { showDeleteConfirm = false },
    )

    if (showDeletePassword) {
        CaliumDeletePasswordDialog(
            isBusy = deleting,
            errorMessage = deleteError,
            onDismiss = {
                if (!deleting) {
                    showDeletePassword = false
                }
            },
            onConfirm = { password ->
                deleting = true
                scope.launch {
                    val result = CaliumAccountRuntime.deleteAccount(password)
                    deleting = false
                    if (result.isSuccess) {
                        showDeletePassword = false
                    } else {
                        deleteError = components.auth.error.value
                            ?: result.exceptionOrNull()?.message
                            ?: restoreError
                    }
                }
            },
        )
    }
}

@Composable
private fun CaliumProfileEditor(
    components: CaliumAccountComponents,
    authState: CaliumAccountState,
    isTablet: Boolean,
    authError: String?,
) {
    val scope = rememberCoroutineScope()
    val user = authState.user
    var displayName by rememberSaveable(user?.id, user?.displayName) {
        mutableStateOf(user?.displayName.orEmpty())
    }
    var bio by rememberSaveable(user?.id, user?.bio) {
        mutableStateOf(user?.bio.orEmpty())
    }
    // A picked avatar can be a multi-megabyte data URL, so it must not enter saved UI state.
    var avatarUrl by remember(user?.id, user?.avatarUrl) {
        mutableStateOf(user?.avatarUrl.orEmpty())
    }
    var profilePublic by rememberSaveable(user?.id, user?.profilePublic) {
        mutableStateOf(user?.profilePublic ?: true)
    }
    var listsPublic by rememberSaveable(user?.id, user?.listsPublic) {
        mutableStateOf(user?.listsPublic ?: true)
    }
    var historyPublic by rememberSaveable(user?.id, user?.historyPublic) {
        mutableStateOf(user?.historyPublic ?: true)
    }
    var commentsPublic by rememberSaveable(user?.id, user?.commentsPublic) {
        mutableStateOf(user?.commentsPublic ?: true)
    }
    var isPrivate by rememberSaveable(user?.id, user?.isPrivate) {
        mutableStateOf(user?.isPrivate ?: false)
    }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    val savedText = stringResource(Res.string.calium_account_saved)
    val saveFailedText = stringResource(Res.string.calium_account_save_failed)
    val avatarTooLargeText = stringResource(Res.string.calium_account_avatar_too_large)
    val avatarUnsupportedText = stringResource(Res.string.calium_account_avatar_unsupported)
    val avatarInvalidUrlText = stringResource(Res.string.calium_account_avatar_invalid_url)
    val tokens = MaterialTheme.nuvio

    NuvioSurfaceCard {
        Text(
            text = stringResource(Res.string.calium_account_profile_title),
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(12.dp))
        CaliumProfileTextField(
            value = displayName,
            onValueChange = { displayName = it },
            label = stringResource(Res.string.calium_account_display_name),
            enabled = !saving,
        )
        Spacer(modifier = Modifier.height(10.dp))
        CaliumProfileTextField(
            value = bio,
            onValueChange = { bio = it },
            label = stringResource(Res.string.calium_account_bio),
            enabled = !saving,
            minLines = 3,
        )
        CaliumAvatarEditor(
            avatarUrl = avatarUrl,
            onAvatarUrlChange = { avatarUrl = it },
            enabled = !saving,
            catalog = components.avatars,
        )

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(Res.string.calium_account_privacy_title),
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        SettingsSwitchRow(
            title = stringResource(Res.string.calium_account_privacy_profile),
            checked = profilePublic,
            enabled = !saving,
            isTablet = isTablet,
            horizontalPadding = 0.dp,
        ) { profilePublic = it }
        SettingsSwitchRow(
            title = stringResource(Res.string.calium_account_privacy_lists),
            checked = listsPublic,
            enabled = !saving,
            isTablet = isTablet,
            horizontalPadding = 0.dp,
        ) { listsPublic = it }
        SettingsSwitchRow(
            title = stringResource(Res.string.calium_account_privacy_history),
            checked = historyPublic,
            enabled = !saving,
            isTablet = isTablet,
            horizontalPadding = 0.dp,
        ) { historyPublic = it }
        SettingsSwitchRow(
            title = stringResource(Res.string.calium_account_privacy_comments),
            checked = commentsPublic,
            enabled = !saving,
            isTablet = isTablet,
            horizontalPadding = 0.dp,
        ) { commentsPublic = it }
        SettingsSwitchRow(
            title = stringResource(Res.string.calium_account_privacy_private),
            checked = isPrivate,
            enabled = !saving,
            isTablet = isTablet,
            horizontalPadding = 0.dp,
        ) { isPrivate = it }

        message?.let { text ->
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (messageIsError) tokens.colors.danger else MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        NuvioPrimaryButton(
            text = if (saving) {
                stringResource(Res.string.calium_account_saving)
            } else {
                stringResource(Res.string.calium_account_save)
            },
            enabled = !saving,
            onClick = {
                saving = true
                message = null
                scope.launch {
                    val nextAvatar = avatarUrl.trim()
                    val currentAvatar = user?.avatarUrl.orEmpty().trim()
                    val avatarUpdate = if (nextAvatar == currentAvatar) {
                        null
                    } else {
                        val rejection = CaliumAvatarRules.validate(nextAvatar)
                        if (rejection != null) {
                            saving = false
                            messageIsError = true
                            message = when (rejection) {
                                CaliumAvatarRejection.TooLarge -> avatarTooLargeText
                                CaliumAvatarRejection.UnsupportedFormat -> avatarUnsupportedText
                                CaliumAvatarRejection.InvalidUrl -> avatarInvalidUrlText
                            }
                            return@launch
                        }
                        if (nextAvatar.isEmpty()) CaliumAvatarUpdate.Clear else CaliumAvatarUpdate.Value(nextAvatar)
                    }
                    val result = components.auth.updateProfile(
                        CaliumProfileUpdate(
                            displayName = displayName.trim().takeIf { it.isNotEmpty() },
                            bio = bio.trim().takeIf { it.isNotEmpty() },
                            profilePublic = profilePublic,
                            listsPublic = listsPublic,
                            historyPublic = historyPublic,
                            commentsPublic = commentsPublic,
                            isPrivate = isPrivate,
                            avatar = avatarUpdate,
                        ),
                    )
                    saving = false
                    messageIsError = result.isFailure
                    message = if (result.isSuccess) savedText else components.auth.error.value ?: authError ?: saveFailedText
                }
            },
        )
    }
}

@Composable
private fun CaliumPasswordEditor(
    components: CaliumAccountComponents,
    authError: String?,
) {
    val scope = rememberCoroutineScope()
    var currentPassword by rememberSaveable { mutableStateOf("") }
    var newPassword by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    val mismatchText = stringResource(Res.string.calium_account_password_mismatch)
    val tooShortText = stringResource(Res.string.calium_account_password_too_short)
    val changedText = stringResource(Res.string.calium_account_password_changed)
    val failedText = stringResource(Res.string.calium_account_save_failed)
    val tokens = MaterialTheme.nuvio
    val mismatch = newPassword.isNotEmpty() && newPassword != confirmPassword
    val tooShort = newPassword.isNotEmpty() && newPassword.length < 6
    val canSubmit = currentPassword.isNotEmpty() && newPassword.length >= 6 && !mismatch && !saving

    NuvioSurfaceCard {
        Text(
            text = stringResource(Res.string.calium_account_password_title),
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(12.dp))
        SettingsSecretTextField(
            value = currentPassword,
            onValueChange = { currentPassword = it },
            label = stringResource(Res.string.calium_account_current_password),
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving,
            imeAction = ImeAction.Next,
        )
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSecretTextField(
            value = newPassword,
            onValueChange = { newPassword = it },
            label = stringResource(Res.string.calium_account_new_password),
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving,
            isError = tooShort,
            imeAction = ImeAction.Next,
        )
        Spacer(modifier = Modifier.height(10.dp))
        SettingsSecretTextField(
            value = confirmPassword,
            onValueChange = { confirmPassword = it },
            label = stringResource(Res.string.calium_account_confirm_password),
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving,
            isError = mismatch,
            imeAction = ImeAction.Done,
        )
        if (tooShort) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = tooShortText,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        } else if (mismatch) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = mismatchText,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        }
        message?.let { text ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (messageIsError) tokens.colors.danger else MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        NuvioPrimaryButton(
            text = stringResource(Res.string.calium_account_change_password),
            enabled = canSubmit,
            onClick = {
                saving = true
                message = null
                scope.launch {
                    val result = components.auth.changePassword(currentPassword, newPassword)
                    saving = false
                    messageIsError = result.isFailure
                    message = if (result.isSuccess) changedText else components.auth.error.value ?: authError ?: failedText
                    if (result.isSuccess) {
                        currentPassword = ""
                        newPassword = ""
                        confirmPassword = ""
                    }
                }
            },
        )
    }
}

@Composable
private fun CaliumProfileTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = minLines == 1,
        minLines = minLines,
        label = { Text(label) },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f),
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            disabledContainerColor = MaterialTheme.colorScheme.surface,
        ),
    )
}

@Composable
private fun CaliumDeletePasswordDialog(
    isBusy: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var password by rememberSaveable { mutableStateOf("") }
    val tokens = MaterialTheme.nuvio

    DialogSurface(
        onDismissRequest = {
            if (!isBusy) onDismiss()
        },
        title = stringResource(Res.string.settings_account_delete_confirm_title),
    ) {
        Text(
            text = stringResource(Res.string.calium_account_delete_confirm_password),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textMuted,
        )
        SettingsSecretTextField(
            value = password,
            onValueChange = { password = it },
            label = stringResource(Res.string.calium_account_delete_password),
            modifier = Modifier.fillMaxWidth(),
            enabled = !isBusy,
        )
        errorMessage?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        }
        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
                enabled = !isBusy,
            )
            DialogButton(
                text = stringResource(Res.string.settings_account_delete_account),
                onClick = { onConfirm(password) },
                enabled = password.isNotBlank() && !isBusy,
                style = DialogButtonStyle.Destructive,
                loading = isBusy,
            )
        }
    }
}

@Composable
private fun HostedAccountSettingsBody(
    isTablet: Boolean,
) {
    val authState by AuthRepository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeletingAccount by remember { mutableStateOf(false) }
    var deleteErrorMessage by remember { mutableStateOf<String?>(null) }
    val deleteAccountFallbackMessage = stringResource(Res.string.auth_account_deletion_failed)
    val canDeleteAccount = AppFeaturePolicy.accountDeletionEnabled && authState is AuthState.Authenticated

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NuvioSurfaceCard {
            Text(
                text = stringResource(Res.string.compose_settings_page_account),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(14.dp))

            when (val state = authState) {
                is AuthState.Authenticated -> {
                    AccountInfoRow(
                        label = stringResource(Res.string.settings_account_status),
                        value = if (state.isAnonymous) {
                            stringResource(Res.string.settings_account_status_anonymous)
                        } else {
                            stringResource(Res.string.settings_account_status_signed_in)
                        },
                        valueColor = MaterialTheme.colorScheme.primary,
                    )
                    state.email?.takeUnless { state.isAnonymous }?.let { email ->
                        Spacer(modifier = Modifier.height(8.dp))
                        AccountInfoRow(
                            label = stringResource(Res.string.settings_account_email),
                            value = email,
                        )
                    }
                }
                else -> {
                    Text(
                        text = stringResource(Res.string.settings_account_not_signed_in),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        NuvioPrimaryButton(
            text = stringResource(Res.string.settings_account_sign_out),
            onClick = { showSignOutConfirm = true },
        )

        if (canDeleteAccount) {
            DeleteAccountCard(
                errorMessage = deleteErrorMessage,
                onDeleteClick = {
                    deleteErrorMessage = null
                    showDeleteConfirm = true
                },
            )
        }
    }

    NuvioStatusModal(
        title = stringResource(Res.string.settings_account_sign_out_confirm_title),
        message = stringResource(Res.string.settings_account_sign_out_confirm_message),
        isVisible = showSignOutConfirm,
        confirmText = stringResource(Res.string.settings_account_sign_out),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            showSignOutConfirm = false
            scope.launch { AuthRepository.signOut() }
        },
        onDismiss = { showSignOutConfirm = false },
    )

    NuvioStatusModal(
        title = stringResource(Res.string.settings_account_delete_confirm_title),
        message = stringResource(Res.string.settings_account_delete_confirm_message),
        isVisible = showDeleteConfirm,
        isBusy = isDeletingAccount,
        destructive = true,
        confirmText = stringResource(Res.string.settings_account_delete_account),
        dismissText = stringResource(Res.string.action_cancel),
        onConfirm = {
            if (isDeletingAccount) return@NuvioStatusModal
            isDeletingAccount = true
            scope.launch {
                val result = AuthRepository.deleteAccount()
                isDeletingAccount = false
                showDeleteConfirm = false
                deleteErrorMessage = if (result.isSuccess) {
                    null
                } else {
                    AuthRepository.error.value
                        ?: result.exceptionOrNull()?.message
                        ?: deleteAccountFallbackMessage
                }
            }
        },
        onDismiss = {
            if (!isDeletingAccount) {
                showDeleteConfirm = false
            }
        },
    )
}

@Composable
private fun DeleteAccountCard(
    errorMessage: String?,
    onDeleteClick: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio

    NuvioSurfaceCard {
        Text(
            text = stringResource(Res.string.settings_account_delete_account),
            style = MaterialTheme.typography.titleMedium,
            color = tokens.colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(Res.string.settings_account_delete_account_description),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textMuted,
        )
        errorMessage?.let { message ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.danger,
            )
        }
        Spacer(modifier = Modifier.height(14.dp))
        Button(
            onClick = onDeleteClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(NuvioTokens.Space.s48 + NuvioTokens.Space.s4),
            shape = tokens.shapes.button,
            colors = ButtonDefaults.buttonColors(
                containerColor = tokens.colors.danger,
                contentColor = tokens.colors.textInverse,
            ),
        ) {
            Text(
                text = stringResource(Res.string.settings_account_delete_account),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AccountInfoRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = valueColor,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
