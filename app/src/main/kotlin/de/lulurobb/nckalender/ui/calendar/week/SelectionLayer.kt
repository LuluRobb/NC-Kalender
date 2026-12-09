package de.lulurobb.nckalender.ui.calendar.week

import android.graphics.Paint as FrameworkPaint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.calendar.formatDe
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.ColorMath
import de.lulurobb.nckalender.viewlogic.gesture.ActiveSelection
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.Rect2
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the draft, the selected event or the selected bar over the whole page (GE-02, GE-03, GE-09, GE-12, DESIGN 7), in
 * one canvas pass: the block raised with a shadow, a ring of 2 dp in the page colour plus 1.5 dp in the darker calendar
 * colour, the title and time range, two round handles (12 dp, white, a 2 dp ring in the calendar colour; top and bottom
 * for blocks, left and right for bars), the time pill in the hour column at the dragged edge, and the tooltip "Tippen
 * zum Anlegen" over a draft. While dragging the block has the full column width (the selection says so with lane 0 of 1).
 *
 * [selection] is read in the draw phase, so each drag step redraws this one layer and recomposes nothing. [geometry]
 * is the page geometry provider (scroll and hour height are read at draw time as well). [draftColor] is the colour of
 * the preselected calendar (TE-15).
 *
 * Screen readers (A5): the layer has a node with a live region, whose state description names the selection and its time
 * and changes with the time steps. DECISION: the accessible way to change the time of an event is the edit form (the
 * detail view opens through the action "Termin öffnen" of a block); the drag handles are for touch only, so there is no
 * custom action to move or resize. While a bar is selected its handles are excluded from the system back gesture (A9).
 */
@Composable
internal fun SelectionLayer(
    selection: State<ActiveSelection?>,
    geometry: () -> GridGeometry,
    draftColor: Int,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    val type = NcTheme.type
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val draftTitle = stringResource(R.string.calendar_draft_title)
    val hintText = stringResource(R.string.calendar_draft_hint)
    val titleStyle = remember(type) { type.labelStrong.copy(lineHeight = 15.sp) }
    val pillStyle = remember(type) { type.captionStrong.copy(lineHeight = 18.sp) }
    val hintStyle = remember(type) { type.label.copy(lineHeight = 16.sp) }
    val paints = remember { SelectionPaints() }
    val palette = SelectionPalette(colors.bg, colors.accentFill, colors.onAccent, colors.inverse, colors.onInverse, colors.isDark, paints)
    val months = stringArrayResource(R.array.calendar_months_long).toList()
    val dateFormat = stringResource(R.string.calendar_cd_date)
    val draftFormat = stringResource(R.string.calendar_cd_selection_draft)
    val eventFormat = stringResource(R.string.calendar_cd_selection_event)
    val barFormat = stringResource(R.string.calendar_cd_selection_bar)
    // Read in composition: recomposes only when the spoken text changes (a step of 15 minutes), not on every drag move.
    val spoken by remember(selection, months, dateFormat, draftFormat, eventFormat, barFormat, draftTitle) {
        derivedStateOf { describeSelection(selection.value, draftTitle, draftFormat, eventFormat, barFormat, dateFormat, months) }
    }
    // Read in composition: switching the exclusion on and off lays the canvas out again, so the system takes the new rectangle (m7).
    val barSelected by remember(selection) { derivedStateOf { selection.value is ActiveSelection.Bar } }
    Box(modifier) {
        SelectionCanvas(selection, geometry, draftColor, barSelected, measurer, draftTitle, hintText, titleStyle, pillStyle, hintStyle, palette)
        spoken?.let { text ->
            // A node of one pixel: its live region announces the changes, but it does not cover the blocks below, so a screen
            // reader's touch exploration still reaches them (m12).
            Box(
                Modifier.size(1.dp).semantics {
                    liveRegion = LiveRegionMode.Polite
                    stateDescription = text.state
                    contentDescription = text.title
                },
            )
        }
    }
}

/** What a screen reader hears of a selection: its [title] and the [state] with the time. */
internal class SelectionSpeech(val title: String, val state: String)

/** The spoken form of [selection], null without one. The times are those of the selection now, so each step is announced. */
internal fun describeSelection(
    selection: ActiveSelection?,
    draftTitle: String,
    draftFormat: String,
    eventFormat: String,
    barFormat: String,
    dateFormat: String,
    months: List<String>,
): SelectionSpeech? = when (selection) {
    null -> null
    is ActiveSelection.Draft ->
        SelectionSpeech(draftTitle, draftFormat.formatDe(WeekTimeText.minute(selection.startMinute), WeekTimeText.minute(selection.endMinute)))
    is ActiveSelection.Event -> SelectionSpeech(
        selection.occurrence.title,
        eventFormat.formatDe(selection.occurrence.title, WeekTimeText.minute(selection.startMinute), WeekTimeText.minute(selection.endMinute)),
    )
    is ActiveSelection.Bar -> SelectionSpeech(
        selection.occurrence.title,
        barFormat.formatDe(
            selection.occurrence.title,
            dateFormat.formatDe(selection.firstDay.dayOfMonth, months[selection.firstDay.monthValue - 1]),
            dateFormat.formatDe(selection.lastDay.dayOfMonth, months[selection.lastDay.monthValue - 1]),
        ),
    )
}

