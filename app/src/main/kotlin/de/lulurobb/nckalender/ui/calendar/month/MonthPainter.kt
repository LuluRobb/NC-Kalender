package de.lulurobb.nckalender.ui.calendar.month

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.ui.calendar.formatDe
import de.lulurobb.nckalender.ui.calendar.week.BlockColors
import de.lulurobb.nckalender.ui.theme.NcColors
import de.lulurobb.nckalender.ui.theme.NcTypography
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.month.MonthWeekLayout
import de.lulurobb.nckalender.viewlogic.month.MonthWeekResult
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.round

/** A rectangle in pixels. */
internal data class PxRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** The sizes of the month page in dp (DESIGN 5.5) and the pixel rectangles derived from them: pure, tested on the JVM. */
internal object MonthMetrics {
    /** The weekday row. */
    const val HEADER_DP = 28f

    /** The week number column, only with ES-03. */
    const val WEEK_NUMBER_DP = 28f

    /** The day number circle: 24 wide, 4 below the top line of the cell. */
    const val DAY_CIRCLE_DP = 24f
    const val DAY_TOP_DP = 4f

    /** The week number text stands 9 below the top line. */
    const val WEEK_NUMBER_TOP_DP = 9f

    /** The bars are inset by 1 dp from the cell edges, with 4 dp of text padding and a corner radius of 4. */
    const val BAR_INSET_DP = 1f
    const val BAR_PADDING_DP = 4f
    const val BAR_RADIUS_DP = 4f
    const val ICON_DP = 11f

    /** A row lower than this (landscape) has no bars, only "+N" with the number of all events of the day (m8). */
    const val COMPACT_ROW_DP = MonthData.COMPACT_ROW_DP

    /** The page geometry in pixels; the grid ends [bottomPaddingPx] above the bottom of the page (the navigation bar). */
    fun geometry(
        grid: MonthGrid,
        widthPx: Float,
        heightPx: Float,
        bottomPaddingPx: Float,
        density: Float,
        showWeekNumbers: Boolean,
    ) = MonthGeometry(
        grid = grid,
        width = widthPx,
        height = (heightPx - bottomPaddingPx).coerceAtLeast(HEADER_DP * density + grid.rows),
        headerHeight = HEADER_DP * density,
        weekNumberWidth = if (showWeekNumbers) WEEK_NUMBER_DP * density else 0f,
    )

    /** The line between two rows and cells: 1 dp, at least one pixel. */
    fun line(density: Float): Float = max(1f, round(density))

    /** Whether the rows of [geometry] are too low for bars (m8). */
    fun isCompact(geometry: MonthGeometry, density: Float): Boolean = geometry.rowHeight / density < COMPACT_ROW_DP

    /** The top of the week row [row]. */
    fun rowTop(geometry: MonthGeometry, row: Int): Float = geometry.headerHeight + row * geometry.rowHeight

    /** The rectangle of a bar over the columns [firstColumn]..[lastColumn] of the week row [row], in the bar row [barRow] (DESIGN 5.5). */
    fun barRect(geometry: MonthGeometry, density: Float, row: Int, firstColumn: Int, lastColumn: Int, barRow: Int): PxRect {
        val cellW = geometry.cellWidth
        val left = geometry.weekNumberWidth + firstColumn * cellW + BAR_INSET_DP * density
        val right = max(left, geometry.weekNumberWidth + (lastColumn + 1) * cellW - BAR_INSET_DP * density)
        val top = rowTop(geometry, row) + (MonthWeekLayout.BARS_TOP + barRow * (MonthWeekLayout.BAR_HEIGHT + MonthWeekLayout.BAR_GAP)) * density
        return PxRect(left, top, right, top + MonthWeekLayout.BAR_HEIGHT * density)
    }

    /** The left and right edges of the parts of [bar] over the days that do not belong to the month (drawn at 50 %). */
    fun dimmedSegments(geometry: MonthGeometry, row: Int, firstColumn: Int, lastColumn: Int, bar: PxRect): List<Pair<Float, Float>> {
        val days = geometry.grid.weeks[row].days
        val result = ArrayList<Pair<Float, Float>>()
        for (column in firstColumn..lastColumn) {
            if (geometry.grid.isInMonth(days[column])) continue
            val columnLeft = geometry.weekNumberWidth + column * geometry.cellWidth
            result += max(bar.left, columnLeft) to minOf(bar.right, columnLeft + geometry.cellWidth)
        }
        return result
    }
}

