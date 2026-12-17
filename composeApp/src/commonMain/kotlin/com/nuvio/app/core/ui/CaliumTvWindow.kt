package com.nuvio.app.core.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

internal val LocalCaliumTv = staticCompositionLocalOf { false }

@Composable
internal fun CaliumTvWindow(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalCaliumTv provides true, content = content)
}

/** Draw inside each focusable's bounds so lazy scrolling and clipping cannot detach the outline. */
internal data object CaliumTvFocusIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource) = TvFocusNode(interactionSource)

    internal class TvFocusNode(private val interactions: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private var focused by mutableStateOf(false)

        override fun onAttach() {
            focused = false
            coroutineScope.launch {
                interactions.interactions.collect { interaction ->
                    when (interaction) {
                        is FocusInteraction.Focus -> focused = true
                        is FocusInteraction.Unfocus -> focused = false
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val inset = 3.dp.toPx()
            if (!focused || size.minDimension <= 2 * inset) return
            val topLeft = Offset(inset, inset)
            val bounds = Size(size.width - 2 * inset, size.height - 2 * inset)
            val radius = CornerRadius(9.dp.toPx())
            drawRoundRect(Color.Black.copy(alpha = .85f), topLeft, bounds, radius, Stroke(5.dp.toPx()))
            drawRoundRect(Color.White, topLeft, bounds, radius, Stroke(2.5.dp.toPx()))
        }
    }
}
