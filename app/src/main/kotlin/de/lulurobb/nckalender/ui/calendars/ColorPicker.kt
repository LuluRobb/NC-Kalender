package de.lulurobb.nckalender.ui.calendars

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.components.NcTextField
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.components.showsFocusRing
import de.lulurobb.nckalender.ui.components.outlineIfLight
import de.lulurobb.nckalender.ui.drawer.CIRCLE_MARGIN
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.ColorHsv
import de.lulurobb.nckalender.viewlogic.color.ColorMath
import kotlin.math.roundToInt

/**
 * The state of the custom colour dialog: hue (0..360), saturation and value (0..1) of the sliders and the text of the hex
 * field. A plain value class, so the rules can be tested on the JVM; every change returns a new state.
 *
 * The sliders always hold a valid colour. The hex text may be incomplete while typing: then [color] is null (the dialog
 * disables "OK") and the sliders keep their last valid values. Typing a complete hex moves the sliders; for a grey or
 * black the hue (and for black the saturation) stays, so the sliders do not jump. [color] is exactly the typed hex.
 */
data class ColorPickerState(val hue: Float, val saturation: Float, val value: Float, val hex: String) {

    /** The colour in the hex field as opaque ARGB, null while the text is not a complete `#RRGGBB`. */
    val color: Int? get() = ColorHsv.parseHex(hex)

    /** What the preview shows: the typed colour, else the colour of the sliders (the last valid one). */
    val preview: Int get() = color ?: ColorHsv.fromHsv(hue, saturation, value)

    /** True while the text is not empty and not a valid colour (the field shows its error then). */
    val hexInvalid: Boolean get() = hex.isNotEmpty() && color == null

    fun withHue(newHue: Float): ColorPickerState = fromSliders(newHue.coerceIn(0f, MAX_HUE), saturation, value)

    fun withSaturation(newSaturation: Float): ColorPickerState = fromSliders(hue, newSaturation.coerceIn(0f, 1f), value)

    fun withValue(newValue: Float): ColorPickerState = fromSliders(hue, saturation, newValue.coerceIn(0f, 1f))

    /**
     * The user typed or pasted [text] into the hex field: only hex digits and a `#` at the first place stay, upper case. More
     * than 6 digits, for example a pasted `#RRGGBBAA`, are cut to the first 6, so the text is at most 7 characters.
     */
    fun withHex(text: String): ColorPickerState {
        val clean = cleanHex(text)
        val parsed = ColorHsv.parseHex(clean) ?: return copy(hex = clean)
        val hsv = ColorHsv.toHsv(parsed)
        val grey = hsv[1] == 0f
        val black = hsv[2] == 0f
        return ColorPickerState(
            hue = if (grey || black) hue else hsv[0],
            saturation = if (black) saturation else hsv[1],
            value = hsv[2],
            hex = clean,
        )
    }

    private fun fromSliders(h: Float, s: Float, v: Float) = ColorPickerState(h, s, v, ColorHsv.formatHex(ColorHsv.fromHsv(h, s, v)))