/**
 * The text layouts that are the same on every month page (day numbers, weekday names, week numbers), measured once and shared by
 * the pages (m10). Fixed text size: the system font scale does not apply (m9), so a number never leaves its circle of 24 dp and a
 * bar title never leaves its bar of 16 dp; the screen reader and the day view still follow the font scale. Main thread only.
 */
internal class MonthLabels(private val measurer: TextMeasurer, type: NcTypography, density: Float) {
    private val fixed = Density(density, 1f)
    private val numberStyle = type.caption.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    private val strongStyle = numberStyle.copy(fontWeight = FontWeight.SemiBold)
    private val headerStyle = type.caption.copy(fontWeight = FontWeight.Medium)
    private val weekNumberStyle = type.caption
    private val cache = HashMap<String, TextLayoutResult>()

    /** The day number 1..31, [strong] for the selected day (weight 600). */
    fun number(day: Int, strong: Boolean): TextLayoutResult = layout((if (strong) "s" else "n") + day, day.toString(), if (strong) strongStyle else numberStyle)

    /** A weekday name or the "KW" of the head row (11/500). */
    fun header(text: String): TextLayoutResult = layout("h$text", text, headerStyle)

    /** The number of a week (11/400). */
    fun weekNumber(week: Int): TextLayoutResult = layout("w$week", week.toString(), weekNumberStyle)

    private fun layout(key: String, text: String, style: TextStyle): TextLayoutResult =
        cache.getOrPut(key) { measurer.measure(text = text, style = style, softWrap = false, maxLines = 1, density = fixed) }
}

/** One bar of the month, measured: the shape, the text layout and the colours of the normal and the past look. */
internal class MonthBar(
    val occurrence: Occurrence,
    val row: Int,
    val rect: PxRect,
    val rowTop: Float,
    val rowBottom: Float,
    val shape: Path,
    val title: TextLayoutResult,
    val textLeft: Float,
    val conflict: Boolean,
    val normal: BlockColors,
    val past: BlockColors,
    /** The left and right edges of the parts that lie in the days of other months (drawn at 50 %). */
    val dimmed: List<Pair<Float, Float>>,
)

/** The "+N" of one cell, at its place in pixels. */
internal class MonthMore(val layout: TextLayoutResult, val x: Float, val y: Float, val rowTop: Float, val rowBottom: Float)

/** The bars and "+N" of a page, built off the main thread and drawn when they are there (m10). */
internal class MonthBars(val bars: List<MonthBar>, val more: List<MonthMore>) {
    companion object {
        val EMPTY = MonthBars(emptyList(), emptyList())
    }
}

/**
 * Builds the bars and the "+N" of the rows from the packing of `:viewlogic` ([layouts]): the paths, the text layouts and the
 * colours. It touches no Compose state and uses its own [measurer], so it can run on a background thread. The text has a fixed
 * size ([fixed], m9). With [compact] rows (m8) there are no bars; the "+N" of a day then stands on the line of its number, right
 * aligned, and counts all its events.
 */
internal object MonthBarsBuilder {

