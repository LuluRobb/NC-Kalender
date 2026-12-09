package de.lulurobb.nckalender.ui.components

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.ColorMath

/** Contrast ratio below which a colour mark needs a thin outline (WCAG 1.4.11 asks for 3:1 for graphics). */
internal const val OUTLINE_CONTRAST = 3.0

/** True if a mark filled with [color] on [background] has less than 3:1 contrast, so it needs an outline to be seen. */
internal fun needsColorOutline(color: Int, background: Int): Boolean = ColorMath.contrastRatio(color, background) < OUTLINE_CONTRAST

/**
 * A 1 dp border in `outline` for a mark filled with [color] (a colour circle, the dot of the drawer) when that colour is too
 * light against the page colour to stand out. Event blocks do not use it.
 * Put it after the background modifier: the border is drawn on top of the fill.
 */
@Composable
internal fun Modifier.outlineIfLight(color: Int, shape: Shape = NcShapes.circle): Modifier {
    val colors = NcTheme.colors
    return if (needsColorOutline(color, colors.bg.toArgb())) border(1.dp, colors.outline, shape) else this
}
