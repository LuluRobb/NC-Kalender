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
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.ui.calendar.week.EventTexts
import de.lulurobb.nckalender.ui.calendar.week.rememberEventTexts
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * One page of the month view (AN-04, GE-05 to GE-07, DESIGN 5.5), stateless: the weekday row, the week number column with
 * ES-03, 4 to 6 rows of day cells with the day number (today filled, the selected day in the tinted circle, other months
 * quiet), the bars of all events with "+N" for what does not fit, and the tint of the days that are dragged over. The grid
 * is drawn in one canvas ([MonthPainter]); the screen reader gets one node per day, per week number and per bar.
 *
 * The grid ends [bottomPadding] above the bottom of the page (the navigation bar); its rows share the height equally.
 * Attachment point for the gesture adapter: [pageModifier] is applied to the whole page and receives the geometry provider
 * of the page (the one the gesture machine uses). A tap by a screen reader on a day cell calls [onDayClick].
 *
 * @param data the bars and counts of the month, null while it loads (the empty grid shows then)
 * @param selected the selected day (GE-05), may lie in a neighbouring month
 * @param range the days dragged over by a long press (GE-07), first and last in order; read at draw time only
 * @param calendarNames names of the calendars, read to screen readers with each bar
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
) {
    val colors = NcTheme.colors
    val type = NcTheme.type
    val density = LocalDensity.current
    val grid = remember(month, weekStart) { MonthGrid.of(month, weekStart) }
    val today = remember(now, zone) { now.atZone(zone).toLocalDate() }
    val textMeasurer = rememberTextMeasurer(cacheSize = 64)
    val warning = painterResource(NcIcons.Warning)
    val weekdaysShort = stringArrayResource(R.array.calendar_weekdays_short).toList()
    val weekdayNames = remember(grid, weekdaysShort) { grid.weekdays.map { weekdaysShort[it.value - 1] } }
    val weekHeader = stringResource(R.string.calendar_month_week_header)
    val moreFormat = stringResource(R.string.calendar_month_more)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxSize().background(colors.bg)) {
            val widthPx = constraints.maxWidth.toFloat()
            val heightPx = constraints.maxHeight.toFloat()
            val bottomPx = with(density) { bottomPadding.toPx() }
            val geometry = remember(grid, widthPx, heightPx, bottomPx, density.density, showWeekNumbers) {
                MonthMetrics.geometry(grid, widthPx, heightPx, bottomPx, density.density, showWeekNumbers)
            }
            val provider: () -> MonthGeometry = remember(geometry) { { geometry } }
            val layouts = remember(data, geometry) { data?.rowLayouts(geometry.rowHeight / density.density) }
            val painter = remember(geometry, layouts, data, showWeekNumbers, weekHeader, weekdayNames, moreFormat, colors, textMeasurer, type, warning, density) {
                MonthPainter(
                    geometry = geometry,
                    density = density.density,
                    layouts = layouts,
                    occurrences = data?.occurrences.orEmpty(),
                    showWeekNumbers = showWeekNumbers,
                    weekHeader = weekHeader,
                    weekdayNames = weekdayNames,
                    moreFormat = moreFormat,
                    colors = colors,
                    textMeasurer = textMeasurer,
                    type = type,
                    warningIcon = warning,
                )
            }
            Box(Modifier.fillMaxSize().then(pageModifier(provider))) {
                Canvas(Modifier.fillMaxSize()) { painter.draw(this, colors, today, selected, range.value, now, zone) }
                MonthSemantics(painter, data, calendarNames, today, selected, now, zone, showWeekNumbers, onDayClick)
            }
        }
    }
}

/** A node of the screen reader tree: a rectangle in pixels with a description and an optional tap. */
internal class SemanticItem(val left: Int, val top: Int, val right: Int, val bottom: Int, val description: String, val onClick: (() -> Unit)? = null)

/** "Mittwoch, 9. Dezember, heute, ausgewählt, 3 Termine": the parts that exist, joined by commas. */
internal fun monthCellDescription(header: String, selectedText: String?, eventsText: String?): String =
    listOfNotNull(header, selectedText, eventsText).joinToString(", ")

/**
 * The nodes for the screen reader over the canvas: a day cell (tap selects, opens the day view or the form like a finger),
 * a week number and every bar with the description of the week views. They carry no pointer handling of their own.
 */
@Composable
private fun MonthSemantics(
    painter: MonthPainter,
    data: MonthData?,
    calendarNames: Map<CalendarId, String>,
    today: LocalDate,
    selected: LocalDate?,
    now: Instant,
    zone: ZoneId,
    showWeekNumbers: Boolean,
    onDayClick: (LocalDate, MonthGeometry) -> Unit,
) {
    val geometry = painter.geometry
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

    val cells = remember(geometry, counts, today, selected, weekdaysLong, months, header, headerToday, selectedText, weekNumberText, showWeekNumbers) {
        val items = ArrayList<SemanticItem>()
        val cellW = geometry.cellWidth
        val rowH = geometry.rowHeight
        for ((row, week) in geometry.grid.weeks.withIndex()) {
            val top = geometry.headerHeight + row * rowH
            if (showWeekNumbers) {
                items += SemanticItem(0, top.toInt(), geometry.weekNumberWidth.toInt(), (top + rowH).toInt(), weekNumberText.format(week.isoWeek))
            }
            for ((column, day) in week.days.withIndex()) {
                val left = geometry.weekNumberWidth + column * cellW
                val count = counts?.get(day) ?: 0
                val spoken = (if (day == today) headerToday else header).format(weekdaysLong[day.dayOfWeek.value - 1], day.dayOfMonth, months[day.monthValue - 1])
                val description = monthCellDescription(
                    spoken,
                    selectedText.takeIf { day == selected },
                    if (count > 0) resources.getQuantityString(R.plurals.calendar_cd_day_events, count, count) else null,
                )
                items += SemanticItem(left.toInt(), top.toInt(), (left + cellW).toInt(), (top + rowH).toInt(), description) { click(day, geometry) }
            }
        }
        items
    }
    val bars = remember(painter, calendarNames, now, zone, eventTexts) {
        painter.bars.map { bar ->
            val occurrence = bar.occurrence
            val past = EventSpan.isPast(occurrence.time, now, zone)
            val description = eventTexts.describe(
                occurrence.title, occurrence.time, occurrence.location, calendarNames[occurrence.calendarId],
                occurrence.readOnly, occurrence.hasConflict, past, zone,
            )
            SemanticItem(bar.left.toInt(), bar.top.toInt(), bar.right.toInt(), bar.bottom.toInt(), description)
        }
    }
    SemanticLayer(cells)
    SemanticLayer(bars)
}

/** Empty nodes at fixed pixel rectangles, each with its description (and tap). */
@Composable
private fun SemanticLayer(items: List<SemanticItem>) {
    Layout(
        content = {
            for (item in items) {
                Box(
                    Modifier.semantics {
                        contentDescription = item.description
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
