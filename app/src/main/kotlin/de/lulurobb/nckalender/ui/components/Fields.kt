package de.lulurobb.nckalender.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error as semanticsError
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * A text field of DESIGN 4: the label (14/500, `label-2`) above, flush with the left edge of the field (6 dp gap), the field `group` with radius 12, at least 52 high,
 * 16 at the sides, text 16. The whole field area takes focus on tap (the padding is inside the text field, not
 * around it). Focus shows a 2 px ring in `accent`; [error] shows the ring and the message in `danger`. [note] is a
 * hint of 12 below the field. [trailing] is a slot at the end (the map button of the location field). With
 * [singleLine] false the field is at least 120 high (description). [enabled] false dims it to 38 %.
 *
 * Accessibility: the label is the field's content description (the visual label is hidden from the tree, so it is
 * not read twice), the error is exposed as error semantics and announced when it appears.
 */
@Composable
fun NcTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    error: String? = null,
    note: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    NcTextFieldFrame(modifier, label, placeholder, error, note, singleLine, enabled, trailing, isEmpty = value.isEmpty()) { fieldModifier, interaction, textStyle, decorationBox ->
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier,
            enabled = enabled,
            textStyle = textStyle,
            cursorBrush = SolidColor(NcTheme.colors.accent),
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 4,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interaction,
            decorationBox = decorationBox,
        )
    }
}

/**
 * The same field with a [TextFieldValue]: the caller sees and sets the selection too, so a text that is changed while typing
 * (filtered, upper-cased) can keep the cursor where it belongs. Everything else is as for the [String] overload.
 */
@Composable
fun NcTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    error: String? = null,
    note: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    NcTextFieldFrame(modifier, label, placeholder, error, note, singleLine, enabled, trailing, isEmpty = value.text.isEmpty()) { fieldModifier, interaction, textStyle, decorationBox ->
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier,
            enabled = enabled,
            textStyle = textStyle,
            cursorBrush = SolidColor(NcTheme.colors.accent),
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 4,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interaction,
            decorationBox = decorationBox,
        )
    }
}

/** Label, field frame, error and note of [NcTextField]; [input] puts the matching `BasicTextField` into the frame. */
@Composable
private fun NcTextFieldFrame(
    modifier: Modifier,
    label: String?,
    placeholder: String?,
    error: String?,
    note: String?,
    singleLine: Boolean,
    enabled: Boolean,
    trailing: (@Composable () -> Unit)?,
    isEmpty: Boolean,
    input: @Composable (Modifier, MutableInteractionSource, TextStyle, @Composable (@Composable () -> Unit) -> Unit) -> Unit,
) {
    val colors = NcTheme.colors
    val type = NcTheme.type
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hasError = error != null
    val hintStyle = type.note
    val ring = when {
        hasError -> colors.danger
        focused -> colors.accent
        else -> null
    }
    Column(modifier) {
        if (label != null) {
            Text(
                label,
                style = type.bodySmallMedium,
                color = colors.label2,
                modifier = Modifier
                    .alpha(if (enabled) 1f else DISABLED_ALPHA)
                    .padding(bottom = 6.dp)
                    .clearAndSetSemantics { },
            )
        }
        input(
            Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else DISABLED_ALPHA)
                .background(colors.group, NcShapes.field)
                .then(if (ring != null) Modifier.border(2.dp, ring, NcShapes.field) else Modifier)
                .semantics {
                    if (label != null) contentDescription = label
                    if (error != null) semanticsError(error)
                },
            interaction,
            type.body.copy(color = if (hasError) colors.danger else colors.label),
        ) { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (singleLine) NcTheme.dimens.field else NcTheme.dimens.fieldMultiline)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            ) {
                Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                    if (isEmpty && placeholder != null) {
                        Text(placeholder, style = type.body, color = colors.label3, maxLines = 1)
                    }
                    inner()
                }
                if (trailing != null) Box(Modifier.align(Alignment.CenterVertically)) { trailing() }
            }
        }
        if (error != null) {
            Text(
                error,
                style = hintStyle,
                color = colors.danger,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else if (note != null) {
            Text(note, style = hintStyle, color = colors.label2, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/**
 * The label above a field or a chip row (DESIGN 4): 14/500 `label-2`, 16 from the screen edge so it is flush with the
 * field below, [top] above (16 by default), 6 below. It is a heading for screen readers. Section headings above groups
 * use [NcSectionHeader] (32 from the edge) instead.
 */
@Composable
fun NcFieldLabel(text: String, modifier: Modifier = Modifier, top: Dp = 16.dp) {
    Text(
        text,
        style = NcTheme.type.bodySmallMedium,
        color = NcTheme.colors.label2,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = PAGE_EDGE, end = PAGE_EDGE, top = top, bottom = 6.dp)
            .semantics { heading() },
    )
}

/**
 * A hint below a field, a chip row or a group: 12/16 regular ([NcTypography.note]) in `label-2` ([color] for the warning
 * of external attendees), flush with the field (16 from the screen edge), [top] above (6 by default).
 */
@Composable
fun NcFieldNote(text: String, modifier: Modifier = Modifier, color: Color = NcTheme.colors.label2, top: Dp = 6.dp) {
    Text(
        text,
        style = NcTheme.type.note,
        color = color,
        modifier = modifier.fillMaxWidth().padding(start = PAGE_EDGE, end = PAGE_EDGE, top = top),
    )
}

private val PAGE_EDGE = 16.dp

/**
 * The pill search field of DESIGN 5.13 (also "Teilen mit" 6.4 and "Teilnehmer hinzufügen" 6.8): 52 high, radius 26, `group`,
 * the magnifier at the left, the clear button at the right while there is text, 16 at the sides. [description] names the
 * field for screen readers, [placeholder] stands in it while it is empty. [fieldModifier] goes to the text field itself
 * (a focus requester).
 */
@Composable
fun NcSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    placeholder: String,
    description: String,
    clearDescription: String,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val colors = NcTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = PAGE_EDGE, end = PAGE_EDGE, top = 8.dp, bottom = 8.dp)
            .heightIn(min = NcTheme.dimens.field)
            .background(colors.group, SEARCH_SHAPE)
            .padding(start = 16.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcIcon(NcIcons.Search, contentDescription = null, tint = colors.label2, size = 24.dp)
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = fieldModifier.weight(1f).semantics { contentDescription = description },
            textStyle = NcTheme.type.body.copy(color = colors.label),
            cursorBrush = SolidColor(colors.accent),
            singleLine = true,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            decorationBox = { inner ->
                Box(Modifier.padding(vertical = 14.dp)) {
                    if (query.isEmpty()) Text(placeholder, style = NcTheme.type.body, color = colors.label3, maxLines = 1)
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) NcIconButton(NcIcons.Close, clearDescription, onClear)
    }
}

private val SEARCH_SHAPE = RoundedCornerShape(26.dp)

/** The widest a single column screen grows (landscape, tablets): the content is centred at this width. */
val CONTENT_MAX_WIDTH = 560.dp

/**
 * Caps the content of a single column screen at [CONTENT_MAX_WIDTH] and centres it, so it does not stretch across a
 * landscape screen. Apply it after the scroll modifier, so the whole screen width still scrolls.
 */
fun Modifier.ncContentWidth(): Modifier =
    this.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = CONTENT_MAX_WIDTH)
