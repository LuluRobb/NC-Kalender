package de.lulurobb.nckalender.ui.components

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The visible focus ring for keyboard and switch access (DESIGN token `--focus`, `outline: 2px`): a 2 dp ring in
 * [color] (the accent) while the element that follows in the chain has focus. Put it directly before `clickable`,
 * `selectable` or `toggleable`, after `clip` and `background`, so the ring follows the [shape] and sits on top of
 * the fill. Touch use does not show it (a tap does not move focus in touch mode).
 */
@Composable
fun Modifier.ncFocusRing(shape: Shape, color: Color = NcTheme.colors.accent): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(2.dp, color, shape) else Modifier)
}
