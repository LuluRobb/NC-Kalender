package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.calendar.CalendarPager
import de.lulurobb.nckalender.ui.calendar.CalendarModel
import de.lulurobb.nckalender.ui.calendar.CalendarRoute
import de.lulurobb.nckalender.ui.calendar.CalendarScreen
import de.lulurobb.nckalender.ui.calendar.PLUS_BUTTON_SPACE
import de.lulurobb.nckalender.ui.calendar.calendarTitleText
import de.lulurobb.nckalender.ui.calendar.week.SelectionLayer
import de.lulurobb.nckalender.ui.calendar.week.WeekPage
import de.lulurobb.nckalender.ui.calendar.week.rememberTimeAxisState
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcDimens
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import de.lulurobb.nckalender.viewlogic.gesture.ActiveSelection
import de.lulurobb.nckalender.viewlogic.gesture.EventSlot
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.LaneLayout
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.PeriodTitle
import de.lulurobb.nckalender.viewlogic.period.TodayState
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.rememberCoroutineScope

/**
 * The scenarios of the work week and the week (AP-19a, 9.10), all with the same fixed time: Wednesday 9 December 2026,
 * 10:20 in Europe/Berlin, so screenshots are reproducible. The data is invented. The ids are
 * `adb shell am start -n de.lulurobb.nckalender/.ui.gallery.GalleryActivity -e scenario <id>`.
 */
internal object WeekScenarios {

    val all: List<Scenario> = listOf(
        Scenario("week-work", "Arbeitswoche und Woche", "Arbeitswoche: normale Woche, Jetzt-Linie") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.normalWeek(MONDAY)))
        },
        Scenario("week-work-hint", "Arbeitswoche und Woche", "Arbeitswoche mit Sync-Hinweis: Konflikt") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.normalWeek(MONDAY), hint = SyncHint.Conflict))
        },
        Scenario("week-week-mon", "Arbeitswoche und Woche", "Woche, Beginn Montag, Wochenende getönt") {
            WeekScenario(WeekSpec(Period.Week(MONDAY), FakeWeek.normalWeek(MONDAY)))
        },
        Scenario("week-week-sun", "Arbeitswoche und Woche", "Woche, Beginn Sonntag") {
            WeekScenario(WeekSpec(Period.Week(MONDAY.minusDays(1)), FakeWeek.normalWeek(MONDAY)))
        },
        Scenario("week-allday", "Arbeitswoche und Woche", "Woche: Ganztags- und mehrtägige Balken in mehreren Reihen") {
            WeekScenario(WeekSpec(Period.Week(MONDAY), FakeWeek.allDayWeek(MONDAY)))
        },
        Scenario("week-work-allday", "Arbeitswoche und Woche", "Arbeitswoche: Balken laufen über den Rand hinaus") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.allDayWeek(MONDAY)))
        },
        Scenario("week-empty", "Arbeitswoche und Woche", "Woche ohne Termine") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), emptyList()))
        },
        Scenario("week-no-today", "Arbeitswoche und Woche", "Woche ohne heute (Heute hervorgehoben)") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY.plusWeeks(1)), FakeWeek.normalWeek(MONDAY.plusWeeks(1))))
        },
        Scenario("week-hour-small", "Arbeitswoche und Woche", "Stundenhöhe klein (22 dp)") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.normalWeek(MONDAY), hourHeightDp = 22f))
        },
        Scenario("week-hour-large", "Arbeitswoche und Woche", "Stundenhöhe groß (120 dp)") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.normalWeek(MONDAY), hourHeightDp = 120f))
        },
        Scenario("week-dense", "Arbeitswoche und Woche", "Woche mit sehr vielen Terminen (Leistung)") {
            WeekScenario(WeekSpec(Period.Week(MONDAY), FakeWeek.denseWeek(MONDAY)))
        },
 Scenario("week-draft-hint", "Arbeitswoche und Woche: Gesten", "Entwurf mit Hinweis \"Tippen zum Anlegen\"") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.normalWeek(MONDAY), selection = { FakeSelections.draft(it, hint = true) }))
        },
        Scenario("week-draft", "Arbeitswoche und Woche: Gesten", "Entwurf ohne Hinweis (Hinweis schon benutzt)") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.normalWeek(MONDAY), selection = { FakeSelections.draft(it, hint = false) }))
        },
        Scenario("week-draft-drag", "Arbeitswoche und Woche: Gesten", "Entwurf wird aufgezogen: Zeitpille am Ende") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.normalWeek(MONDAY), selection = { FakeSelections.draftDragging(it) }))
        },
        Scenario("week-select-event", "Arbeitswoche und Woche: Gesten", "Ausgewählter Termin mit Ziehpunkten") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.normalWeek(MONDAY), selection = { FakeSelections.event(it, "Kundentermin") }))
        },
        Scenario("week-select-narrow", "Arbeitswoche und Woche: Gesten", "Ausgewählter kurzer Termin (Ziehpunkte nach außen)") {
            WeekScenario(WeekSpec(Period.Week(MONDAY), FakeWeek.normalWeek(MONDAY), selection = { FakeSelections.event(it, "Rückruf") }))
        },
        Scenario("week-select-drag", "Arbeitswoche und Woche: Gesten", "Termin wird gezogen: volle Spaltenbreite, Zeitpille, Original blass") {
            WeekScenario(WeekSpec(Period.WorkWeek(MONDAY), FakeWeek.normalWeek(MONDAY), selection = { FakeSelections.eventDragging(it, "Projektbesprechung") }))
        },
        Scenario("week-select-bar", "Arbeitswoche und Woche: Gesten", "Ausgewählter Balken mit Ziehpunkten links und rechts") {
            WeekScenario(WeekSpec(Period.Week(MONDAY), FakeWeek.allDayWeek(MONDAY), selection = { FakeSelections.bar(it, "Messe in Beispielstadt") }))
        },
        Scenario("week-select-bar-drag", "Arbeitswoche und Woche: Gesten", "Balken wird verschoben (Tage ändern)") {
            WeekScenario(WeekSpec(Period.Week(MONDAY), FakeWeek.allDayWeek(MONDAY), selection = { FakeSelections.barDragging(it, "Messe in Beispielstadt") }))
        },
        Scenario("week-route", "Arbeitswoche und Woche", "Route mit Modell und FakeAppPlatform (Umschalter, Heute)") {
            WeekRouteScenario()
        },
    )

    private val MONDAY: LocalDate = LocalDate.of(2026, 12, 7)
}