@Composable
private fun SelectionCanvas(
    selection: State<ActiveSelection?>,
    geometry: () -> GridGeometry,
    draftColor: Int,
    barSelected: Boolean,
    measurer: TextMeasurer,
    draftTitle: String,
    hintText: String,
    titleStyle: TextStyle,
    pillStyle: TextStyle,
    hintStyle: TextStyle,
    palette: SelectionPalette,
) {
    val lines = remember { LineCache() }
    // The handles of a selected bar sit at the ends of the bar, near the screen edge: the back gesture must not take them (A9). The
    // whole all-day strip is excluded while a bar is selected (the strip is at most 200 dp high), whatever the bar does (m7).
    val exclusion = if (barSelected) {
        Modifier.systemGestureExclusion { coordinates ->
            val g = geometry()
            Rect(0f, g.metrics.headerHeight, coordinates.size.width.toFloat(), g.gridTop)
        }
    } else {
        Modifier
    }
    Canvas(Modifier.fillMaxSize().then(exclusion)) {
        val current = selection.value ?: return@Canvas
        val g = geometry()
        val d = density
        when (current) {
            is ActiveSelection.Event -> {
                val column = g.days.indexOf(current.day)
                if (column < 0) return@Canvas
                val lane = g.blockRect(column, current.startMinute, current.endMinute, current.lane, current.laneCount)
                val box = BlockBox.eventBox(lane, d, g.metrics.minBlockHeight)
                val color = current.occurrence.color
                clipRect(0f, g.gridTop, size.width, g.gridTop + g.viewportHeight) {
                    drawBlock(box, color, current.occurrence.title, current.startMinute, current.endMinute, measurer, titleStyle, palette, d, lines)
                    drawHandles(box, color, top = true, palette.paints)
                }
                drawPill(g, current.edgeMinute, measurer, pillStyle, palette, d)
            }
            is ActiveSelection.Draft -> {
                val column = g.days.indexOf(current.day)
                if (column < 0) return@Canvas
                val lane = g.blockRect(column, current.startMinute, current.endMinute, 0, 1)
                val box = BlockBox.eventBox(lane, d, g.metrics.minBlockHeight)
                clipRect(0f, g.gridTop - 40f * d, size.width, g.gridTop + g.viewportHeight) {
                    drawBlock(box, draftColor, draftTitle, current.startMinute, current.endMinute, measurer, titleStyle, palette, d, lines)
                    drawHandles(box, draftColor, top = true, palette.paints)
                    if (current.showHint) drawHint(box, hintText, measurer, hintStyle, palette, d, size.width)
                }
                drawPill(g, current.edgeMinute, measurer, pillStyle, palette, d)
            }
            is ActiveSelection.Bar -> {
                val first = ChronoDays.between(g.days.first(), current.firstDay).coerceIn(0, g.columnCount - 1)
                val last = ChronoDays.between(g.days.first(), current.lastDay).coerceIn(0, g.columnCount - 1)
                val span = BlockBox.barBox(g.barRect(first, last, current.row), d)
                drawBar(span, current, measurer, titleStyle, palette, d)
            }
        }
    }
}

/** The colours the selection layer needs, read once per composition. */
private class SelectionPalette(
    val surface: Color,
    val pill: Color,
    val onPill: Color,
    val hint: Color,
    val onHint: Color,
    val dark: Boolean,
    val paints: SelectionPaints,
)

/** The paints of the selection layer, made once: a draw step (a drag frame) allocates none. */
internal class SelectionPaints {
    val shadow = FrameworkPaint(FrameworkPaint.ANTI_ALIAS_FLAG)
    val handle = FrameworkPaint(FrameworkPaint.ANTI_ALIAS_FLAG)
}

/** The word-wise lines of the title of the selected block, kept while their inputs stay the same (a drag changes only the time). */
private class LineCache {
    private data class Key(val text: String, val style: TextStyle, val maxLines: Int, val inner: Int)

    private var key: Key? = null
    private var value: List<androidx.compose.ui.text.TextLayoutResult> = emptyList()

