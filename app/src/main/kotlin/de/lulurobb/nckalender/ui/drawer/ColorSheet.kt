package de.lulurobb.nckalender.ui.drawer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette

/** Colours are the same when their RGB parts are equal (an alpha channel of the source does not matter). */
internal fun sameColor(a: Int, b: Int): Boolean = (a xor b) and RGB_MASK == 0

private const val RGB_MASK = 0x00FFFFFF

/** Index of [color] in [CalendarPalette.COLORS], null for a colour of the server that is not part of the palette. */
fun paletteIndexOf(color: Int): Int? = CalendarPalette.COLORS.indexOfFirst { sameColor(it, color) }.takeIf { it >= 0 }

/**
 * The circles of the colour sheet (KA-03, DESIGN 6.1): the palette, preceded by the current colour when it is not
 * part of the palette (a colour of the server), so the choice never hides what is set now.
 */
fun colorOptions(current: Int): List<Int> =
    if (paletteIndexOf(current) == null) listOf(current) + CalendarPalette.COLORS else CalendarPalette.COLORS

/** Circle size of the dummy swatches (`.swatches button`, 32) and the margin that makes the touch target around it. */
private val CIRCLE_SIZE = 32.dp
internal val CIRCLE_MARGIN = 6.dp

/** Circle size of the calendar settings, "Neuer Kalender" and "Abonnement hinzufügen" (DESIGN 6.1: "Farbkreise 36"). */
internal val CIRCLE_SIZE_LARGE = 36.dp

/**
 * A circle of [size] (32 dp by default) in a touch target of size + 12 wide and at least 48 high (so neighbouring circles
 * stand 12 apart); the selected one has a 2 px ring in `label` with 2 dp air to the circle. The press feedback is a
 * round ripple around the circle (unbounded, radius of the ring), not a rectangle over the whole target.
 */
@Composable
internal fun ColorCircle(color: Int, name: String, selected: Boolean, size: Dp = CIRCLE_SIZE, onClick: () -> Unit) {
    val ringSize = size + 8.dp
    Box(
        modifier = Modifier
            .size(width = size + CIRCLE_MARGIN * 2, height = maxOf(NcTheme.dimens.touchTarget, size + 12.dp))
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = ringSize / 2),
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(ringSize)
                .ncFocusRing(NcShapes.circle)
                .then(if (selected) Modifier.border(2.dp, NcTheme.colors.label, NcShapes.circle) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(size).background(Color(color), NcShapes.circle))
        }
    }
}