    fun build(
        geometry: MonthGeometry,
        density: Float,
        layouts: List<MonthWeekResult>,
        occurrences: Map<OccurrenceRef, Occurrence>,
        moreFormat: String,
        colors: NcColors,
        compact: Boolean,
        measurer: TextMeasurer,
        type: NcTypography,
    ): MonthBars {
        val fixed = Density(density, 1f)
        val barStyle = type.captionStrong.copy(lineHeight = 16.sp)
        val bars = ArrayList<MonthBar>()
        val more = ArrayList<MonthMore>()
        val cellW = geometry.cellWidth
        val rowH = geometry.rowHeight
        val pastFade = colors.pastFade.toDouble()
        val bg = colors.bg.toArgb()
        val flat = CornerRadius.Zero
        val round = CornerRadius(MonthMetrics.BAR_RADIUS_DP * density)
        for ((row, result) in layouts.withIndex()) {
            val rowTop = MonthMetrics.rowTop(geometry, row)
            val rowBottom = rowTop + rowH
            for (placement in result.bars) {
                val occurrence = occurrences[placement.ref] ?: continue
                val rect = MonthMetrics.barRect(geometry, density, row, placement.firstColumn, placement.lastColumn, placement.row)
                val shape = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect.left, rect.top, rect.right, rect.bottom,
                            topLeftCornerRadius = if (placement.continuesBefore) flat else round,
                            topRightCornerRadius = if (placement.continuesAfter) flat else round,
                            bottomRightCornerRadius = if (placement.continuesAfter) flat else round,
                            bottomLeftCornerRadius = if (placement.continuesBefore) flat else round,
                        ),
                    )
                }
                val padding = MonthMetrics.BAR_PADDING_DP * density
                val iconSpace = if (occurrence.hasConflict) (MonthMetrics.ICON_DP + 2f) * density else 0f
                val textWidth = (rect.width - 2 * padding - iconSpace).toInt().coerceAtLeast(0)
                val title = measurer.measure(
                    text = occurrence.title,
                    style = barStyle,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                    maxLines = 1,
                    constraints = Constraints(maxWidth = textWidth),
                    density = fixed,
                    skipCache = true,
                )
                bars += MonthBar(
                    occurrence = occurrence,
                    row = row,
                    rect = rect,
                    rowTop = rowTop,
                    rowBottom = rowBottom,
                    shape = shape,
                    title = title,
                    textLeft = rect.left + padding + iconSpace,
                    conflict = occurrence.hasConflict,
                    normal = BlockColors.of(occurrence.color, false, bg, pastFade),
                    past = BlockColors.of(occurrence.color, true, bg, pastFade),
                    dimmed = MonthMetrics.dimmedSegments(geometry, row, placement.firstColumn, placement.lastColumn, rect),
                )
            }
            for (column in 0 until 7) {
                val hidden = result.overflow[column]
                if (hidden <= 0) continue
                val layout = measurer.measure(
                    text = moreFormat.formatDe(hidden),
                    style = barStyle,
                    softWrap = false,
                    maxLines = 1,
                    density = fixed,
                    skipCache = true,
                )
                val cellLeft = geometry.weekNumberWidth + column * cellW
                val x: Float
                val y: Float
                if (compact) {
                    x = cellLeft + cellW - 4f * density - layout.size.width
                    y = rowTop + MonthMetrics.line(density) + (MonthMetrics.DAY_TOP_DP + (MonthMetrics.DAY_CIRCLE_DP - 16f) / 2f) * density
                } else {
                    x = cellLeft + (cellW - layout.size.width) / 2f
                    y = rowTop + (MonthWeekLayout.BARS_TOP + result.visibleRows * (MonthWeekLayout.BAR_HEIGHT + MonthWeekLayout.BAR_GAP)) * density +
                        (MonthWeekLayout.BAR_HEIGHT * density - layout.size.height) / 2f
                }
                more += MonthMore(layout, x, y, rowTop, rowBottom)
            }
        }
        return MonthBars(bars, more)
    }
}

/**
 * Draws the month page into one canvas (AN-04, DESIGN 5.5, 9.6): the lines, the weekday row, the week numbers, the day
 * numbers with the circles, the bars and the "+N". The labels come from the shared [MonthLabels]; the bars from
 * [MonthBarsBuilder] (passed to [draw], they may arrive later than the page). [draw] only reads what changes on its own (the
 * selected day, the dragged range, today, the clock), so a tap redraws without measuring text again. Bars and "+N" are
 * clipped to their row (m8).
 *
 * The page is in pixels: [geometry] is the one of the gesture machine, so what is drawn is what a touch finds.
 */
