package de.lulurobb.nckalender.ui.calendar.month

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.ui.calendar.formatDe
import de.lulurobb.nckalender.ui.calendar.week.EventTexts
import de.lulurobb.nckalender.ui.calendar.week.rememberEventTexts
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** The labels that all month pages share: pass one to every page, so the numbers are measured once (m10). */
@Composable
internal fun rememberMonthLabels(): MonthLabels {
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val type = NcTheme.type
    val density = LocalDensity.current.density
    return remember(measurer, type, density) { MonthLabels(measurer, type, density) }
}

/**
 * One page of the month view (AN-04, GE-05 to GE-07, DESIGN 5.5), stateless: the weekday row, the week number column with
 * ES-03, 4 to 6 rows of day cells with the day number (today filled, the selected day in the tinted circle, other months
 * quiet), the bars of all events with "+N" for what does not fit, and the tint of the days that are dragged over. The grid
 * is drawn in one canvas ([MonthPainter]); the bars are built on a background thread and appear when they are ready. The
 * screen reader gets one node per day, per week number and per bar, week by week.
 *
 * The grid ends [bottomPadding] above the bottom of the page (the navigation bar); its rows share the height equally. A row
 * lower than 46 dp (landscape) shows no bars, only "+N" with the number of all events of the day.
 * Attachment point for the gesture adapter: [pageModifier] is applied to the whole page and receives the geometry provider
 * of the page (the one the gesture machine uses). A tap by a screen reader on a day cell calls [onDayClick].
 *
 * @param data the bars and counts of the month, null while it loads (the empty grid shows then)
 * @param selected the selected day (GE-05), may lie in a neighbouring month
 * @param range the days dragged over by a long press (GE-07), first and last in order; read at draw time only
 * @param calendarNames names of the calendars, read to screen readers with each bar
 * @param labels the day numbers and weekday names, shared by the pages
 */
@Composable
fun MonthPage(
    month: YearMonth,
    weekStart: WeekStart,
    showWeekNumbers: Boolean,
    data: MonthData?,
    now: Instant,
    zone: ZoneId,
    selected: LocalDate?,
    range: State<Pair<LocalDate, LocalDate>?>,
    calendarNames: Map<CalendarId, String>,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
    onDayClick: (LocalDate, MonthGeometry) -> Unit = { _, _ -> },
    pageModifier: @Composable (geometry: () -> MonthGeometry) -> Modifier = { Modifier },
) = MonthPageContent(
    month, weekStart, showWeekNumbers, data, now, zone, selected, range, calendarNames, bottomPadding, rememberMonthLabels(),
    modifier, onDayClick, pageModifier,
)

/** [MonthPage] with the labels of the caller (the route shares them between the pages). */
@Composable
internal fun MonthPageContent(
    month: YearMonth,
    weekStart: WeekStart,
    showWeekNumbers: Boolean,
    data: MonthData?,
    now: Instant,
    zone: ZoneId,
    selected: LocalDate?,
    range: State<Pair<LocalDate, LocalDate>?>,
    calendarNames: Map<CalendarId, String>,
    bottomPadding: Dp,
    labels: MonthLabels,
    modifier: Modifier = Modifier,
    onDayClick: (LocalDate, MonthGeometry) -> Unit = { _, _ -> },
    pageModifier: @Composable (geometry: () -> MonthGeometry) -> Modifier = { Modifier },
) {
    val colors = NcTheme.colors
    val type = NcTheme.type
    val density = LocalDensity.current
    val grid = remember(month, weekStart) { MonthGrid.of(month, weekStart) }
    val today = remember(now, zone) { now.atZone(zone).toLocalDate() }
    val warning = painterResource(NcIcons.Warning)
    val weekdaysShort = stringArrayResource(R.array.calendar_weekdays_short).toList()
    val weekdayNames = remember(grid, weekdaysShort) { grid.weekdays.map { weekdaysShort[it.value - 1] } }
    val weekHeader = stringResource(R.string.calendar_month_week_header)
    val moreFormat = stringResource(R.string.calendar_month_more)
    // A measurer of its own for the background thread: the shared one belongs to the main thread.
    val resolver = LocalFontFamilyResolver.current
    val backgroundMeasurer: TextMeasurer = remember(resolver, density) { TextMeasurer(resolver, density, LayoutDirection.Ltr) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxSize().background(colors.bg)) {
            val widthPx = constraints.maxWidth.toFloat()
            val heightPx = constraints.maxHeight.toFloat()
            val bottomPx = with(density) { bottomPadding.toPx() }
            val geometry = remember(grid, widthPx, heightPx, bottomPx, density.density, showWeekNumbers) {
                MonthMetrics.geometry(grid, widthPx, heightPx, bottomPx, density.density, showWeekNumbers)
            }
            val provider: () -> MonthGeometry = remember(geometry) { { geometry } }
            val compact = MonthMetrics.isCompact(geometry, density.density)
            val layouts = remember(data, geometry) { data?.rowLayouts(geometry.rowHeight / density.density) }
            val painter = remember(geometry, labels, showWeekNumbers, weekHeader, weekdayNames, warning, density) {
                MonthPainter(geometry, density.density, labels, showWeekNumbers, weekHeader, weekdayNames, warning)
            }
            val bars by produceState(MonthBars.EMPTY, geometry, layouts, data, moreFormat, colors, compact, backgroundMeasurer, type) {
                val result = if (layouts == null || data == null) {
                    MonthBars.EMPTY
                } else {
                    withContext(Dispatchers.Default) {
                        MonthBarsBuilder.build(geometry, density.density, layouts, data.occurrences, moreFormat, colors, compact, backgroundMeasurer, type)
                    }
                }
                value = result
            }
            Box(Modifier.fillMaxSize().then(pageModifier(provider))) {
                Canvas(Modifier.fillMaxSize()) { painter.draw(this, colors, today, selected, range.value, now, zone, bars) }
                MonthSemantics(geometry, bars, data, calendarNames, today, selected, now, zone, showWeekNumbers, onDayClick)
            }
        }
    }
}