    fun get(text: String, style: TextStyle, maxLines: Int, inner: Int, measure: () -> List<androidx.compose.ui.text.TextLayoutResult>): List<androidx.compose.ui.text.TextLayoutResult> {
        val k = Key(text, style, maxLines, inner)
        if (k != key) {
            value = measure()
            key = k
        }
        return value
    }
}

private object ChronoDays {
    fun between(from: java.time.LocalDate, to: java.time.LocalDate): Int = java.time.temporal.ChronoUnit.DAYS.between(from, to).toInt()
}

private fun DrawScope.drawBlock(
    box: Rect2,
    colorArgb: Int,
    title: String,
    startMinute: Int,
    endMinute: Int,
    measurer: TextMeasurer,
    titleStyle: TextStyle,
    palette: SelectionPalette,
    d: Float,
    lines: LineCache,
) {
    val size = Size(box.width, box.height)
    val radius = NcShapes.event.topStart.toPx(size, this)
    val fill = Color(colorArgb)
    val ink = Color(ColorMath.inkFor(colorArgb))
    val topLeft = Offset(box.left, box.top)
    liftShadow(topLeft, size, radius, fill, palette.dark, palette.paints)
    // Rings: 3.5 dp in the darker calendar colour, 2 dp in the page colour, then the block.
    val dark = Color(ColorMath.mix(colorArgb, 0xFF000000.toInt(), 0.30))
    drawRoundRect(dark, topLeft - Offset(3.5f * d, 3.5f * d), Size(size.width + 7f * d, size.height + 7f * d), CornerRadius(radius + 3.5f * d))
    drawRoundRect(palette.surface, topLeft - Offset(2f * d, 2f * d), Size(size.width + 4f * d, size.height + 4f * d), CornerRadius(radius + 2f * d))
    drawRoundRect(fill, topLeft, size, CornerRadius(radius))

    val look = EventBlockLook.of(box.width / d, box.height / d, box.width / d + 3f)
    val padStart = look.padStartDp * d
    val padTop = look.padTopDp * d
    val inner = (box.width - padStart - look.padEndDp * d).toInt().coerceAtLeast(0)
    val style = titleStyle.copy(
        fontSize = look.titleSizeSp.sp,
        letterSpacing = if (look.tight) (-0.01).em else titleStyle.letterSpacing,
    )
    val titleLines = lines.get(title, style, look.titleLines, inner) {
        measureLines(measurer, title, style, look.titleLines, inner.toFloat(), inner.toFloat())
    }
    clipRect(box.left, box.top, box.right, box.bottom) {
        var lineTop = box.top + padTop
        for (line in titleLines) {
            drawText(line, ink, Offset(box.left + padStart, lineTop))
            lineTop += line.size.height
        }
        val titleHeight = lineTop - (box.top + padTop)
        if (look.showTime) {
            val timeLayout = measurer.measure(
                text = WeekTimeText.minuteRange(startMinute, endMinute),
                style = titleStyle.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Normal),
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
                maxLines = 1,
                constraints = Constraints(maxWidth = inner),
            )
            val top = box.top + padTop + titleHeight + 1.dp.toPx()
            if (top + timeLayout.size.height <= box.bottom) drawText(timeLayout, ink.copy(alpha = 0.85f), Offset(box.left + padStart, top))
        }
    }
}

private fun DrawScope.drawBar(
    box: Rect2,
    bar: ActiveSelection.Bar,
    measurer: TextMeasurer,
    titleStyle: TextStyle,
    palette: SelectionPalette,
    d: Float,
) {
    val colorArgb = bar.occurrence.color
    val fill = Color(colorArgb)
    val ink = Color(ColorMath.inkFor(colorArgb))
    val size = Size(box.width, box.height)
    val radius = NcShapes.bar.topStart.toPx(size, this)
    val topLeft = Offset(box.left, box.top)
    liftShadow(topLeft, size, radius, fill, palette.dark, palette.paints)
    val dark = Color(ColorMath.mix(colorArgb, 0xFF000000.toInt(), 0.30))
    drawRoundRect(dark, topLeft - Offset(3.5f * d, 3.5f * d), Size(size.width + 7f * d, size.height + 7f * d), CornerRadius(radius + 3.5f * d))
    drawRoundRect(palette.surface, topLeft - Offset(2f * d, 2f * d), Size(size.width + 4f * d, size.height + 4f * d), CornerRadius(radius + 2f * d))
    drawRoundRect(fill, topLeft, size, CornerRadius(radius))
    val layout = measurer.measure(
        text = bar.occurrence.title,
        style = titleStyle.copy(lineHeight = 16.sp),
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
        maxLines = 1,
        constraints = Constraints(maxWidth = (box.width - 12f * d).toInt().coerceAtLeast(0)),
    )
    clipRect(box.left, box.top, box.right, box.bottom) {
        drawText(layout, ink, Offset(box.left + 6f * d, box.top + (box.height - layout.size.height) / 2f))
    }
    val centerY = box.top + box.height / 2f
    if (bar.hasStartHandle) drawHandle(Offset(box.left, centerY), colorArgb, palette.paints)
    if (bar.hasEndHandle) drawHandle(Offset(box.right, centerY), colorArgb, palette.paints)
}

