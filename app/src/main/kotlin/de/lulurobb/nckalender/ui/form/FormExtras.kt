package de.lulurobb.nckalender.ui.form

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.EventColors
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.ui.components.NcChipRow
import de.lulurobb.nckalender.ui.components.NcChoiceChip
import de.lulurobb.nckalender.ui.components.NcFieldLabel
import de.lulurobb.nckalender.ui.components.NcFieldNote
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.drawer.ColorCircle
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The suggestions under the location field (TE-04, DESIGN 6.10): an opaque menu surface (radius 12, shadow `el1`) with at most
 * 5 rows of 48, a clock icon and the location with the typed part in bold. A tap takes the location; the map does not open.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun LocationSuggestionList(input: String, suggestions: List<String>, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    if (suggestions.isEmpty()) return
    val colors = NcTheme.colors
    val title = stringResource(R.string.form_location_suggestions)
    // The list opens below the field; with the keyboard up it would be hidden under it, so the form scrolls it into view,
    // again once the keyboard has finished sliding in (the field alone is kept visible by the text field itself).
    val visible = remember { BringIntoViewRequester() }
    val keyboard = WindowInsets.isImeVisible
    LaunchedEffect(suggestions, keyboard) {
        if (keyboard) delay(KEYBOARD_SETTLE_MILLIS) else withFrameNanos { }
        visible.bringIntoView()
    }
    Column(
        modifier
            .bringIntoViewRequester(visible)
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp)
            .fillMaxWidth()
            .shadow(NcTheme.elevation.el1, NcShapes.field)
            .clip(NcShapes.field)
            .background(colors.glassSolid)
            .semantics { contentDescription = title },
    ) {
        suggestions.take(LOCATION_SUGGESTIONS_MAX).forEach { text ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .ncFocusRing(NcShapes.field)
                    .clickable(role = Role.Button) { onPick(text) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NcIcon(NcIcons.Clock, contentDescription = null, tint = colors.label3, size = 20.dp)
                Text(highlight(text, input), style = NcTheme.type.body, color = colors.label, maxLines = 2)
            }
        }
    }
}

private const val LOCATION_SUGGESTIONS_MAX = 5

/** A little longer than the keyboard animation of the system. */
private const val KEYBOARD_SETTLE_MILLIS = 400L

/** [text] with the first occurrence of [query] (case-insensitive) in bold; the text itself if it does not occur (a word match inside). */
internal fun highlight(text: String, query: String): AnnotatedString {
    val needle = query.trim()
    val at = if (needle.isEmpty()) -1 else text.lowercase().indexOf(needle.lowercase())
    if (at < 0 || text.lowercase().length != text.length) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text.substring(0, at))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(at, at + needle.length)) }
        append(text.substring(at + needle.length))
    }
}

/** TE-05 (DESIGN 5.9 item 8): the chip "Kalenderfarbe" and the palette circles of 32, the chosen one with a 2 px ring. */
@Composable
internal fun ColorField(color: String?, colorIndex: Int?, onColor: (String?) -> Unit) {
    NcFieldLabel(stringResource(R.string.form_color))
    val names = stringArrayResource(R.array.drawer_color_names)
    NcChipRow(Modifier.selectableGroup()) {
        NcChoiceChip(stringResource(R.string.form_color_calendar), selected = color == null, onClick = { onColor(null) })
        EventColors.PALETTE.forEachIndexed { index, entry ->
            ColorCircle(entry.argb, names.getOrElse(index) { entry.cssName }, selected = color != null && colorIndex == index) { onColor(entry.cssName) }
        }
    }
}

/** TE-06 (DESIGN 5.9 item 9): the choice chips "Öffentlich", "Nur belegt", "Privat" and the hint below. */
@Composable
internal fun VisibilityField(visibility: EventVisibility, onVisibility: (EventVisibility) -> Unit) {
    NcFieldLabel(stringResource(R.string.form_visibility))
    NcChipRow(Modifier.selectableGroup()) {
        for (option in EventVisibility.entries) {
            NcChoiceChip(stringResource(visibilityLabel(option)), selected = option == visibility, onClick = { onVisibility(option) })
        }
    }
    NcFieldNote(
        stringResource(
            when (visibility) {
                EventVisibility.PUBLIC -> R.string.form_visibility_note_public
                EventVisibility.BUSY -> R.string.form_visibility_note_busy
                EventVisibility.PRIVATE -> R.string.form_visibility_note_private
            },
        ),
    )
}

private fun visibilityLabel(option: EventVisibility): Int = when (option) {
    EventVisibility.PUBLIC -> R.string.form_visibility_public
    EventVisibility.BUSY -> R.string.form_visibility_busy
    EventVisibility.PRIVATE -> R.string.form_visibility_private
}