    companion object {
        const val MAX_HUE = 360f
        const val HEX_DIGITS = 6

        /** [text] as the hex field keeps it (see [withHex]). The rules work on the beginning of the text, so a prefix of the input stays a prefix. */
        fun cleanHex(text: String): String {
            val kept = text.filter { it == '#' || it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            val digits = kept.filter { it != '#' }.take(HEX_DIGITS)
            return ((if (kept.startsWith("#")) "#" else "") + digits).uppercase(java.util.Locale.ROOT)
        }

        /**
         * Where a cursor at [cursor] of the typed [text] stands in the cleaned text: after the characters of the part before
         * it that were kept (a dropped character before the cursor moves it one place to the left).
         */
        fun cleanCursor(text: String, cursor: Int): Int =
            cleanHex(text.substring(0, cursor.coerceIn(0, text.length))).length.coerceAtMost(cleanHex(text).length)

        /** The selection range of the typed [text] mapped onto the cleaned text, end points as in [cleanCursor]. */
        fun cleanSelection(text: String, selection: TextRange): TextRange =
            TextRange(cleanCursor(text, selection.start), cleanCursor(text, selection.end))

        fun of(argb: Int): ColorPickerState {
            val hsv = ColorHsv.toHsv(argb)
            return ColorPickerState(hsv[0], hsv[1], hsv[2], ColorHsv.formatHex(argb))
        }

        /** Keeps the state over rotation and process death while the dialog is open. */
        val Saver: Saver<ColorPickerState, Any> = Saver(
            save = { listOf(it.hue, it.saturation, it.value, it.hex) },
            restore = {
                @Suppress("UNCHECKED_CAST")
                val list = it as List<Any>
                ColorPickerState(list[0] as Float, list[1] as Float, list[2] as Float, list[3] as String)
            },
        )
    }
}

/** The hue colours of the rainbow (and of the sweep of the custom circle), red back to red. */
private val HUE_STOPS: List<Color> = (0..6).map { Color(ColorHsv.fromHsv(it * 60f, 1f, 1f)) }

/**
 * The circle "Eigene Farbe" of the colour choice, next to the palette circles (same 36 dp circle in a 48 dp target). When the
 * current colour is no preset it shows that colour with the selected ring; otherwise a hue sweep with a plus in a disc. A tap
 * opens the colour dialog ([onClick]).
 */
@Composable
internal fun CustomColorCircle(
    current: Int,
    selected: Boolean,
    size: Dp,
    name: String,
    openLabel: String,
    onClick: () -> Unit,
) {
    val colors = NcTheme.colors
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
            // The click label says what a tap does; the action itself stays the one of selectable (null here).
            .semantics {
                contentDescription = name
                onClick(label = openLabel, action = null)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(ringSize)
                .ncFocusRing(NcShapes.circle)
                .then(if (selected) Modifier.border(2.dp, colors.label, NcShapes.circle) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(Modifier.size(size).background(Color(current), NcShapes.circle).outlineIfLight(current))
            } else {
                Box(
                    Modifier
                        .size(size)
                        .clip(NcShapes.circle)
                        .drawBehind { drawCircle(Brush.sweepGradient(HUE_STOPS, Offset(this.size.width / 2f, this.size.height / 2f))) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(INNER_DISC).background(colors.group, NcShapes.circle), contentAlignment = Alignment.Center) {
                        NcIcon(NcIcons.Add, contentDescription = null, tint = colors.label, size = INNER_ICON)
                    }
                }
            }
        }
    }
}

private val INNER_DISC = 20.dp
private val INNER_ICON = 18.dp

