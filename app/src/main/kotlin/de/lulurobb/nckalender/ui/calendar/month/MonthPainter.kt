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
import androidx.compose.ui.unit.sp
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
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

/** The sizes of the month page in dp (DESIGN 5.5). */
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
}

/** One bar of the month, measured: the shape, the text layout and the colours of the normal and the past look. */
internal class MonthBar(
    val occurrence: Occurrence,
    val row: Int,
    val firstColumn: Int,
    val lastColumn: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val shape: Path,
    val title: TextLayoutResult,
    val textLeft: Float,
    val conflict: Boolean,
    val normal: BlockColors,
    val past: BlockColors,
    /** The left and right edges of the parts that lie in the days of other months (drawn at 50 %). */
    val dimmed: List<Pair<Float, Float>>,
)

/** The "+N" of one cell. */
internal class MonthMore(val row: Int, val column: Int, val layout: TextLayoutResult, val top: Float)

/**
 * Draws the month page into one canvas (AN-04, DESIGN 5.5, 9.6): the lines, the weekday row, the week numbers, the day
 * numbers with the circles, the bars and the "+N". Everything that depends on data and size (text layouts, the paths of the
 * bars) is built once in the constructor; [draw] only reads the state that changes on its own (the selected day, the dragged
 * range, today, the clock), so a tap redraws without measuring text again.
 *
 * The page is in pixels: [geometry] is the one of the gesture machine, so what is drawn is what a touch finds.
 */
