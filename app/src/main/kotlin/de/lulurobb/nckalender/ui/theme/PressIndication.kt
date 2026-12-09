package de.lulurobb.nckalender.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import kotlinx.coroutines.launch

/**
 * The press feedback of the design (DESIGN 1 principle 4, 9.3): a grey state layer over the pressed element
 * for 100 ms, no ripple, no shrinking. It is the app-wide `LocalIndication`, so every `clickable` uses it. The
 * layer fills the bounds of the element; round or rounded elements clip before they are made clickable.
 */
class PressIndication(private val color: Color) : IndicationNodeFactory {

    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource, color)

    override fun equals(other: Any?): Boolean = other is PressIndication && other.color == color

    override fun hashCode(): Int = color.hashCode()
}

private class PressNode(
    private val interactionSource: InteractionSource,
    private val color: Color,
) : Modifier.Node(), DrawModifierNode {

    private val layerAlpha = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            var presses = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses = (presses - 1).coerceAtLeast(0)
                    else -> return@collect
                }
                // Runs inside collect: a quick tap still shows the full layer before it fades.
                layerAlpha.animateTo(if (presses > 0) 1f else 0f, tween(NcMotion.DUR_1))
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val alpha = layerAlpha.value
        if (alpha > 0f) drawRect(color.copy(alpha = color.alpha * alpha))
    }
}