/** The two shadows of the raised block (`--lift-shadow`), stronger in the dark theme. */
private fun DrawScope.liftShadow(topLeft: Offset, size: Size, radius: Float, fill: Color, dark: Boolean, paints: SelectionPaints) {
    val d = density
    val near = Color.Black.copy(alpha = if (dark) 0.50f else 0.10f)
    val far = Color.Black.copy(alpha = if (dark) 0.55f else 0.18f)
    shadowedRoundRect(topLeft, size, radius, fill, blur = 4f * d * 0.6f, dy = 2f * d, shadow = near, paint = paints.shadow)
    shadowedRoundRect(topLeft, size, radius, fill, blur = 24f * d * 0.6f, dy = 10f * d, shadow = far, paint = paints.shadow)
}

private fun DrawScope.shadowedRoundRect(topLeft: Offset, size: Size, radius: Float, fill: Color, blur: Float, dy: Float, shadow: Color, paint: FrameworkPaint) {
    drawIntoCanvas { canvas ->
        paint.color = fill.toArgb()
        paint.setShadowLayer(blur, 0f, dy, shadow.toArgb())
        canvas.nativeCanvas.drawRoundRect(topLeft.x, topLeft.y, topLeft.x + size.width, topLeft.y + size.height, radius, radius, paint)
    }
}

/** Handles on the middle of the top and bottom edge (DESIGN 7). */
private fun DrawScope.drawHandles(box: Rect2, colorArgb: Int, top: Boolean, paints: SelectionPaints) {
    if (top) drawHandle(Offset(box.centerX, box.top), colorArgb, paints)
    drawHandle(Offset(box.centerX, box.bottom), colorArgb, paints)
}

/** A handle: 12 dp, white, 2 dp ring in the calendar colour, a small shadow. */
private fun DrawScope.drawHandle(center: Offset, colorArgb: Int, paints: SelectionPaints) {
    val r = 6.dp.toPx()
    val ring = 2.dp.toPx()
    drawIntoCanvas { canvas ->
        val paint = paints.handle
        paint.color = Color.White.toArgb()
        paint.setShadowLayer(3.dp.toPx() * 0.6f, 0f, 1.dp.toPx(), Color.Black.copy(alpha = 0.30f).toArgb())
        canvas.nativeCanvas.drawCircle(center.x, center.y, r, paint)
    }
    drawCircle(Color(colorArgb), radius = r, center = center)
    drawCircle(Color.White, radius = r - ring, center = center)
}

/** The time pill in the hour column at the dragged edge: accent fill, 11/600, 18 high (DESIGN 7). */
private fun DrawScope.drawPill(
    g: GridGeometry,
    edgeMinute: Int?,
    measurer: TextMeasurer,
    style: TextStyle,
    palette: SelectionPalette,
    d: Float,
) {
    if (edgeMinute == null) return
    val y = g.yOfMinute(edgeMinute.toFloat())
    if (y < g.gridTop - 9f * d || y > g.gridTop + g.viewportHeight + 9f * d) return
    val width = g.metrics.gutterWidth - 8f * d
    val height = 18f * d
    val layout = measurer.measure(WeekTimeText.minute(edgeMinute), style)
    clipRect(0f, g.gridTop, size.width, g.gridTop + g.viewportHeight) {
        drawRoundRect(palette.pill, Offset(4f * d, y - height / 2f), Size(width, height), CornerRadius(height / 2f))
        drawText(layout, palette.onPill, Offset(4f * d + (width - layout.size.width) / 2f, y - layout.size.height / 2f))
    }
}

/** The tooltip over a draft: 12/500 on the inverse surface, radius 4, padding 4 x 8, 10 dp above the block. */
private fun DrawScope.drawHint(
    box: Rect2,
    text: String,
    measurer: TextMeasurer,
    style: TextStyle,
    palette: SelectionPalette,
    d: Float,
    pageWidth: Float,
) {
    val layout = measurer.measure(text, style, softWrap = false, maxLines = 1)
    val width = layout.size.width + 16f * d
    val height = layout.size.height + 8f * d
    val left = min(max(box.centerX - width / 2f, 4f * d), pageWidth - width - 4f * d)
    val top = box.top - 10f * d - height
    drawRoundRect(palette.hint, Offset(left, top), Size(width, height), CornerRadius(4f * d))
    drawText(layout, palette.onHint, Offset(left + 8f * d, top + 4f * d))
}
