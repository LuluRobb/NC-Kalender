package de.lulurobb.nckalender.ui.drawer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.state.AppSheet
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcSheetTitle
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

/**
 * The colour sheet of one calendar (KA-03): circles of 32 dp in one row, 12 apart, the current one with a 2 px ring. A tap sets the
 * colour on this device and closes the sheet through [onDone]; "Ursprüngliche Farbe wiederherstellen" removes the
 * choice of this device again. [title] is the title screen readers announce, resolved by the caller because the sheet
 * object is created outside the composition. The sheet reads the model, so the ring follows the real state.
 */
fun colorSheet(model: DrawerModel, id: CalendarId, title: String, onDone: () -> Unit): AppSheet =
    AppSheet { ColorSheetContent(model, id, title, onDone) }.titled(title)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.ColorSheetContent(model: DrawerModel, id: CalendarId, title: String, onDone: () -> Unit) {
    val state by model.state.collectAsState()
    val calendar = state.calendar(id)
    // The calendar vanished while the sheet was open (removed on the server): nothing left to colour.
    LaunchedEffect(calendar == null) { if (calendar == null) onDone() }
    NcSheetTitle(title)
    if (calendar == null) return
    Text(
        calendar.name,
        style = NcTheme.type.bodySmall,
        color = NcTheme.colors.label2,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    )
    val names = stringArrayResource(R.array.drawer_color_names)
    val custom = stringResource(R.string.drawer_color_custom)
    // The circles start at the text edge (16 in the content, minus the touch margin around a circle) and stand 12 apart;
    // all eight fit in one row on a phone, a narrow screen wraps them.
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp - CIRCLE_MARGIN).selectableGroup(),
    ) {
        for (color in colorOptions(calendar.color)) {
            val name = paletteIndexOf(color)?.let { names.getOrNull(it) } ?: custom
            ColorCircle(color, name, selected = sameColor(color, calendar.color)) {
                model.setColor(id, color)
                onDone()
            }
        }
    }
    if (calendar.hasColorOverride) {
        NcListRow(
            stringResource(R.string.drawer_color_reset),
            modifier = Modifier.padding(top = 8.dp),
            onClick = {
                model.resetColor(id)
                onDone()
            },
        )
    }
}

/** Circle size of the dummy swatches (`.swatches button`, 32) and the margin that makes the touch target around it. */
private val CIRCLE_SIZE = 32.dp
internal val CIRCLE_MARGIN = 6.dp

/** Circle size of the calendar settings, "Neuer Kalender" and "Abonnement hinzufügen" (DESIGN 6.1: "Farbkreise 36"). */
internal val CIRCLE_SIZE_LARGE = 36.dp

/**
 * A circle of [size] (32 dp by default) in a touch target of size + 12 wide and at least 48 high (so neighbouring circles
 * stand 12 apart); the selected one has a 2 px ring in `label` with 2 dp air to the circle.
 */
@Composable
internal fun ColorCircle(color: Int, name: String, selected: Boolean, size: Dp = CIRCLE_SIZE, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(width = size + CIRCLE_MARGIN * 2, height = maxOf(NcTheme.dimens.touchTarget, size + 12.dp))
            .ncFocusRing(NcShapes.circle)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size + 8.dp)
                .then(if (selected) Modifier.border(2.dp, NcTheme.colors.label, NcShapes.circle) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(size).background(Color(color), NcShapes.circle))
        }
    }
}