/** What one scenario shows. [hourHeightDp] is the initial hour height (AN-08). */
internal class WeekSpec(
    val period: Period,
    val occurrences: List<Occurrence>,
    val hourHeightDp: Float = 60f,
    val hint: SyncHint? = null,
    /** A fixed draft, selection or drag state to draw (the machine is not attached), built from the layout. */
    val selection: ((WeekGridLayout) -> ActiveSelection?)? = null,
)

@Composable
private fun tabItems(): List<NavItem> = listOf(
    NavItem(NcIcons.Calendar, stringResource(R.string.nav_calendar)),
    NavItem(NcIcons.Search, stringResource(R.string.nav_search)),
    NavItem(NcIcons.Settings, stringResource(R.string.nav_settings)),
)

@Composable
private fun bottomBarHeight(): Dp {
    val insets = WindowInsets.navigationBars
    val inset = with(LocalDensity.current) { insets.getBottom(this).toDp() }
    return NcDimens.navBar + inset
}

/** The main view with a fixed clock: stateless screen, the layout computed here like the model does. */
@Composable
private fun WeekScenario(spec: WeekSpec) {
    val period = spec.period
    val days = period.days
    val minVisual = LaneLayout.minVisualMinutes(GridMetrics.fromDensity(1f).minBlockHeight, spec.hourHeightDp)
    val layout = remember(spec) { WeekGridLayout.build(days, spec.occurrences, FakeWeek.zone, minVisual) }
    val axis = rememberTimeAxisState(spec.hourHeightDp, FakeWeek.nowMinute)
    val today = FakeWeek.now.atZone(FakeWeek.zone).toLocalDate()
    val fixed = remember(layout, spec) { spec.selection?.invoke(layout) }
    val selectionState = remember(fixed) { mutableStateOf(fixed) }
    Box(Modifier.fillMaxSize()) {
        CalendarScreen(
            title = calendarTitleText(PeriodTitle.of(period, showWeekNumbers = true)),
            todayHighlighted = TodayState.of(period, today).highlighted,
            selectedView = if (period is Period.WorkWeek) 0 else 1,
            syncHint = spec.hint,
            onMenu = {},
            onToday = {},
            onSelectView = {},
            onSyncHint = {},
            onAdd = {},
            bottomBarHeight = bottomBarHeight(),
        ) {
            CalendarPager(period) {
                WeekPage(
                    layout, days, FakeWeek.now, FakeWeek.zone, axis,
                    bottomPadding = bottomBarHeight() + PLUS_BUTTON_SPACE,
                    ghost = (fixed as? ActiveSelection.Event)?.ref ?: (fixed as? ActiveSelection.Bar)?.ref,
                    selectionLayer = { geometry -> SelectionLayer(selectionState, geometry, CalendarPalette.colorAt(0), Modifier.fillMaxSize()) },
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) { NcNavigationBar(tabItems(), 0, {}) }
    }
}

/** The route with the real model on the fake platform and the fixed clock: switcher, "Heute", paging animation. */
@Composable
private fun WeekRouteScenario() {
    val scope = rememberCoroutineScope()
    val model = remember {
        val time = TimeSource(Clock.fixed(FakeWeek.now, FakeWeek.zone)) { FakeWeek.zone }
        val platform = FakeAppPlatform(time)
        platform.calendars.value = FakeData.calendarInfos
        platform.occurrenceList.value = FakeWeek.normalWeek(LocalDate.of(2026, 12, 7)) + FakeWeek.normalWeek(LocalDate.of(2026, 12, 14))
        CalendarModel(platform, scope, time, initialMode = CalendarMode.WorkWeek(LocalDate.of(2026, 12, 7)), computeDispatcher = Dispatchers.Default)
    }
    val probe = remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        CalendarRoute(
            model = model,
            syncHint = null,
            onMenu = {},
            onSyncHint = {},
            onAdd = { probe.value = "Plus-Button: ${it.start} bis ${it.end}" },
            onOpenDetail = { probe.value = "Detail: Termin ${it.objectId.value}" },
            onOpenNewForm = { start, end, allDay -> probe.value = "Formular: $start bis $end" + if (allDay) " (ganztägig)" else "" },
            bottomBarHeight = bottomBarHeight(),
        )
        Box(Modifier.align(Alignment.BottomCenter)) { NcNavigationBar(tabItems(), 0, {}) }
        ProbeBanner(probe.value, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = bottomBarHeight() + 16.dp))
    }
}