/** A node of the screen reader tree: a rectangle in pixels with a description, an optional tap and its place in the reading order. */
internal class SemanticItem(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val description: String,
    val order: Float,
    val onClick: (() -> Unit)? = null,
)

/** "Heute, Mittwoch, 9. Dezember, ausgewählt, 3 Termine": the parts that exist, joined by commas ([header] already says "Heute" for today). */
internal fun monthCellDescription(header: String, selectedText: String?, eventsText: String?): String =
    listOfNotNull(header, selectedText, eventsText).joinToString(", ")

/**
 * The nodes for the screen reader over the canvas, week by week (m12): in each week the week number, the seven day cells
 * (a tap selects, opens the day view or the form like a finger), then the bars of the week with the description of the week
 * views. Bars carry no action: a single event of the month cannot be tapped (GE-05). The nodes carry no pointer handling.
 */
@Composable
private fun MonthSemantics(
    geometry: MonthGeometry,
    bars: MonthBars,
    data: MonthData?,
    calendarNames: Map<CalendarId, String>,
    today: LocalDate,
    selected: LocalDate?,
    now: Instant,
    zone: ZoneId,
    showWeekNumbers: Boolean,
    onDayClick: (LocalDate, MonthGeometry) -> Unit,
) {
    val resources = LocalContext.current.resources
    val weekdaysLong = stringArrayResource(R.array.calendar_weekdays_long).toList()
    val months = stringArrayResource(R.array.calendar_months_long).toList()
    val header = stringResource(R.string.calendar_cd_day_header)
    val headerToday = stringResource(R.string.calendar_cd_day_today)
    val selectedText = stringResource(R.string.calendar_cd_selected)
    val weekNumberText = stringResource(R.string.calendar_cd_week_number)
    val eventTexts: EventTexts = rememberEventTexts()
    val click by rememberUpdatedState(onDayClick)
    val counts = data?.eventCounts

    val cellRows = remember(geometry, counts, today, selected, weekdaysLong, months, header, headerToday, selectedText, weekNumberText, showWeekNumbers) {
        val cellW = geometry.cellWidth
        val rowH = geometry.rowHeight
        geometry.grid.weeks.mapIndexed { row, week ->
            val items = ArrayList<SemanticItem>()
            val top = geometry.headerHeight + row * rowH
            if (showWeekNumbers) {
                items += SemanticItem(0, top.toInt(), geometry.weekNumberWidth.toInt(), (top + rowH).toInt(), weekNumberText.formatDe(week.isoWeek), order = 0f)
            }
            for ((column, day) in week.days.withIndex()) {
                val left = geometry.weekNumberWidth + column * cellW
                val count = counts?.get(day) ?: 0
                val spoken = (if (day == today) headerToday else header).formatDe(weekdaysLong[day.dayOfWeek.value - 1], day.dayOfMonth, months[day.monthValue - 1])
                val description = monthCellDescription(
                    spoken,
                    selectedText.takeIf { day == selected },
                    if (count > 0) resources.getQuantityString(R.plurals.calendar_cd_day_events, count, count) else null,
                )
                items += SemanticItem(left.toInt(), top.toInt(), (left + cellW).toInt(), (top + rowH).toInt(), description, order = 1f + column) { click(day, geometry) }
            }
            items
        }
    }
    val barRows = remember(bars, calendarNames, now, zone, eventTexts, geometry) {
        val rows = List(geometry.grid.rows) { ArrayList<SemanticItem>() }
        for ((index, bar) in bars.bars.withIndex()) {
            val occurrence = bar.occurrence
            val past = EventSpan.isPast(occurrence.time, now, zone)
            val description = eventTexts.describe(
                occurrence.title, occurrence.time, occurrence.location, calendarNames[occurrence.calendarId],
                occurrence.readOnly, occurrence.hasConflict, past, zone,
            )
            val rect = bar.rect
            rows[bar.row] += SemanticItem(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt(), description, order = 8f + index)
        }
        rows
    }
    for (row in cellRows.indices) {
        Box(Modifier.fillMaxSize().semantics { isTraversalGroup = true; traversalIndex = row.toFloat() }) {
            SemanticLayer(cellRows[row] + barRows[row])
        }
    }
}

/** Empty nodes at fixed pixel rectangles, each with its description (and tap) and its place in the reading order. */
@Composable
private fun SemanticLayer(items: List<SemanticItem>) {
    Layout(
        content = {
            for (item in items) {
                Box(
                    Modifier.semantics {
                        contentDescription = item.description
                        traversalIndex = item.order
                        item.onClick?.let { action ->
                            role = Role.Button
                            onClick {
                                action()
                                true
                            }
                        }
                    },
                )
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val placeables = measurables.mapIndexed { index, measurable ->
            val item = items[index]
            measurable.measure(Constraints.fixed((item.right - item.left).coerceAtLeast(0), (item.bottom - item.top).coerceAtLeast(0)))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable -> placeable.place(items[index].left, items[index].top) }
        }
    }
}
