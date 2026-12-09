package de.lulurobb.nckalender.ui.calendar.week

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.theme.NcTheme
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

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
    val density = LocalDensity.current
    val labelStyle = remember(type) { type.label.copy(fontWeight = FontWeight.Normal) }
    val nowStyle = remember(type) { type.label.copy(fontWeight = FontWeight.Bold) }
    // At a large font scale "07:00" must still fit the hour column: the size shrinks to the column (AN-13).
    val maxLabelWidth = geometry.metrics.gutterWidth - 4f * geometry.density
    val labelSize = remember(measurer, labelStyle, maxLabelWidth, density.fontScale) {
        fitSize(measurer, labelStyle, nowStyle, maxLabelWidth)
    }
    val hourLabels = remember(measurer, labelStyle, labelSize) {
        val style = labelStyle.copy(fontSize = labelSize)
        List(24) { hour -> measurer.measure(String.format(Locale.ROOT, "%02d:00", hour), style) }
    }
    val nowZoned = remember(now, zone) { now.atZone(zone) }
    val todayColumn = geometry.grid.days.indexOf(nowZoned.toLocalDate())
    val nowMinute = nowZoned.hour * 60 + nowZoned.minute
    val nowLayout = remember(measurer, nowStyle, labelSize, nowMinute) {
        measurer.measure(String.format(Locale.ROOT, "%02d:%02d", nowMinute / 60, nowMinute % 60), nowStyle.copy(fontSize = labelSize))
    }
    val weekend = remember(geometry.grid.days, shadeWeekend) {
        geometry.grid.days.map { shadeWeekend && (it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY) }
    }
    val thickness = max(1f, round(geometry.density))

    Canvas(modifier) {
        val g = geometry.current()
        val hour = g.hourHeight
        val scroll = g.scrollY
        val gutter = g.metrics.gutterWidth
        // Positions come from the geometry (minute -> y) and are snapped to whole pixels, so lines stay sharp.
        fun y(minute: Float): Float = round(g.yOfMinute(minute) - g.gridTop)
        val top = max(0f, y(0f))
        val bottom = min(size.height, y(24f * 60f))
        if (bottom <= top) return@Canvas

        for (column in weekend.indices) {
            if (weekend[column]) {
                drawRect(colors.fill3, Offset(g.columnLeft(column), top), Size(g.columnWidth, bottom - top))
            }
        }
        val firstHour = max(0, floor(scroll / hour).toInt())
        val lastHour = min(23, ceil((scroll + size.height) / hour).toInt())
        for (h in firstHour..lastHour) {
            val lineY = y(h * 60f)
            drawRect(colors.grid, Offset(gutter, lineY), Size(size.width - gutter, thickness))
            drawRect(colors.gridHalf, Offset(gutter, y(h * 60f + 30f)), Size(size.width - gutter, thickness))
        }
        for (column in 0 until g.columnCount) {
            drawRect(colors.grid, Offset(round(g.columnLeft(column)), top), Size(thickness, bottom - top))
        }
        val shown = HourLabels.shown(if (todayColumn >= 0) nowMinute else null, hour, 14.dp.toPx())
        for (h in shown) {
            val label = hourLabels[h]
            val labelY = g.yOfMinute(h * 60f) - g.gridTop
            if (labelY + label.size.height / 2f < 0f || labelY - label.size.height / 2f > size.height) continue
            drawText(label, colors.label2, Offset((gutter - label.size.width) / 2f, labelY - label.size.height / 2f))
        }
        if (todayColumn >= 0) {
            val labelY = g.yOfMinute(nowMinute.toFloat()) - g.gridTop
            if (labelY + nowLayout.size.height / 2f >= 0f && labelY - nowLayout.size.height / 2f <= size.height) {
                drawText(nowLayout, colors.now, Offset((gutter - nowLayout.size.width) / 2f, labelY - nowLayout.size.height / 2f))
            }
        }
    }
}

/** The label font size: the style's own, or smaller when "00:00" (also in bold) would be wider than [maxWidth] px. */
private fun fitSize(measurer: TextMeasurer, normal: TextStyle, bold: TextStyle, maxWidth: Float): TextUnit {
    val widest = max(measurer.measure("00:00", normal).size.width, measurer.measure("00:00", bold).size.width)
    if (widest <= maxWidth || widest <= 0) return normal.fontSize
    return normal.fontSize * (maxWidth / widest)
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
