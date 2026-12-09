package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.calendar.CalendarModel
import de.lulurobb.nckalender.ui.calendar.CalendarPager
import de.lulurobb.nckalender.ui.calendar.CalendarRoute
import de.lulurobb.nckalender.ui.calendar.CalendarScreen
import de.lulurobb.nckalender.ui.calendar.PLUS_BUTTON_SPACE
import de.lulurobb.nckalender.ui.calendar.calendarTitleText
import de.lulurobb.nckalender.ui.calendar.day.DayPage
import de.lulurobb.nckalender.ui.calendar.month.MonthData
import de.lulurobb.nckalender.ui.calendar.month.MonthPage
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcDimens
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.PeriodTitle
import de.lulurobb.nckalender.viewlogic.period.TodayState
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers

/**
 * The scenarios of the month and the day view (AP-20, 9.10), with the same fixed time as the week scenarios: Wednesday
 * 9 December 2026, 10:20 in Europe/Berlin. The data is invented. The ids are
 * `adb shell am start -n de.lulurobb.nckalender/.ui.gallery.GalleryActivity -e scenario <id>`.
 */
internal object MonthDayScenarios {

    private val DEC = YearMonth.of(2026, 12)
    private val WED = LocalDate.of(2026, 12, 9)

    val all: List<Scenario> = listOf(
        Scenario("month-mixed", "Monat", "Monat: gemischte Termine, mehrtägige Balken, +N, andere Monate blass") {
            MonthScenario(MonthSpec(DEC, FakeMonth.december()))
        },
        Scenario("month-no-kw", "Monat", "Monat ohne Wochennummern") {
            MonthScenario(MonthSpec(DEC, FakeMonth.december(), showWeekNumbers = false))
        },
        Scenario("month-sun", "Monat", "Monat, Woche beginnt am Sonntag") {
            MonthScenario(MonthSpec(DEC, FakeMonth.december(), weekStart = WeekStart.SUNDAY))
        },
        Scenario("month-selected", "Monat", "Monat: ausgewählter Tag (nicht heute)") {
            MonthScenario(MonthSpec(DEC, FakeMonth.december(), selected = LocalDate.of(2026, 12, 15)))
        },
        Scenario("month-today-selected", "Monat", "Monat: heute ausgewählt (bleibt gefüllt)") {
            MonthScenario(MonthSpec(DEC, FakeMonth.december(), selected = WED))
        },
        Scenario("month-range", "Monat", "Monat: Tage werden mit langem Drücken überzogen (feste Auswahl)") {
            MonthScenario(MonthSpec(DEC, FakeMonth.december(), selected = LocalDate.of(2026, 12, 15), range = LocalDate.of(2026, 12, 10) to LocalDate.of(2026, 12, 15)))
        },
        Scenario("month-six-rows", "Monat", "Monat mit sechs Zeilen (August 2026), ohne heute") {
            MonthScenario(MonthSpec(YearMonth.of(2026, 8), FakeMonth.august()))
        },
        Scenario("month-empty", "Monat", "Monat ohne Termine") {
            MonthScenario(MonthSpec(DEC, emptyList()))
        },
        Scenario("month-route", "Monat", "Route mit Modell und FakeAppPlatform (Umschalter, Tippen, Blättern, Tagesansicht)") {
            MonthRouteScenario()
        },
        Scenario("day-today", "Tagesansicht", "Heute mit Jetzt-Markierung, ganztägige und Termine mit Uhrzeit") {
            DayScenario(WED, FakeMonth.december())
        },
        Scenario("day-past", "Tagesansicht", "Vergangener Tag: alles abgeschwächt") {
            DayScenario(LocalDate.of(2026, 12, 8), FakeMonth.december())
        },
        Scenario("day-empty", "Tagesansicht", "Leerer Tag") {
            DayScenario(LocalDate.of(2026, 12, 20), FakeMonth.december())
        },
        Scenario("day-multi-end", "Tagesansicht", "Mehrtägige Termine mit Uhrzeit: letzter Tag (Ende) und Tag dazwischen") {
            DayScenario(LocalDate.of(2026, 12, 12), FakeMonth.december())
        },
        Scenario("day-multi-start", "Tagesansicht", "Mehrtägige Termine mit Uhrzeit: erster Tag (Beginn)") {
            DayScenario(LocalDate.of(2026, 12, 11), FakeMonth.december())
        },
        Scenario("day-long", "Tagesansicht", "Lange Liste, lange Titel, Konflikt (scrollen)") {
            DayScenario(LocalDate.of(2026, 12, 15), FakeMonth.december())
        },
        Scenario("day-today-late", "Tagesansicht", "Heute: Jetzt-Markierung unter dem sichtbaren Bereich (Liste springt hin)") {
            DayScenario(WED, FakeMonth.december() + FakeMonth.lateToday())
        },
    )
}

