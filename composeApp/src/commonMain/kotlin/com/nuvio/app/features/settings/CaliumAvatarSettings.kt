package com.nuvio.app.features.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.core.calium.CaliumRuntimeHolder
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.caliumaccount.CaliumAvatarMaxBytes
import com.nuvio.app.features.caliumaccount.CaliumAvatarPreset
import com.nuvio.app.features.caliumaccount.CaliumAvatarRepository
import com.nuvio.app.features.caliumaccount.CaliumAvatarRules
import com.nuvio.app.features.caliumaccount.CaliumAvatarTooLargeException
import com.nuvio.app.features.caliumaccount.rememberCaliumAvatarPicker
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_account_avatar_gallery_loading
import nuvio.composeapp.generated.resources.calium_account_avatar_gallery_load_failed
import nuvio.composeapp.generated.resources.calium_account_avatar_gallery_popular
import nuvio.composeapp.generated.resources.calium_account_avatar_gallery_source
import nuvio.composeapp.generated.resources.calium_account_avatar_hint
import nuvio.composeapp.generated.resources.calium_account_avatar_read_failed
import nuvio.composeapp.generated.resources.calium_account_avatar_remove
import nuvio.composeapp.generated.resources.calium_account_avatar_retry
import nuvio.composeapp.generated.resources.calium_account_avatar_title
import nuvio.composeapp.generated.resources.calium_account_avatar_too_large
import nuvio.composeapp.generated.resources.calium_account_avatar_unsupported
import nuvio.composeapp.generated.resources.calium_account_avatar_upload
import org.jetbrains.compose.resources.stringResource

/**
 * Avatar editor for the Calium profile card: preview, platform image pick (bounded to the
 * server's 5 MB cap), removal, and the original `/api/avatar-presets` gallery. Selecting a
 * preset stores its absolute asset-proxy URL because the server rejects relative values.
 */
@Composable
internal fun CaliumAvatarEditor(
    avatarUrl: String,
    onAvatarUrlChange: (String) -> Unit,
    enabled: Boolean,
    catalog: CaliumAvatarRepository,
) {
    val tokens = MaterialTheme.nuvio
    val titleText = stringResource(Res.string.calium_account_avatar_title)
    val tooLargeText = stringResource(Res.string.calium_account_avatar_too_large)
    val unsupportedText = stringResource(Res.string.calium_account_avatar_unsupported)
    val readFailedText = stringResource(Res.string.calium_account_avatar_read_failed)

    var presets by remember(catalog) { mutableStateOf<List<CaliumAvatarPreset>>(emptyList()) }
    var presetSource by remember(catalog) { mutableStateOf<String?>(null) }
    var presetsLoading by remember(catalog) { mutableStateOf(true) }
    var presetsFailed by remember(catalog) { mutableStateOf(false) }
    var reloadToken by remember { mutableIntStateOf(0) }
    var pickerError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(catalog, reloadToken) {
        presetsLoading = true
        presetsFailed = false
        val result = catalog.presets(force = reloadToken > 0)
        presetsLoading = false
        result.fold(
            onSuccess = { loaded ->
                presets = loaded.presets
                presetSource = loaded.source
            },
            onFailure = {
                presets = emptyList()
                presetsFailed = true
            },
        )
    }

    val launchPicker = rememberCaliumAvatarPicker { result ->
        val picked = result.getOrNull()
        val failure = result.exceptionOrNull()
        val error = when {
            failure is CaliumAvatarTooLargeException -> tooLargeText
            failure != null -> readFailedText
            picked != null && picked.size > CaliumAvatarMaxBytes -> tooLargeText
            else -> null
        }
        when {
            error != null -> pickerError = error
            else -> {
                val dataUrl = picked?.let(CaliumAvatarRules::dataUrl)
                if (dataUrl == null) {
                    pickerError = unsupportedText
                } else {
                    pickerError = null
                    onAvatarUrlChange(dataUrl)
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(16.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(tokens.colors.surfaceElevated)
                .border(
                    width = 2.dp,
                    color = if (avatarUrl.isNotBlank()) tokens.colors.accent else tokens.colors.borderDefault,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = avatarUrl,
                    contentDescription = titleText,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = tokens.colors.textMuted,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = titleText,
                style = MaterialTheme.typography.titleSmall,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(Res.string.calium_account_avatar_hint),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
        }
    }

    Spacer(modifier = Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = launchPicker,
            modifier = Modifier
                .weight(1f)
                .height(44.dp),
            enabled = enabled,
            shape = tokens.shapes.button,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = tokens.colors.textPrimary,
                disabledContentColor = tokens.colors.textDisabled,
            ),
            border = BorderStroke(1.dp, tokens.colors.borderDefault),
        ) {
            Text(
                text = stringResource(Res.string.calium_account_avatar_upload),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (avatarUrl.isNotBlank()) {
            OutlinedButton(
                onClick = {
                    pickerError = null
                    onAvatarUrlChange("")
                },
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp),
                enabled = enabled,
                shape = tokens.shapes.button,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = tokens.colors.danger,
                    disabledContentColor = tokens.colors.textDisabled,
                ),
                border = BorderStroke(1.dp, tokens.colors.borderDefault),
            ) {
                Text(
                    text = stringResource(Res.string.calium_account_avatar_remove),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }

    pickerError?.let { error ->
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = error,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.danger,
        )
    }

    Spacer(modifier = Modifier.height(14.dp))
    Text(
        text = presetSource?.let {
            stringResource(Res.string.calium_account_avatar_gallery_source, it)
        } ?: stringResource(Res.string.calium_account_avatar_gallery_popular),
        style = MaterialTheme.typography.titleSmall,
        color = tokens.colors.textSecondary,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(modifier = Modifier.height(8.dp))

    when {
        presetsLoading -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = tokens.colors.accent,
            )
            Text(
                text = stringResource(Res.string.calium_account_avatar_gallery_loading),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
        }
        presetsFailed -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(Res.string.calium_account_avatar_gallery_load_failed),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
            TextButton(
                onClick = { reloadToken += 1 },
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text(
                    text = stringResource(Res.string.calium_account_avatar_retry),
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.colors.accent,
                )
            }
        }
        presets.isNotEmpty() -> LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 2.dp),
        ) {
            items(presets, key = { it.id }) { preset ->
                val resolved = remember(preset.link) { absoluteCaliumAvatarUrl(preset.link) }
                if (resolved != null) {
                    val selected = avatarUrl == resolved
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(tokens.colors.surfaceElevated)
                            .border(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) tokens.colors.accent else tokens.colors.borderDefault,
                                shape = CircleShape,
                            )
                            .clickable(enabled = enabled) { onAvatarUrlChange(resolved) },
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = resolved,
                            contentDescription = preset.name.ifBlank { titleText },
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Preset links are origin-relative (`/api/anizium/asset?url=…`). `PATCH /api/account` rejects
 * them, and an image loader cannot open them, so they are anchored to the Calium API origin.
 */
private fun absoluteCaliumAvatarUrl(raw: String?): String? {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) return null
    if (value.startsWith("https://", ignoreCase = true) ||
        value.startsWith("http://", ignoreCase = true)
    ) {
        return value
    }
    if (!value.startsWith("/") || value.startsWith("//")) return null
    val origin = CaliumRuntimeHolder.current?.environment?.apiOrigin ?: return null
    return origin.trimEnd('/') + value
}