/**
 * The dialog "Eigene Farbe": a preview, three sliders (hue, saturation, brightness) and the hex field, kept in step. "OK"
 * hands over exactly the colour of the hex field (only enabled while it is valid); "Abbrechen", the back gesture and a tap
 * outside change nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColorPickerDialog(initial: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var state by rememberSaveable(stateSaver = ColorPickerState.Saver) { mutableStateOf(ColorPickerState.of(initial)) }
    val focus = LocalFocusManager.current
    // The error shows at 7 characters, or once the field was left or Done was pressed while the text is invalid.
    var hexTouched by rememberSaveable { mutableStateOf(false) }
    // The text field value (with the cursor) follows the state; it is set again when a slider changes the hex.
    var hexField by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(state.hex, TextRange(state.hex.length))) }
    fun update(next: ColorPickerState) {
        state = next
        if (next.hex != hexField.text) hexField = TextFieldValue(next.hex, TextRange(next.hex.length))
        if (next.color != null) hexTouched = false
    }
    val picked = state.color
    NcDialog(
        title = stringResource(R.string.calsettings_color_custom),
        onDismissRequest = onDismiss,
        buttons = listOf(
            NcDialogButton(stringResource(R.string.form_picker_cancel), onDismiss),
            NcDialogButton(stringResource(R.string.form_picker_ok), { if (picked != null) onPick(picked) }, enabled = picked != null),
        ),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val preview = state.preview
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(PREVIEW_HEIGHT)
                    .background(Color(preview), NcShapes.event)
                    .outlineIfLight(preview, NcShapes.event, NcTheme.colors.glassSolid)
                    .padding(horizontal = 12.dp)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(stringResource(R.string.colorpicker_preview), style = NcTheme.type.label, color = Color(ColorMath.inkFor(preview)))
            }
            val hueDegrees = state.hue.roundToInt()
            PickerSlider(
                label = stringResource(R.string.colorpicker_hue),
                valueText = stringResource(R.string.colorpicker_degrees, hueDegrees),
                stateText = stringResource(R.string.colorpicker_degrees_state, hueDegrees),
                value = state.hue,
                range = 0f..ColorPickerState.MAX_HUE,
                track = HUE_STOPS,
                onChange = { update(state.withHue(it)) },
            )
            val saturationPercent = (state.saturation * 100f).roundToInt()
            PickerSlider(
                label = stringResource(R.string.colorpicker_saturation),
                valueText = stringResource(R.string.colorpicker_percent, saturationPercent),
                stateText = stringResource(R.string.colorpicker_percent_state, saturationPercent),
                value = state.saturation,
                range = 0f..1f,
                track = listOf(Color(ColorHsv.fromHsv(state.hue, 0f, state.value)), Color(ColorHsv.fromHsv(state.hue, 1f, state.value))),
                onChange = { update(state.withSaturation(it)) },
            )
            val valuePercent = (state.value * 100f).roundToInt()
            PickerSlider(
                label = stringResource(R.string.colorpicker_brightness),
                valueText = stringResource(R.string.colorpicker_percent, valuePercent),
                stateText = stringResource(R.string.colorpicker_percent_state, valuePercent),
                value = state.value,
                range = 0f..1f,
                track = listOf(Color.Black, Color(ColorHsv.fromHsv(state.hue, state.saturation, 1f))),
                onChange = { update(state.withValue(it)) },
            )
            NcTextField(
                value = hexField,
                onValueChange = {
                    val next = state.withHex(it.text)
                    state = next
                    // Unchanged text keeps the incoming value (IME composition and selection); only a cleaned text maps the selection.
                    hexField = if (next.hex == it.text) it else TextFieldValue(next.hex, ColorPickerState.cleanSelection(it.text, it.selection))
                    if (next.color != null) hexTouched = false
                },
                label = stringResource(R.string.colorpicker_hex),
                placeholder = stringResource(R.string.colorpicker_hex_placeholder),
                error = if (state.hexInvalid && hexTouched) stringResource(R.string.colorpicker_hex_error) else null,
                modifier = Modifier.onFocusChanged {
                    // The error waits until the field is left (or Done is pressed); it goes when the field is entered again.
                    if (it.hasFocus) hexTouched = false else if (state.hexInvalid) hexTouched = true
                },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = {
                    if (state.hexInvalid) hexTouched = true
                    focus.clearFocus()
                }),
            )
        }
    }
}

private val PREVIEW_HEIGHT = 48.dp

/** One slider row: the label with the value at its end, and the slider with a gradient track and a round thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerSlider(
    label: String,
    valueText: String,
    stateText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    track: List<Color>,
    onChange: (Float) -> Unit,
) {
    val colors = NcTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ring = showsFocusRing(focused, LocalInputModeManager.current.inputMode == InputMode.Keyboard)
    // The slider runs from right to left in a right-to-left layout: the gradient of the track runs with it.
    val stops = if (LocalLayoutDirection.current == LayoutDirection.Rtl) track.reversed() else track
    Column {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = NcTheme.type.bodySmallMedium, color = colors.label2, modifier = Modifier.weight(1f))
            Text(valueText, style = NcTheme.type.bodySmallMedium, color = colors.label2)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            interactionSource = interaction,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = NcTheme.dimens.touchTarget)
                .semantics {
                    contentDescription = label
                    stateDescription = stateText
                },
            thumb = {
                // The thumb keeps its size (the travel of the slider stays); the 2 dp accent ring for keyboard focus is drawn around it.
                Box(
                    Modifier
                        .size(THUMB)
                        .then(
                            if (ring) {
                                Modifier.drawBehind {
                                    drawCircle(
                                        colors.accent,
                                        radius = size.minDimension / 2f + 5.dp.toPx(),
                                        style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()),
                                    )
                                }
                            } else {
                                Modifier
                            },
                        )
                        .shadow(NcTheme.elevation.el1, NcShapes.circle)
                        .background(colors.bg, NcShapes.circle)
                        .border(2.dp, colors.label, NcShapes.circle),
                )
            },
            track = {
                val shape = RoundedCornerShape(TRACK_HEIGHT / 2)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(TRACK_HEIGHT)
                        .clip(shape)
                        .background(Brush.horizontalGradient(stops), shape)
                        .border(1.dp, colors.outline, shape),
                )
            },
        )
    }
}

private val THUMB = 24.dp
private val TRACK_HEIGHT = 8.dp
