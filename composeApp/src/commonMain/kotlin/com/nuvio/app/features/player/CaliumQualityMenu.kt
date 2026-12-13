package com.nuvio.app.features.player

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.features.caliumcontent.caliumQualityRank
import com.nuvio.app.features.streams.StreamItem
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calium_video_quality
import org.jetbrains.compose.resources.stringResource

internal val LocalCaliumQualityMenu = staticCompositionLocalOf { false }

internal fun List<StreamItem>.qualityOptionsFor(activeUrl: String, activeGroupKey: String?): List<CaliumAudioVariant> {
    val groups = mapNotNull { it.toCaliumAudioVariantOrNull() }.toCaliumAudioGroups()
    val currentGroup = groups.firstOrNull { group -> group.variants.any { it.url == activeUrl } }
        ?: groups.firstOrNull { it.key == activeGroupKey }
        ?: groups.singleOrNull()
    return currentGroup?.variants.orEmpty()
        .filter { !it.qualityLabel.isNullOrBlank() }
        .sortedWith(compareByDescending<CaliumAudioVariant> { it.url == activeUrl }
            .thenByDescending { caliumQualityRank(it.qualityLabel) })
        .distinctBy { it.qualityLabel?.lowercase() }
}

@Composable
internal fun CaliumQualityMenu(
    options: List<CaliumAudioVariant>,
    activeUrl: String,
    onClose: () -> Unit,
    onSelect: (CaliumAudioVariant) -> Unit,
) {
    DialogSurface(
        title = stringResource(Res.string.calium_video_quality),
        onDismissRequest = onClose,
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
        ) {
            options.forEach { variant ->
                DialogOption(
                    text = variant.qualityLabel.orEmpty(),
                    selected = variant.url == activeUrl,
                    onClick = { onSelect(variant) },
                )
            }
        }
    }
}
