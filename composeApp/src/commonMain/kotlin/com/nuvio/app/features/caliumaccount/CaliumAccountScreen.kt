package com.nuvio.app.features.caliumaccount

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.features.auth.AuthFieldBackground
import com.nuvio.app.features.auth.AuthFieldBorder
import com.nuvio.app.features.auth.AuthPrimaryButton
import com.nuvio.app.features.auth.AuthSecondaryButton
import com.nuvio.app.features.auth.AuthTextPrimary
import com.nuvio.app.features.auth.AuthTextSecondary
import com.nuvio.app.features.caliumtracking.CaliumTrackingOAuthSignIn
import com.nuvio.app.features.settings.AppBrandWordmark
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_auth_already_have_account
import nuvio.composeapp.generated.resources.compose_auth_create_account
import nuvio.composeapp.generated.resources.compose_auth_dont_have_account
import nuvio.composeapp.generated.resources.compose_auth_email
import nuvio.composeapp.generated.resources.compose_auth_password
import nuvio.composeapp.generated.resources.compose_auth_sign_in
import nuvio.composeapp.generated.resources.compose_auth_sign_up
import nuvio.composeapp.generated.resources.compose_calium_account_expired
import nuvio.composeapp.generated.resources.compose_calium_account_email_only_hint
import nuvio.composeapp.generated.resources.compose_calium_account_favorites
import nuvio.composeapp.generated.resources.compose_calium_account_history
import nuvio.composeapp.generated.resources.compose_calium_account_not_configured
import nuvio.composeapp.generated.resources.compose_calium_account_offline
import nuvio.composeapp.generated.resources.compose_calium_account_pending
import nuvio.composeapp.generated.resources.compose_calium_account_sign_out
import nuvio.composeapp.generated.resources.compose_calium_account_signed_in_as
import nuvio.composeapp.generated.resources.compose_calium_account_sync_now
import nuvio.composeapp.generated.resources.compose_calium_account_username
import org.jetbrains.compose.resources.stringResource

/**
 * Calium account surface: login, register, restored session, manual sync and sign-out.
 *
 * Shell handoff: render this instead of the hosted `AuthScreen` and route the app gate on
 * [CaliumAccountRuntime.components]`.auth.state`. Until a [CaliumRequestExecutor] is installed
 * the screen says the transport is missing; it never falls back to the hosted Nuvio account.
 */
@Composable
internal fun CaliumAccountScreen(modifier: Modifier = Modifier) {
    val components = CaliumAccountRuntime.components
    if (components == null) {
        NotConfiguredScreen(modifier)
        return
    }

    val authState by components.auth.state.collectAsState()
    val syncState by components.sync.state.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(components) {
        CaliumAccountRuntime.initialize()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppBrandWordmark(modifier = Modifier.height(38.dp))
            Spacer(modifier = Modifier.height(36.dp))

            when (authState.status) {
                CaliumSessionStatus.Loading -> Text(
                    text = "…",
                    color = AuthTextSecondary,
                )
                CaliumSessionStatus.SignedOut,
                CaliumSessionStatus.Expired ->
                    CaliumAccountSignInPanel(
                        auth = components.auth,
                        isExpired = authState.status == CaliumSessionStatus.Expired,
                        cachedUser = authState.user,
                    )
                CaliumSessionStatus.SignedIn -> CaliumSessionContent(
                    user = authState.user,
                    offline = authState.offline,
                    syncState = syncState,
                    onSyncNow = { scope.launch { components.sync.syncNow() } },
                    onSignOut = { scope.launch { components.auth.signOut() } },
                )
            }
        }
    }
}

