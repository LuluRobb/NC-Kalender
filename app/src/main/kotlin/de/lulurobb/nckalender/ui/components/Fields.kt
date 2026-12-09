package de.lulurobb.nckalender.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * A text field of DESIGN 4: the label (14/500, `label-2`) above, the field `group` with radius 12, 52 high,
 * 16 at the sides, text 16. Focus shows a 2 px ring in `accent`; [error] shows the ring and the message in
 * `danger`. [note] is a hint of 12 below the field. [trailing] is a slot at the end (the map button of the
 * location field). With [singleLine] false the field is at least 120 high (description).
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
    val colors = NcTheme.colors
    val type = NcTheme.type
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hasError = error != null
    val hintStyle = type.label.copy(fontWeight = FontWeight.Normal)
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
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = if (singleLine) NcTheme.dimens.field else NcTheme.dimens.fieldMultiline)
                .background(colors.group, NcShapes.field)
                .then(if (ring != null) Modifier.border(2.dp, ring, NcShapes.field) else Modifier)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).padding(vertical = 14.dp),
                enabled = enabled,
                textStyle = type.body.copy(color = if (hasError) colors.danger else colors.label),
                cursorBrush = SolidColor(colors.accent),
                singleLine = singleLine,
                minLines = if (singleLine) 1 else 4,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                interactionSource = interaction,
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty() && placeholder != null) {
                            Text(placeholder, style = type.body, color = colors.label3, maxLines = 1)
                        }
                        inner()
                    }
                },
            )
            if (trailing != null) Box(Modifier.align(Alignment.CenterVertically)) { trailing() }
        }
        if (error != null) {
            Text(error, style = hintStyle, color = colors.danger, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
        } else if (note != null) {
            Text(note, style = hintStyle, color = colors.label2, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
        }
    }
}