/** Fixed selections for the gesture scenarios, built from the layout of the scenario (the machine is not attached there). */
internal object FakeSelections {
    private val WED: LocalDate = LocalDate.of(2026, 12, 9)

    fun draft(layout: WeekGridLayout, hint: Boolean): ActiveSelection =
        ActiveSelection.Draft(WED, layout.days.indexOf(WED), 14 * 60, 15 * 60, showHint = hint, dragging = false, edgeMinute = null)

    fun draftDragging(layout: WeekGridLayout): ActiveSelection =
        ActiveSelection.Draft(WED, layout.days.indexOf(WED), 14 * 60, 15 * 60 + 45, showHint = true, dragging = true, edgeMinute = 15 * 60 + 45)

    private fun gridEvent(layout: WeekGridLayout, title: String) = layout.events.first { it.occurrence.title == title }

    fun event(layout: WeekGridLayout, title: String): ActiveSelection {
        val e = gridEvent(layout, title)
        val p = e.placement
        val day = layout.days[e.column]
        val slot = EventSlot(day, e.column, p.startMinute, p.endMinute, p.lane, p.laneCount)
        return ActiveSelection.Event(e.occurrence, slot, day, e.column, p.startMinute, p.endMinute, p.lane, p.laneCount, dragging = false, edgeMinute = null)
    }

    /** The event dragged to Thursday 15:15 to 16:45 (full column width while dragging). */
    fun eventDragging(layout: WeekGridLayout, title: String): ActiveSelection {
        val e = gridEvent(layout, title)
        val p = e.placement
        val original = EventSlot(layout.days[e.column], e.column, p.startMinute, p.endMinute, p.lane, p.laneCount)
        val day = layout.days[3]
        return ActiveSelection.Event(e.occurrence, original, day, 3, 15 * 60 + 15, 16 * 60 + 45, 0, 1, dragging = true, edgeMinute = 15 * 60 + 15)
    }

