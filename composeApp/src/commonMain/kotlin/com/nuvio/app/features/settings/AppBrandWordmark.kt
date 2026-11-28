package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.nuvio
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.app_brand_name
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min

/**
 * Calium wordmark. The fork has no Calium wordmark image, so the brand is set as type in the
 * same slot the upstream Nuvio wordmark image occupied; sizing follows the slot so existing
 * launch, About and auth layouts keep their proportions.
 */
@Composable
internal fun AppBrandWordmark(
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        val slotHeight = maxHeight.value.takeIf { it.isFinite() } ?: 44f
        val slotWidth = maxWidth.value.takeIf { it.isFinite() } ?: 220f
        val fontSize = min(slotHeight * 0.78f, slotWidth / 3.6f).coerceAtLeast(12f)
        Text(
            text = stringResource(Res.string.app_brand_name),
            color = MaterialTheme.nuvio.colors.textPrimary,
            maxLines = 1,
            style = TextStyle(
                fontSize = fontSize.sp,
                lineHeight = fontSize.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.03f * fontSize).sp,
            ),
        )
    }
}

/**
 * Kept for the launch path that warms the wordmark before first frame. The text wordmark has
 * nothing to decode, so this is a no-op.
 */
@Composable
internal fun PreloadAppBrandWordmark() = Unit