internal class MonthPainter(
    val geometry: MonthGeometry,
    private val density: Float,
    layouts: List<MonthWeekResult>?,
    occurrences: Map<OccurrenceRef, Occurrence>,
    private val showWeekNumbers: Boolean,
    weekHeader: String,
    weekdayNames: List<String>,
    moreFormat: String,
    colors: NcColors,
    private val textMeasurer: TextMeasurer,
    type: NcTypography,
    private val warningIcon: Painter,
) {
    private val grid = geometry.grid
    private val numberStyle = type.caption.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    private val numbers: Array<TextLayoutResult> = Array(32) { measure(it.toString(), numberStyle) }
    private val strongNumbers: Array<TextLayoutResult> = Array(32) { measure(it.toString(), numberStyle.copy(fontWeight = FontWeight.SemiBold)) }
    private val weekdayLabels: List<TextLayoutResult> = weekdayNames.map { measure(it, type.caption.copy(fontWeight = FontWeight.Medium)) }
    private val weekHeaderLabel: TextLayoutResult? = if (showWeekNumbers) measure(weekHeader, type.caption.copy(fontWeight = FontWeight.Medium)) else null
    private val weekNumberLabels: List<TextLayoutResult> =
        if (showWeekNumbers) grid.weeks.map { measure(it.isoWeek.toString(), type.caption) } else emptyList()

    /** The bars that are drawn, in the order of the rows. */
    val bars: List<MonthBar>
    private val more: List<MonthMore>

    init {
        val barsOut = ArrayList<MonthBar>()
        val moreOut = ArrayList<MonthMore>()
        if (layouts != null) {
            val barStyle = type.captionStrong.copy(lineHeight = 16.sp)
            val moreStyle = type.captionStrong.copy(lineHeight = 16.sp)
            val cellW = geometry.cellWidth
            val rowH = geometry.rowHeight
            val pastFade = colors.pastFade.toDouble()
            val bg = colors.bg.toArgb()
            for ((row, result) in layouts.withIndex()) {
                val rowTop = geometry.headerHeight + row * rowH
                val days = grid.weeks[row].days
                for (placement in result.bars) {
                    val occurrence = occurrences[placement.ref] ?: continue
                    val left = geometry.weekNumberWidth + placement.firstColumn * cellW + MonthMetrics.BAR_INSET_DP * density
                    val right = max(left, geometry.weekNumberWidth + (placement.lastColumn + 1) * cellW - MonthMetrics.BAR_INSET_DP * density)
                    val top = rowTop + (MonthWeekLayout.BARS_TOP + placement.row * (MonthWeekLayout.BAR_HEIGHT + MonthWeekLayout.BAR_GAP)) * density
                    val bottom = top + MonthWeekLayout.BAR_HEIGHT * density
                    val flat = CornerRadius.Zero
                    val round = CornerRadius(MonthMetrics.BAR_RADIUS_DP * density)
                    val shape = Path().apply {
                        addRoundRect(
                            RoundRect(
                                left, top, right, bottom,
                                topLeftCornerRadius = if (placement.continuesBefore) flat else round,
                                topRightCornerRadius = if (placement.continuesAfter) flat else round,
                                bottomRightCornerRadius = if (placement.continuesAfter) flat else round,
                                bottomLeftCornerRadius = if (placement.continuesBefore) flat else round,
                            ),
                        )
                    }
                    val padding = MonthMetrics.BAR_PADDING_DP * density
                    val iconSpace = if (occurrence.hasConflict) (MonthMetrics.ICON_DP + 2f) * density else 0f
                    val textWidth = (right - left - 2 * padding - iconSpace).toInt().coerceAtLeast(0)
                    val title = textMeasurer.measure(
                        text = occurrence.title,
                        style = barStyle,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                        maxLines = 1,
                        constraints = Constraints(maxWidth = textWidth),
                        skipCache = true,
                    )
                    val dimmed = ArrayList<Pair<Float, Float>>()
                    for (column in placement.firstColumn..placement.lastColumn) {
                        if (grid.isInMonth(days[column])) continue
                        val columnLeft = geometry.weekNumberWidth + column * cellW
                        dimmed += max(left, columnLeft) to minOf(right, columnLeft + cellW)
                    }
                    barsOut += MonthBar(
                        occurrence = occurrence,
                        row = row,
                        firstColumn = placement.firstColumn,
                        lastColumn = placement.lastColumn,
                        left = left, top = top, right = right, bottom = bottom,
                        shape = shape,
                        title = title,
                        textLeft = left + padding + iconSpace,
                        conflict = occurrence.hasConflict,
                        normal = BlockColors.of(occurrence.color, false, bg, pastFade),
                        past = BlockColors.of(occurrence.color, true, bg, pastFade),
                        dimmed = dimmed,
                    )
                }
                for (column in 0 until 7) {
                    val hidden = result.overflow[column]
                    if (hidden <= 0) continue
                    moreOut += MonthMore(
                        row, column,
                        measure(moreFormat.format(hidden), moreStyle),
                        rowTop + (MonthWeekLayout.BARS_TOP + result.visibleRows * (MonthWeekLayout.BAR_HEIGHT + MonthWeekLayout.BAR_GAP)) * density,
                    )
                }
            }
        }
        bars = barsOut
        more = moreOut
    }

    private fun measure(text: String, style: TextStyle): TextLayoutResult =
        textMeasurer.measure(text = text, style = style, softWrap = false, maxLines = 1, skipCache = true)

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
    ) = with(scope) {
        val cellW = geometry.cellWidth
        val rowH = geometry.rowHeight
        val header = geometry.headerHeight
        val kw = geometry.weekNumberWidth
        val line = max(1f, round(density))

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
                val tinted = isSelected && !isToday
                when {
                    isToday -> drawCircle(colors.accentFill, radius, center)
                    isSelected -> drawCircle(colors.dayCircle, radius, center)
                }
                val label = if (tinted) strongNumbers[day.dayOfMonth] else numbers[day.dayOfMonth]
                val ink = when {
                    isToday -> colors.onAccent
                    isSelected -> colors.dayInk
                    grid.isInMonth(day) -> colors.label
                    else -> colors.label3
                }
                drawText(label, ink, Offset(center.x - label.size.width / 2f, center.y - label.size.height / 2f))
            }
        }

        // Bars, then the dimming of the parts in other months, then "+N".
        for (bar in bars) {
            val look = if (EventSpan.isPast(bar.occurrence.time, now, zone)) bar.past else bar.normal
            drawPath(bar.shape, look.fill)
            clipRect(bar.left, bar.top, bar.right, bar.bottom) {
                if (bar.conflict) {
                    val icon = MonthMetrics.ICON_DP * density
                    translate(bar.left + MonthMetrics.BAR_PADDING_DP * density, bar.top + (bar.bottom - bar.top - icon) / 2f) {
                        with(warningIcon) { draw(Size(icon, icon), colorFilter = ColorFilter.tint(look.text)) }
                    }
                }
                drawText(bar.title, look.text, Offset(bar.textLeft, bar.top + (bar.bottom - bar.top - bar.title.size.height) / 2f))
            }
            for ((from, to) in bar.dimmed) {
                drawRect(colors.bg.copy(alpha = OTHER_MONTH_BAR_FADE), Offset(from, bar.top), Size(to - from, bar.bottom - bar.top))
            }
        }
        for (item in more) {
            val x = kw + (item.column + 0.5f) * cellW - item.layout.size.width / 2f
            drawText(item.layout, colors.label2, Offset(x, item.top + (MonthWeekLayout.BAR_HEIGHT * density - item.layout.size.height) / 2f))
        }
    }

    private companion object {
        /** Bars in the days of other months are shown at 50 % (DESIGN 5.5): half of the page colour is laid over them. */
        const val OTHER_MONTH_BAR_FADE = 0.5f
    }
}
