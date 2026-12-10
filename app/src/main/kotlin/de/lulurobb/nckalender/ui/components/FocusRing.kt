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
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The ring rule: it shows only for an element with focus while the last input was a key (keyboard, D-pad, switch
 * access). Focus that lands on an element without such input (for example after the hardware Back key, or after a
 * touch) shows no ring (DESIGN token `--focus`, DA-06).
 */
internal fun showsFocusRing(focused: Boolean, keyboardInput: Boolean): Boolean = focused && keyboardInput

/**
 * The visible focus ring for keyboard and switch access (DESIGN token `--focus`, `outline: 2px`): a 2 dp ring in
 * [color] (the accent) while the element that follows in the chain has focus and the input mode is keyboard
 * ([showsFocusRing]). Put it directly before `clickable`, `selectable` or `toggleable`, after `clip` and
 * `background`, so the ring follows the [shape] and sits on top of the fill. Touch use never shows it.
 */
@Composable
fun Modifier.ncFocusRing(shape: Shape, color: Color = NcTheme.colors.accent): Modifier {
    var focused by remember { mutableStateOf(false) }
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    return this
        .onFocusChanged { focused = it.isFocused }
        .then(if (showsFocusRing(focused, keyboard)) Modifier.border(2.dp, color, shape) else Modifier)
}