    fun bar(layout: WeekGridLayout, title: String): ActiveSelection {
        val b = layout.bars.first { it.occurrence.title == title }
        val span = EventSpan.of(b.occurrence.time, FakeWeek.zone)
        return ActiveSelection.Bar(
            occurrence = b.occurrence,
            originalFirstDay = span.firstDay, originalLastDay = span.lastDay, firstDay = span.firstDay, lastDay = span.lastDay,
            firstColumn = b.placement.firstColumn, lastColumn = b.placement.lastColumn, row = b.placement.row,
            columnCount = layout.days.size, minSpanDays = 1, dragging = false,
        )
    }

    /** The bar moved by two days to the right. */
    fun barDragging(layout: WeekGridLayout, title: String): ActiveSelection {
        val b = layout.bars.first { it.occurrence.title == title }
        val span = EventSpan.of(b.occurrence.time, FakeWeek.zone)
        return ActiveSelection.Bar(
            occurrence = b.occurrence,
            originalFirstDay = span.firstDay, originalLastDay = span.lastDay,
            firstDay = span.firstDay.plusDays(2), lastDay = span.lastDay.plusDays(2),
            firstColumn = b.placement.firstColumn + 2, lastColumn = b.placement.lastColumn + 2, row = b.placement.row,
            columnCount = layout.days.size, minSpanDays = 1, dragging = true,
        )
    }
}

/** Invented events of the week scenarios. Everything is relative to a Monday, in the zone of [zone]. */
internal object FakeWeek {
    val zone: ZoneId = ZoneId.of("Europe/Berlin")

    /** Wednesday 9 December 2026, 10:20. */
    val now: Instant = ZonedDateTime.of(LocalDateTime.of(2026, 12, 9, 10, 20), zone).toInstant()
    val nowMinute: Int = 10 * 60 + 20

    private var nextId = 1L

    private fun color(index: Int): Int = CalendarPalette.colorAt(index)

    private fun timed(
        monday: LocalDate,
        dayOffset: Long,
        from: String,
        to: String,
        title: String,
        colorIndex: Int,
        location: String? = null,
        readOnly: Boolean = false,
        conflict: Boolean = false,
        endNextDay: Boolean = false,
    ): Occurrence {
        val day = monday.plusDays(dayOffset)
        val start = ZonedDateTime.of(day, LocalTime.parse(from), zone).toInstant()
        val endDay = if (endNextDay) day.plusDays(1) else day
        val end = ZonedDateTime.of(endDay, LocalTime.parse(to), zone).toInstant()
        return Occurrence(
            ref = OccurrenceRef(ObjectId(nextId++), ""),
            calendarId = CalendarId(colorIndex + 1L),
            title = title,
            location = location,
            time = EventTime.Timed(start, end, zone.id),
            color = color(colorIndex),
            isRecurring = false,
            readOnly = readOnly,
            hasConflict = conflict,
        )
    }

    private fun allDay(monday: LocalDate, fromOffset: Long, toOffset: Long, title: String, colorIndex: Int, readOnly: Boolean = false) =
        Occurrence(
            ref = OccurrenceRef(ObjectId(nextId++), ""),
            calendarId = CalendarId(colorIndex + 1L),
            title = title,
            location = null,
            time = EventTime.AllDay(monday.plusDays(fromOffset), monday.plusDays(toOffset)),
            color = color(colorIndex),
            isRecurring = false,
            readOnly = readOnly,
            hasConflict = false,
        )

