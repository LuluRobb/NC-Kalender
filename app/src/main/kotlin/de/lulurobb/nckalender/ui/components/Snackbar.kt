package de.lulurobb.nckalender.ui.components

import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The snackbar (DESIGN 4): opaque `inverse`, text `on-inverse` 14, radius 4, at least 48 high, 16 at the sides
 * (8 on the right with an action), shadow `el3`. The action ("Rückgängig") is 14/600 in `inverse-accent` with a 48 dp
 * hit area; [actionEnabled] false disables it while the snackbar leaves. Position and timing belong to the host of the
 * message slot (see `MessageHost`).
 */
@Composable
fun NcSnackbar(
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    actionEnabled: Boolean = true,
) {
    val colors = NcTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(NcTheme.elevation.el3, NcShapes.bar)
            .clip(NcShapes.bar)
            .background(colors.inverse)
            .defaultMinSize(minHeight = NcTheme.dimens.snackbar)
            .padding(start = 16.dp, end = if (actionLabel != null) 8.dp else 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = NcTheme.type.bodySmall,
            color = colors.onInverse,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp),
        )
        if (actionLabel != null) {
            // 36 dp visible, a hit area of 48 x 48: the row is at least 48 high, so nothing grows.
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 36.dp)
                    .alpha(if (actionEnabled) 1f else DISABLED_ALPHA)
                    .clip(NcShapes.capsule)
                    .ncFocusRing(NcShapes.capsule, colors.inverseAccent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = colors.inverseAccent),
                        enabled = actionEnabled,
                        role = Role.Button,
                        onClick = onAction,
                    )
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(actionLabel, style = NcTheme.type.button, color = colors.inverseAccent, maxLines = 1)
            }
        }
    }
}

/**
 * The tooltip bubble ("Tippen zum Anlegen", GE-02): `inverse`, 12/500, radius 4, 4 x 8 padding. Opaque. The
 * caller places it (above the draft).
 */
@Composable
fun NcTooltip(text: String, modifier: Modifier = Modifier) {
    val colors = NcTheme.colors
    Text(
        text,
        style = NcTheme.type.label,
        color = colors.onInverse,
        maxLines = 1,
        modifier = modifier
            .clip(NcShapes.bar)
            .background(colors.inverse)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** The progress spinner of the waiting screen: 24 dp ring in `fill` with a rotating arc in `accent` (0.9 s). */
@Composable
fun NcSpinner(modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val colors = NcTheme.colors
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "spinnerAngle",
    )
    Canvas(modifier.size(size)) {
        val stroke = 2.5.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(colors.fill, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        drawArc(colors.accent, angle - 135f, 90f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
    }
}