/** What one month scenario shows. [range] is a fixed drag state, [selected] the selected day. */
internal class MonthSpec(
    val month: YearMonth,
    val occurrences: List<Occurrence>,
    val showWeekNumbers: Boolean = true,
    val weekStart: WeekStart = WeekStart.MONDAY,
    val selected: LocalDate? = null,
    val range: Pair<LocalDate, LocalDate>? = null,
)

@Composable
private fun tabItems(): List<NavItem> = listOf(
    NavItem(NcIcons.Calendar, stringResource(R.string.nav_calendar)),
    NavItem(NcIcons.Search, stringResource(R.string.nav_search)),
    NavItem(NcIcons.Settings, stringResource(R.string.nav_settings)),
)

@Composable
private fun bottomBarHeight(): Dp {
    val inset = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
    return NcDimens.navBar + inset
}

/** The month with the stateless screen and a fixed clock; no gestures are attached (the route scenario has them). */
@Composable
private fun MonthScenario(spec: MonthSpec) {
    val period = Period.Month(spec.month)
    val data = remember(spec) { MonthData.build(spec.month, spec.weekStart, spec.occurrences, FakeWeek.zone) }
    val today = FakeWeek.now.atZone(FakeWeek.zone).toLocalDate()
    val range = remember(spec) { mutableStateOf(spec.range) }
    Box(Modifier.fillMaxSize()) {
        CalendarScreen(
            title = calendarTitleText(PeriodTitle.of(period, showWeekNumbers = true)),
            todayHighlighted = TodayState.of(period, today).highlighted,
            selectedView = 2,
            syncHint = null,
            onMenu = {},
            onToday = {},
            onSelectView = {},
            onSyncHint = {},
            onAdd = {},
            bottomBarHeight = bottomBarHeight(),
        ) {
            CalendarPager(period) {
                MonthPage(
                    month = spec.month,
                    weekStart = spec.weekStart,
                    showWeekNumbers = spec.showWeekNumbers,
                    data = data,
                    now = FakeWeek.now,
                    zone = FakeWeek.zone,
                    selected = spec.selected,
                    range = range,
                    calendarNames = emptyMap(),
                    bottomPadding = bottomBarHeight(),
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) { NcNavigationBar(tabItems(), 0, {}) }
    }
}

/** The day view: no switcher segment is selected, the title is the month of the day. */
@Composable
private fun DayScenario(day: LocalDate, occurrences: List<Occurrence>) {
    val period = Period.Day(day)
    val today = FakeWeek.now.atZone(FakeWeek.zone).toLocalDate()
    Box(Modifier.fillMaxSize()) {
        CalendarScreen(
            title = calendarTitleText(PeriodTitle.of(period, showWeekNumbers = true)),
            todayHighlighted = TodayState.of(period, today).highlighted,
            selectedView = null,
            syncHint = null,
            onMenu = {},
            onToday = {},
            onSelectView = {},
            onSyncHint = {},
            onAdd = {},
            bottomBarHeight = bottomBarHeight(),
        ) {
            CalendarPager(period) {
                DayPage(
                    day = day,
                    occurrences = occurrences,
                    now = FakeWeek.now,
                    zone = FakeWeek.zone,
                    calendarNames = emptyMap(),
                    bottomPadding = bottomBarHeight() + PLUS_BUTTON_SPACE,
                    onBack = {},
                    onOpenDetail = {},
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) { NcNavigationBar(tabItems(), 0, {}) }
    }
}

/** The route with the real model on the fake platform in the month: switcher, tapping days, paging, the day view. */
@Composable
private fun MonthRouteScenario() {
    val scope = rememberCoroutineScope()
    val model = remember {
        val time = TimeSource(Clock.fixed(FakeWeek.now, FakeWeek.zone)) { FakeWeek.zone }
        val platform = FakeAppPlatform(time)
        platform.calendars.value = FakeData.calendarInfos
        platform.occurrenceList.value = FakeMonth.december() + FakeMonth.august() + FakeMonth.november() + FakeMonth.january()
        CalendarModel(platform, scope, time, initialMode = CalendarMode.Month(YearMonth.of(2026, 12), null), computeDispatcher = Dispatchers.Default)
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

/**
 * What the route asked the app to do (open the form, the detail view): the gallery has no screens behind the route, so the
 * request is shown in a banner, to see that a tap on a draft or a day opens the form and does not just drop the draft.
 */
@Composable
internal fun ProbeBanner(message: String?, modifier: Modifier = Modifier) {
    if (message == null) return
    Text(
        message,
        style = NcTheme.type.bodySmall,
        color = NcTheme.colors.onInverse,
        modifier = modifier
            .widthIn(max = 260.dp)
            .background(NcTheme.colors.inverse, NcShapes.chip)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** Invented events of the month and day scenarios, in the zone of [FakeWeek]. */
internal object FakeMonth {
    private val zone = FakeWeek.zone
    private var nextId = 90_000L

    private fun color(index: Int): Int = CalendarPalette.colorAt(index)

    private fun date(day: Int, month: Int = 12, year: Int = 2026): LocalDate = LocalDate.of(year, month, day)

    private fun timed(
        day: LocalDate,
        from: String,
        to: String,
        title: String,
        colorIndex: Int,
        location: String? = null,
        readOnly: Boolean = false,
        conflict: Boolean = false,
        endDay: LocalDate = day,
    ): Occurrence = Occurrence(
        ref = OccurrenceRef(ObjectId(nextId++), ""),
        calendarId = CalendarId(colorIndex + 1L),
        title = title,
        location = location,
        time = EventTime.Timed(
            ZonedDateTime.of(day, LocalTime.parse(from), zone).toInstant(),
            ZonedDateTime.of(endDay, LocalTime.parse(to), zone).toInstant(),
            zone.id,
        ),
        color = color(colorIndex),
        isRecurring = false,
        readOnly = readOnly,
        hasConflict = conflict,
    )

    private fun allDay(from: LocalDate, to: LocalDate, title: String, colorIndex: Int, location: String? = null): Occurrence = Occurrence(
        ref = OccurrenceRef(ObjectId(nextId++), ""),
        calendarId = CalendarId(colorIndex + 1L),
        title = title,
        location = location,
        time = EventTime.AllDay(from, to),
        color = color(colorIndex),
        isRecurring = false,
        readOnly = false,
        hasConflict = false,
    )

    /**
     * December 2026 and the days of the neighbouring months that its grid shows: single and multi-day bars over week
     * borders, a day with so many events that "+N" appears (Wednesday 9th), read-only and conflict, a day with long titles
     * (15th), events in the other months.
     */
    fun december(): List<Occurrence> {
        nextId = 90_000L
        val list = ArrayList<Occurrence>()
        list += timed(date(30, 11), "10:00", "12:00", "Team-Workshop", 1)
        list += allDay(date(1), date(1), "Papiertonne rausstellen", 7)
        list += allDay(date(2), date(4), "Konferenz in Hamburg", 4)
        list += timed(date(3), "19:00", "21:00", "Elternabend", 3)
        list += timed(date(8), "09:00", "09:45", "Teamrunde", 1)
        list += timed(date(8), "14:00", "15:00", "Zahnarzt", 2)
        list += allDay(date(7), date(11), "Projektwoche", 0)
        list += allDay(date(9), date(9), "Geburtstag Clara Test", 4)
        list += timed(date(9), "08:00", "08:30", "Bahnfahrt nach Beispielstadt", 6)
        list += timed(date(9), "09:30", "10:00", "Team-Stand-up", 1)
        list += timed(date(9), "10:00", "11:30", "Projektbesprechung", 0, location = "Besprechungsraum 2")
        list += timed(date(9), "10:30", "12:00", "Kundentermin", 5, location = "Büro Beispielstadt", conflict = true)
        list += timed(date(9), "12:00", "13:00", "Zahnarzt Dr. Beispiel", 3, readOnly = true)
        list += timed(date(9), "18:30", "19:30", "Yoga", 1, location = "Studio Lotus")
        list += timed(date(10), "11:00", "11:20", "Telefonat Ben Beispiel", 4)
        list += timed(date(10), "18:30", "20:00", "Chorprobe", 5)
        list += allDay(date(11), date(13), "Wanderwochenende", 1, location = "Harzer Hexenstieg")
        list += timed(date(11), "22:00", "02:00", "Nachtwanderung", 3, endDay = date(12))
        list += timed(date(11), "16:00", "12:00", "Hüttenwochenende", 2, location = "Wurmberg", endDay = date(13))
        list += timed(date(12), "10:00", "15:00", "Fußballturnier Jugend", 2, location = "Sportplatz Am Anger", readOnly = true)
        list += timed(date(12), "11:00", "12:30", "Brunch bei Familie", 1)
        list += timed(date(14), "10:00", "11:00", "Wochenplanung", 7)
        list += allDay(date(14), date(18), "Messe in Beispielstadt", 2)
        // The 15th: a long list with long titles, a conflict, locations (the day view scrolls).
        list += allDay(date(15), date(15), "Steuererklärung abgeben", 5)
        list += allDay(date(15), date(16), "Handwerker im Haus", 6, location = "Musterstraße 12, Beispielstadt")
        for (hour in 6..21) {
            val from = "%02d:00".format(hour)
            val to = "%02d:45".format(hour)
            list += timed(
                date(15), from, to,
                if (hour % 5 == 0) "Projektbesprechung mit dem Kunden zur Planung der Einführung im Frühjahr und der Schulungen" else "Termin $hour",
                hour % 8,
                location = if (hour % 3 == 0) "Besprechungsraum ${hour / 3}" else null,
                conflict = hour == 10,
            )
        }
        list += allDay(date(24), date(26), "Weihnachten", 1)
        list += timed(date(31), "20:00", "00:00", "Silvesterfeier", 4, endDay = date(1, 1, 2027))
        list += allDay(date(1, 1, 2027), date(1, 1, 2027), "Neujahr", 2)
        list += allDay(date(2, 1, 2027), date(3, 1, 2027), "Skiurlaub", 0)
        return list
    }

    /** Many events early in the morning and in the evening of today, so that the now marker lies below the first screen. */
    fun lateToday(): List<Occurrence> {
        nextId = 91_000L
        return (1..7).map { hour -> timed(WED_DAY, "%02d:00".format(hour), "%02d:30".format(hour), "Früh $hour Uhr", hour % 8) } +
            (11..23).map { hour -> timed(WED_DAY, "%02d:00".format(hour), "%02d:30".format(hour), "Später $hour Uhr", hour % 8) }
    }

    /** August 2026: its grid has six rows (27 July to 6 September). */
    fun august(): List<Occurrence> {
        nextId = 92_000L
        return listOf(
            allDay(date(3, 8), date(14, 8), "Sommerurlaub", 1),
            timed(date(5, 8), "10:00", "11:00", "Zahnarzt", 2),
            timed(date(12, 8), "19:00", "21:00", "Grillabend", 4),
            allDay(date(29, 8), date(30, 8), "Stadtfest", 5),
            timed(date(31, 8), "09:00", "10:00", "Teamrunde", 1),
            timed(date(3, 9), "15:00", "16:00", "Schulbeginn Elterninfo", 3),
        )
    }

    /** A few events of November 2026, so the route scenario shows something when paging back. */
    fun november(): List<Occurrence> {
        nextId = 93_000L
        return listOf(
            timed(date(4, 11), "09:00", "10:00", "Teamrunde", 1),
            allDay(date(9, 11), date(13, 11), "Fortbildung", 0),
            timed(date(20, 11), "18:00", "20:00", "Chorprobe", 5),
        )
    }

    /** A few events of January 2027 for paging forward. */
    fun january(): List<Occurrence> {
        nextId = 94_000L
        return listOf(
            allDay(date(4, 1, 2027), date(8, 1, 2027), "Betriebsferien", 6),
            timed(date(12, 1, 2027), "10:00", "11:00", "Jahresplanung", 7),
        )
    }

    private val WED_DAY: LocalDate = LocalDate.of(2026, 12, 9)
}
