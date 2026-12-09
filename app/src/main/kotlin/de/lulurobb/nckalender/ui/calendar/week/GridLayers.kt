package de.lulurobb.nckalender.ui.calendar.week

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.grid.TimeAxis
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The background of the time axis, drawn in one pass (9.6): weekend shading (AN-14), the hour and half hour lines, the
 * column lines, the hour labels in the hour column and the current time label (AN-13). The coordinates are those of
 * the time axis viewport. The scroll offset and the hour height are read in the draw lambda only, so scrolling and
 * zooming redraw this one layer without recomposing anything, and only the visible hours are drawn. The text is laid out
 * once per style (the 24 hour labels) and drawn from the cached results.
 */
@Composable
internal fun GridBackground(
    geometry: PageGeometry,
    shadeWeekend: Boolean,
    now: Instant,
    zone: ZoneId,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    val type = NcTheme.type
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val labelStyle = remember(type) { type.label.copy(fontWeight = FontWeight.Normal) }
    val nowStyle = remember(type) { type.label.copy(fontWeight = FontWeight.Bold) }
    val hourLabels = remember(measurer, labelStyle) {
        List(24) { hour -> measurer.measure(String.format(Locale.ROOT, "%02d:00", hour), labelStyle) }
    }
    val nowZoned = remember(now, zone) { now.atZone(zone) }
    val todayColumn = geometry.grid.days.indexOf(nowZoned.toLocalDate())
    val nowMinute = nowZoned.hour * 60 + nowZoned.minute
    val nowLayout = remember(measurer, nowStyle, nowMinute) {
        measurer.measure(String.format(Locale.ROOT, "%02d:%02d", nowMinute / 60, nowMinute % 60), nowStyle)
    }
    val weekend = remember(geometry.grid.days, shadeWeekend) {
        geometry.grid.days.map { shadeWeekend && (it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY) }
    }
    val oneDp = with(LocalDensity.current) { 1.dp.toPx() }

    Canvas(modifier) {
        val g = geometry.current()
        val hour = g.hourHeight
        val scroll = g.scrollY
        val gutter = g.metrics.gutterWidth
        val contentBottom = 24f * hour - scroll
        val top = max(0f, -scroll)
        val bottom = min(size.height, contentBottom)
        if (bottom <= top) return@Canvas

        for (column in weekend.indices) {
            if (weekend[column]) {
                drawRect(colors.fill3, Offset(g.columnLeft(column), top), Size(g.columnWidth, bottom - top))
            }
        }
        val firstHour = max(0, floor(scroll / hour).toInt())
        val lastHour = min(23, ceil((scroll + size.height) / hour).toInt())
        for (h in firstHour..lastHour) {
            val y = h * hour - scroll
            drawRect(colors.grid, Offset(gutter, y), Size(size.width - gutter, oneDp))
            drawRect(colors.gridHalf, Offset(gutter, y + hour / 2f), Size(size.width - gutter, oneDp))
        }
        for (column in 0 until g.columnCount) {
            drawRect(colors.grid, Offset(g.columnLeft(column), top), Size(oneDp, bottom - top))
        }
        drawHourLabels(hourLabels, nowLayout, g.hourHeight, scroll, gutter, nowMinute, todayColumn >= 0, colors.label2, colors.now)
    }
}

private fun DrawScope.drawHourLabels(
    labels: List<TextLayoutResult>,
    nowLabel: TextLayoutResult,
    hourHeight: Float,
    scroll: Float,
    gutter: Float,
    nowMinute: Int,
    showNow: Boolean,
    labelColor: Color,
    nowColor: Color,
) {
    val minDistance = 14.dp.toPx()
    for (h in 1..23) {
        val y = h * hourHeight - scroll
        val label = labels[h]
        if (y + label.size.height / 2f < 0f || y - label.size.height / 2f > size.height) continue
        if (showNow && TimeAxis.hourLabelHidden(h, nowMinute, hourHeight, minDistance)) continue
        drawText(label, labelColor, Offset((gutter - label.size.width) / 2f, y - label.size.height / 2f))
    }
    if (showNow) {
        val y = nowMinute * hourHeight / 60f - scroll
        if (y + nowLabel.size.height / 2f >= 0f && y - nowLabel.size.height / 2f <= size.height) {
            drawText(nowLabel, nowColor, Offset((gutter - nowLabel.size.width) / 2f, y - nowLabel.size.height / 2f))
        }
    }
}

/**
 * The now line (AN-13, DESIGN 5.3), above the event blocks: 2 px in the colour `now` across today's column with a dot
 * of 8 dp on its left edge, 1 px at 40 % across the other columns. Only drawn when today is one of the days.
 */
@Composable
internal fun NowLine(
    geometry: PageGeometry,
    now: Instant,
    zone: ZoneId,
    modifier: Modifier = Modifier,
) {
    val color = NcTheme.colors.now
    val nowZoned = remember(now, zone) { now.atZone(zone) }
    val todayColumn = geometry.grid.days.indexOf(nowZoned.toLocalDate())
    if (todayColumn < 0) return
    val nowMinute = nowZoned.hour * 60 + nowZoned.minute
    val density = LocalDensity.current
    Canvas(modifier) {
        val g = geometry.current()
        val y = g.yOfMinute(nowMinute.toFloat()) - g.gridTop
        if (y < -4.dp.toPx() || y > size.height + 4.dp.toPx()) return@Canvas
        val gutter = g.metrics.gutterWidth
        val faint = color.copy(alpha = 0.4f)
        drawRect(faint, Offset(gutter, y - 0.5f * density.density), Size(size.width - gutter, density.density))
        drawRect(color, Offset(g.columnLeft(todayColumn), y - density.density), Size(g.columnWidth, 2f * density.density))
        drawCircle(color, radius = 4.dp.toPx(), center = Offset(g.columnLeft(todayColumn), y))
    }
}
