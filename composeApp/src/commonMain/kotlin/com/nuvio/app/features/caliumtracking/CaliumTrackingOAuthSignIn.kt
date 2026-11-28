package com.nuvio.app.features.caliumtracking

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.auth.AuthSecondaryButton
import com.nuvio.app.features.auth.AuthTextSecondary
import com.nuvio.app.features.caliumaccount.CaliumAccountRuntime
import com.nuvio.app.features.caliumaccount.CaliumAuthRepository
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_tracking_error_already_linked
import nuvio.composeapp.generated.resources.calium_tracking_error_cancelled
import nuvio.composeapp.generated.resources.calium_tracking_error_network
import nuvio.composeapp.generated.resources.calium_tracking_error_not_configured
import nuvio.composeapp.generated.resources.calium_tracking_error_session
import nuvio.composeapp.generated.resources.calium_tracking_error_timeout
import nuvio.composeapp.generated.resources.calium_tracking_login_anilist
import nuvio.composeapp.generated.resources.calium_tracking_login_failed
import nuvio.composeapp.generated.resources.calium_tracking_login_mal
import nuvio.composeapp.generated.resources.calium_tracking_login_or
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Signed-out AniList / MyAnimeList sign-in for the Calium account panel.
 *
 * Configuration is read from the public `GET /api/integrations` response before any button is
 * rendered. If every provider is unconfigured (or the config request fails), this composable
 * emits nothing: no OAuth callback is wired and there is no dead action.
 */
@Composable
internal fun CaliumTrackingOAuthSignIn(
    auth: CaliumAuthRepository,
    modifier: Modifier = Modifier,
) {
    val repository = remember { CaliumTrackingRuntimeHolder.ensureInstalled() } ?: return
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    var configured by remember { mutableStateOf<Set<CaliumTrackingProvider>?>(null) }
    var busyProvider by remember { mutableStateOf<CaliumTrackingProvider?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(repository) {
        configured = when (val result = repository.providerConnections()) {
            is CaliumTrackingResult.Success -> result.value
                .filter { it.configured }
                .mapNotNull { it.provider }
                .toSet()
            is CaliumTrackingResult.Failure -> emptySet()
        }
    }

    val providers = configured ?: return
    if (providers.isEmpty()) return

    Column(
        modifier = modifier.padding(top = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(Res.string.calium_tracking_login_or),
            color = AuthTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        providers.sortedBy { it.ordinal }.forEach { provider ->
            AuthSecondaryButton(
                text = stringResource(
                    if (provider == CaliumTrackingProvider.ANILIST) {
                        Res.string.calium_tracking_login_anilist
                    } else {
                        Res.string.calium_tracking_login_mal
                    },
                ),
                enabled = busyProvider == null,
                height = 50.dp,
                scale = 1f,
                onClick = {
                    scope.launch {
                        busyProvider = provider
                        error = null
                        val attemptGeneration = auth.beginOAuthAttempt()
                        when (
                            val result = repository.signIn(provider) { url ->
                                runCatching { uriHandler.openUri(url) }.isSuccess
                            }
                        ) {
                            is CaliumTrackingResult.Failure -> {
                                error = getString(oauthErrorResource(result.error.code))
                            }
                            is CaliumTrackingResult.Success -> {
                                if (
                                    auth.acceptOAuthSession(
                                        session = result.value,
                                        attemptGeneration = attemptGeneration,
                                    ).isFailure
                                ) {
                                    error = getString(Res.string.calium_tracking_login_failed)
                                } else {
                                    CaliumAccountRuntime.components?.sync?.requestSync()
                                    auth.refreshCurrentUser()
                                }
                            }
                        }
                        busyProvider = null
                    }
                },
            )
        }
        error?.let { message ->
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun oauthErrorResource(code: CaliumTrackingErrorCode): StringResource = when (code) {
    CaliumTrackingErrorCode.NOT_CONFIGURED ->
        Res.string.calium_tracking_error_not_configured

    CaliumTrackingErrorCode.UNAUTHORIZED ->
        Res.string.calium_tracking_error_session

    CaliumTrackingErrorCode.CANCELLED ->
        Res.string.calium_tracking_error_cancelled

    CaliumTrackingErrorCode.TIMEOUT ->
        Res.string.calium_tracking_error_timeout

    CaliumTrackingErrorCode.NETWORK ->
        Res.string.calium_tracking_error_network

    CaliumTrackingErrorCode.ALREADY_LINKED,
    CaliumTrackingErrorCode.PROVIDER_ALREADY_CONNECTED ->
        Res.string.calium_tracking_error_already_linked

    else -> Res.string.calium_tracking_login_failed
}