    /**
     * A normal week: two and three events next to each other, short events, a long title, read-only events, a conflict,
     * events before and after "now" on Wednesday (10:20), an event that runs to midnight, a few all-day bars.
     */
    fun normalWeek(monday: LocalDate): List<Occurrence> {
        nextId = monday.toEpochDay() * 100
        return listOf(
            allDay(monday, 0, 0, "Geburtstag Clara Test", 4),
            allDay(monday, 1, 1, "Papiertonne rausstellen", 7),
            allDay(monday, 4, 6, "Wanderwochenende", 1),
            // Monday: two lanes, a past event
            timed(monday, 0, "09:00", "09:45", "Teamrunde", 1),
            timed(monday, 0, "10:30", "12:00", "Steuerberater", 0, location = "Musterstraße 12"),
            timed(monday, 0, "11:00", "13:00", "Angebot schreiben", 5),
            timed(monday, 0, "14:00", "15:00", "Zahnarzt", 2),
            // Tuesday: long title, short event, two lanes
            timed(monday, 1, "10:00", "12:30", "Projektbesprechung mit dem Kunden zur Planung der Einführung im Frühjahr", 0, location = "Besprechungsraum 2"),
            timed(monday, 1, "10:00", "10:15", "Rückruf", 2),
            timed(monday, 1, "12:00", "13:00", "Mittagessen mit Anna Muster", 4),
            timed(monday, 1, "16:00", "17:30", "Fortbildung", 3, readOnly = true),
            // Wednesday (today, 10:20): past, running, three lanes, conflict, read-only
            timed(monday, 2, "08:00", "08:30", "Bahnfahrt nach Beispielstadt", 6),
            timed(monday, 2, "09:30", "10:00", "Team-Stand-up", 1),
            timed(monday, 2, "10:00", "11:30", "Projektbesprechung", 0),
            timed(monday, 2, "10:30", "12:00", "Kundentermin", 5, location = "Büro Beispielstadt", conflict = true),
            timed(monday, 2, "10:45", "11:15", "Einkaufen", 2),
            timed(monday, 2, "12:00", "13:00", "Zahnarzt Dr. Beispiel", 3, readOnly = true),
            timed(monday, 2, "18:30", "19:30", "Yoga", 1),
            // Thursday: two lanes in the evening, a short event
            timed(monday, 3, "11:00", "11:20", "Telefonat Ben Beispiel", 4),
            timed(monday, 3, "18:30", "20:00", "Chorprobe", 5),
            timed(monday, 3, "19:00", "21:00", "Elternabend", 3),
            // Friday: to midnight
            timed(monday, 4, "15:00", "16:00", "Wochenplanung", 7),
            timed(monday, 4, "22:30", "00:00", "Geburtstagsfeier", 4, endNextDay = true),
            // Weekend (only the week view shows it)
            timed(monday, 5, "10:00", "14:00", "Fußballturnier", 2, readOnly = true),
            timed(monday, 5, "11:00", "12:30", "Brunch bei Familie", 1),
            timed(monday, 6, "15:00", "16:30", "Spaziergang am See", 0),
            // Sunday before the Monday (week start Sunday)
            timed(monday, -1, "16:00", "18:00", "Adventsfeier", 4),
        )
    }

    /** Several all-day and multi-day bars that need several rows, some of them cut by the visible days. */
    fun allDayWeek(monday: LocalDate): List<Occurrence> {
        nextId = monday.toEpochDay() * 100 + 50
        return listOf(
            allDay(monday, -3, 1, "Winterferien", 7, readOnly = true),
            allDay(monday, 0, 0, "Geburtstag Clara Test", 4),
            allDay(monday, 0, 2, "Projektwoche Beispiel", 0),
            allDay(monday, 1, 1, "Papiertonne rausstellen", 7),
            allDay(monday, 2, 3, "Messe in Beispielstadt", 2),
            allDay(monday, 3, 9, "Urlaub", 1),
            allDay(monday, 4, 4, "Steuererklärung abgeben", 5),
            timed(monday, 4, "22:00", "02:00", "Nachtwanderung", 3, endNextDay = true),
            timed(monday, 1, "09:00", "10:00", "Teamrunde", 1),
            timed(monday, 3, "14:00", "15:30", "Zahnarzt", 2),
        )
    }

    /** About 200 events in a week, for the scrolling check of the drawing. */
    fun denseWeek(monday: LocalDate): List<Occurrence> {
        nextId = monday.toEpochDay() * 100 + 70
        val list = ArrayList<Occurrence>()
        for (day in 0L..6L) {
            for (slot in 0 until 14) {
                val hour = 6 + slot
                val a = "%02d:00".format(hour)
                list += timed(monday, day, a, "%02d:45".format(hour), "Termin ${day + 1}.${slot + 1}", ((day + slot) % 8).toInt(), readOnly = slot % 5 == 0)
                if (slot % 2 == 0) list += timed(monday, day, "%02d:15".format(hour), "%02d:30".format(hour), "Kurz ${slot + 1}", ((day + slot + 3) % 8).toInt())
                if (slot % 3 == 0) list += timed(monday, day, "%02d:30".format(hour), "%02d:30".format(hour + 1), "Lang ${slot + 1}", ((day + slot + 5) % 8).toInt())
            }
        }
        return list
    }
}