@Composable
private fun NotConfiguredScreen(modifier: Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(Res.string.compose_calium_account_not_configured),
            color = AuthTextSecondary,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
internal fun CaliumAccountSignInPanel(
    auth: CaliumAuthRepository,
    isExpired: Boolean,
    cachedUser: CaliumAccountUser?,
    modifier: Modifier = Modifier,
) {
    val error by auth.error.collectAsState()
    val scope = rememberCoroutineScope()
    Column(modifier = modifier) {
        CaliumSignInContent(
            isExpired = isExpired,
            cachedUser = cachedUser,
            error = error,
            onSignIn = { email, password -> scope.launch { auth.signIn(email, password) } },
            onRegister = { email, username, password ->
                scope.launch { auth.register(email, username, password) }
            },
            onClearError = auth::clearError,
        )
        CaliumTrackingOAuthSignIn(auth = auth)
    }
}

/**
 * The Calium login endpoint resolves the account by email only. A username typed into the
 * identifier field can never authenticate, so the UI must not leave that submit state unexplained.
 */
internal fun caliumSignInEmailAccepted(value: String): Boolean = value.trim().contains('@')

@Composable
private fun CaliumSignInContent(
    isExpired: Boolean,
    cachedUser: CaliumAccountUser?,
    error: String?,
    onSignIn: (String, String) -> Unit,
    onRegister: (String, String, String) -> Unit,
    onClearError: () -> Unit,
) {
    var isRegister by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    if (isExpired) {
        Text(
            text = stringResource(Res.string.compose_calium_account_expired),
            color = AuthTextSecondary,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(12.dp))
    }
    cachedUser?.let { user ->
        Text(
            text = "${stringResource(Res.string.compose_calium_account_signed_in_as)} ${user.username}",
            color = AuthTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(12.dp))
    }

    CaliumTextField(
        value = email,
        onValueChange = {
            email = it
            onClearError()
        },
        placeholder = stringResource(Res.string.compose_auth_email),
        keyboardType = KeyboardType.Email,
        imeAction = ImeAction.Next,
    )
    val emailIdentifierAccepted = caliumSignInEmailAccepted(email)
    if (email.isNotEmpty() && !emailIdentifierAccepted) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(Res.string.compose_calium_account_email_only_hint),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Spacer(modifier = Modifier.height(12.dp))

    if (isRegister) {
        CaliumTextField(
            value = username,
            onValueChange = {
                username = it
                onClearError()
            },
            placeholder = stringResource(Res.string.compose_calium_account_username),
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Next,
        )
        Spacer(modifier = Modifier.height(12.dp))
    }

    CaliumTextField(
        value = password,
        onValueChange = {
            password = it
            onClearError()
        },
        placeholder = stringResource(Res.string.compose_auth_password),
        keyboardType = KeyboardType.Password,
        imeAction = ImeAction.Done,
        isPassword = true,
    )

    error?.let { message ->
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    Spacer(modifier = Modifier.height(20.dp))

    val canSubmit = emailIdentifierAccepted &&
        password.length >= 6 &&
        (!isRegister || username.isNotBlank())
    AuthPrimaryButton(
        text = if (isRegister) {
            stringResource(Res.string.compose_auth_create_account)
        } else {
            stringResource(Res.string.compose_auth_sign_in)
        },
        isLoading = false,
        enabled = canSubmit,
        height = 54.dp,
        scale = 1f,
        onClick = {
            val identifier = email.trim()
            if (isRegister) onRegister(identifier, username, password) else onSignIn(identifier, password)
        },
    )

    Spacer(modifier = Modifier.height(14.dp))

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (isRegister) {
                stringResource(Res.string.compose_auth_already_have_account).trimEnd()
            } else {
                stringResource(Res.string.compose_auth_dont_have_account).trimEnd()
            },
            color = AuthTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = if (isRegister) {
                stringResource(Res.string.compose_auth_sign_in)
            } else {
                stringResource(Res.string.compose_auth_sign_up)
            },
            modifier = Modifier.clickable {
                isRegister = !isRegister
                onClearError()
            },
            color = AuthTextPrimary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun CaliumSessionContent(
    user: CaliumAccountUser?,
    offline: Boolean,
    syncState: CaliumAccountSyncStatus,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
) {
    Text(
        text = stringResource(Res.string.compose_calium_account_signed_in_as),
        color = AuthTextSecondary,
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        text = user?.displayName?.takeIf { it.isNotBlank() } ?: user?.username.orEmpty(),
        color = AuthTextPrimary,
        style = MaterialTheme.typography.headlineSmall,
    )
    user?.email?.let { email ->
        Text(
            text = email,
            color = AuthTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    if (offline) {
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(Res.string.compose_calium_account_offline),
            color = AuthTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }

    Spacer(modifier = Modifier.height(20.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        CountColumn(stringResource(Res.string.compose_calium_account_history), syncState.historyCount)
        CountColumn(stringResource(Res.string.compose_calium_account_favorites), syncState.favoriteCount)
        CountColumn(
            stringResource(Res.string.compose_calium_account_pending),
            syncState.pendingUpserts + syncState.pendingDeletes,
        )
    }

    syncState.error?.let { message ->
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }

    Spacer(modifier = Modifier.height(24.dp))
    AuthPrimaryButton(
        text = stringResource(Res.string.compose_calium_account_sync_now),
        isLoading = syncState.isSyncing,
        enabled = !syncState.isSyncing,
        height = 52.dp,
        scale = 1f,
        onClick = onSyncNow,
    )
    Spacer(modifier = Modifier.height(12.dp))
    AuthSecondaryButton(
        text = stringResource(Res.string.compose_calium_account_sign_out),
        enabled = !syncState.isSyncing,
        height = 52.dp,
        scale = 1f,
        onClick = onSignOut,
    )
}

@Composable
private fun CountColumn(label: String, value: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value.toString(),
            color = AuthTextPrimary,
            fontSize = 22.sp,
        )
        Text(
            text = label,
            color = AuthTextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun CaliumTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType,
    imeAction: ImeAction,
    isPassword: Boolean = false,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(AuthFieldBackground, shape)
            .border(1.dp, AuthFieldBorder, shape)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                color = AuthTextSecondary,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = AuthTextPrimary),
            cursorBrush = SolidColor(AuthTextPrimary),
            visualTransformation = if (isPassword) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = imeAction,
            ),
            keyboardActions = KeyboardActions.Default,
        )
    }
}