internal class MonthPainter(
    val geometry: MonthGeometry,
    private val density: Float,
    private val labels: MonthLabels,
    private val showWeekNumbers: Boolean,
    weekHeader: String,
    weekdayNames: List<String>,
    private val warningIcon: Painter,
) {
    private val grid = geometry.grid
    private val weekdayLabels: List<TextLayoutResult> = weekdayNames.map { labels.header(it) }
    private val weekHeaderLabel: TextLayoutResult? = if (showWeekNumbers) labels.header(weekHeader) else null
    private val weekNumberLabels: List<TextLayoutResult> = if (showWeekNumbers) grid.weeks.map { labels.weekNumber(it.isoWeek) } else emptyList()

    /**
     * Draws the page. [range] is the dragged range of days (GE-07, tinted cells), [selected] the selected day (GE-05),
     * [today] the day of [now]; a bar of an event that has ended at [now] is faded (AN-15).
     */
    fun draw(
        scope: DrawScope,
        colors: NcColors,
        today: LocalDate,
        selected: LocalDate?,
        range: Pair<LocalDate, LocalDate>?,
        now: Instant,
        zone: ZoneId,
        bars: MonthBars,
    ) = with(scope) {
        val cellW = geometry.cellWidth
        val rowH = geometry.rowHeight
        val header = geometry.headerHeight
        val kw = geometry.weekNumberWidth
        val line = MonthMetrics.line(density)

        // The tint of the dragged days, under the lines.
        if (range != null) {
            for ((row, week) in grid.weeks.withIndex()) {
                for ((column, day) in week.days.withIndex()) {
                    if (day.isBefore(range.first) || day.isAfter(range.second)) continue
                    drawRect(colors.accentSoft, Offset(kw + column * cellW, header + row * rowH), Size(cellW, rowH))
                }
            }
        }

        // The weekday row (11/500, the week number column "KW" quiet).
        weekHeaderLabel?.let { label ->
            drawText(label, colors.label3, Offset((kw - label.size.width) / 2f, (header - label.size.height) / 2f))
        }
        for ((column, label) in weekdayLabels.withIndex()) {
            drawText(label, colors.label2, Offset(kw + (column + 0.5f) * cellW - label.size.width / 2f, (header - label.size.height) / 2f))
        }

        // Lines: the top line of every row over the full width, the left line of every cell.
        for (row in 0 until grid.rows) {
            val top = header + row * rowH
            drawRect(colors.grid, Offset(0f, top), Size(size.width, line))
            for (column in 0 until 7) drawRect(colors.grid, Offset(kw + column * cellW, top), Size(line, rowH))
            if (showWeekNumbers) {
                val label = weekNumberLabels[row]
                drawText(label, colors.label3, Offset((kw - label.size.width) / 2f, top + line + MonthMetrics.WEEK_NUMBER_TOP_DP * density))
            }
        }

        // Day numbers: today filled, the selected day tinted, other months quiet.
        val radius = MonthMetrics.DAY_CIRCLE_DP * density / 2f
        for ((row, week) in grid.weeks.withIndex()) {
            val top = header + row * rowH
            for ((column, day) in week.days.withIndex()) {
                val isToday = day == today
                val isSelected = day == selected
                val center = Offset(kw + (column + 0.5f) * cellW, top + line + MonthMetrics.DAY_TOP_DP * density + radius)
                when {
                    isToday -> drawCircle(colors.accentFill, radius, center)
                    isSelected -> drawCircle(colors.dayCircle, radius, center)
                }
                val label = labels.number(day.dayOfMonth, strong = isSelected && !isToday)
                val ink = when {
                    isToday -> colors.onAccent
                    isSelected -> colors.dayInk
                    grid.isInMonth(day) -> colors.label
                    else -> colors.label3
                }
                drawText(label, ink, Offset(center.x - label.size.width / 2f, center.y - label.size.height / 2f))
            }
        }

        // Bars, then the dimming of the parts in other months, then "+N", each clipped to its row.
        for (bar in bars.bars) {
            val look = if (EventSpan.isPast(bar.occurrence.time, now, zone)) bar.past else bar.normal
            clipRect(0f, bar.rowTop, size.width, bar.rowBottom) {
                drawPath(bar.shape, look.fill)
                clipRect(bar.rect.left, bar.rect.top, bar.rect.right, bar.rect.bottom) {
                    if (bar.conflict) {
                        val icon = MonthMetrics.ICON_DP * density
                        translate(bar.rect.left + MonthMetrics.BAR_PADDING_DP * density, bar.rect.top + (bar.rect.height - icon) / 2f) {
                            with(warningIcon) { draw(Size(icon, icon), colorFilter = ColorFilter.tint(look.text)) }
                        }
                    }
                    drawText(bar.title, look.text, Offset(bar.textLeft, bar.rect.top + (bar.rect.height - bar.title.size.height) / 2f))
                }
                for ((from, to) in bar.dimmed) {
                    drawRect(colors.bg.copy(alpha = OTHER_MONTH_BAR_FADE), Offset(from, bar.rect.top), Size(to - from, bar.rect.height))
                }
            }
        }
        for (item in bars.more) {
            clipRect(0f, item.rowTop, size.width, item.rowBottom) {
                drawText(item.layout, colors.label2, Offset(item.x, item.y))
            }
        }
    }

    private companion object {
        /** Bars in the days of other months are shown at 50 % (DESIGN 5.5): half of the page colour is laid over them. */
        const val OTHER_MONTH_BAR_FADE = 0.5f
    }
}
