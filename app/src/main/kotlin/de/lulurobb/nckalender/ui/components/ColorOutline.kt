package de.lulurobb.nckalender.ui.components

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.ColorMath

/** Contrast ratio below which a colour mark gets a thin outline. A visual aid for light colours, not a conformance claim. */
internal const val OUTLINE_CONTRAST = 3.0

/** True if a mark filled with [color] on [background] has less than 3:1 contrast, so it needs an outline to be seen. */
internal fun needsColorOutline(color: Int, background: Int): Boolean = ColorMath.contrastRatio(color, background) < OUTLINE_CONTRAST

/**
 * A 1 dp border in `outline` for a mark filled with [color] (a colour circle, the dot of the drawer, the preview of the colour
 * dialog) when that colour has little contrast against [background] (the page colour by default; a dialog passes its own
 * surface). Event blocks do not use it. A visual aid, no conformance claim.
 * Put it after the background modifier: the border is drawn on top of the fill.
 */
@Composable
internal fun Modifier.outlineIfLight(
    color: Int,
    shape: Shape = NcShapes.circle,
    background: Color = NcTheme.colors.bg,
): Modifier = if (needsColorOutline(color, background.toArgb())) border(1.dp, NcTheme.colors.outline, shape) else this
