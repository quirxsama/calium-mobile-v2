package com.nuvio.app.features.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.themePalette
import com.nuvio.app.core.ui.accentBrush
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.episodes_filler
import org.jetbrains.compose.resources.stringResource

private const val FillerBannerVisibleDurationMs = 4_000L
private val FillerBannerBarHeight = 14.dp

/**
 * Brief top-start marker for an episode the provider flagged as filler.
 *
 * It borrows the parental guide's slot and accent bar so both read as one informational layer,
 * and it is purely informational: the caller decides once per episode whether it is raised
 * (see [fillerBannerApplies]), so a pause, resume, or seek cannot bring it back.
 */
@Composable
internal fun PlayerFillerBanner(
    visible: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(start = 32.dp, top = 16.dp),
) {
    val accent = MaterialTheme.themePalette.accentBrush()
    val containerAlpha = remember { Animatable(0f) }
    val currentOnFinished by rememberUpdatedState(onFinished)

    LaunchedEffect(visible) {
        if (visible) {
            containerAlpha.animateTo(1f, tween(260))
            delay(FillerBannerVisibleDurationMs)
            containerAlpha.animateTo(0f, tween(220))
            currentOnFinished()
        } else if (containerAlpha.value > 0f) {
            containerAlpha.snapTo(0f)
        }
    }

    if (containerAlpha.value <= 0f) return

    Row(
        modifier = modifier
            .alpha(containerAlpha.value)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(FillerBannerBarHeight)
                .clip(RoundedCornerShape(1.dp))
                .background(accent),
        )
        Text(
            text = stringResource(Res.string.episodes_filler).uppercase(),
            modifier = Modifier.padding(start = 10.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.85f),
        )
    }
}
