package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.LaneLayout
import de.lulurobb.nckalender.viewlogic.grid.TimeAxis
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.PeriodSelection
import de.lulurobb.nckalender.viewlogic.period.PeriodTitle
import de.lulurobb.nckalender.viewlogic.period.Periods
import de.lulurobb.nckalender.viewlogic.period.TodayAction
import de.lulurobb.nckalender.viewlogic.period.TodayState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * The data of one period for the views: the occurrences of its data span and, for the week types, the lane and
 * bar layout of `:viewlogic` (AN-10, AN-12). [grid] is null for month and day, whose layouts come with their packages.
 */
data class PageData(val period: Period, val occurrences: List<Occurrence>, val grid: WeekGridLayout?)

/**
 * Everything the calendar views need to draw one frame (9.6). [pages] holds the visible period and its two
 * neighbours (preloading); a period that is missing there is still loading.
 */
data class CalendarState(
    val mode: CalendarMode,
    val weekStart: WeekStart,
    /** ES-03. */
    val showWeekNumbers: Boolean,
    /** AN-08, 14..160 (dp), the live value while pinching (a later package), not only the persisted one. */
    val hourHeightDp: Float,
    /** The clock, updated every minute (AN-13, AN-15). */
    val now: Instant,
    val zone: ZoneId,
    val today: LocalDate,
    val pages: Map<Period, PageData>,
) {
    val period: Period get() = mode.period

    /** Data of the visible period, null while it loads. */
    val page: PageData? get() = pages[period]

    /** Title of the top bar (AN-17, AN-09). */
    val title: PeriodTitle get() = PeriodTitle.of(period, showWeekNumbers)

    /** State of the "Heute" button (GE-11). */
    val todayState: TodayState get() = TodayState.of(period, today)

    /** The view of the switcher (AN-01) that is shown, null in the day view. */
    val selectedView: CalendarView?
        get() = when (mode) {
            is CalendarMode.WorkWeek -> CalendarView.WORK_WEEK
            is CalendarMode.Week -> CalendarView.WEEK
            is CalendarMode.Month -> CalendarView.MONTH
            is CalendarMode.Day -> null
        }
}

/**
 * State holder of the calendar tab, base part (9.1, 9.6, AP-19a): view mode and period, the occurrences of the
 * visible period plus one neighbour on each side (preloading) from [AppPlatform], and the layouts of the week
 * views computed on [computeDispatcher]. Plain Kotlin, no `ViewModel`; all calls come from the main thread.
 * Selection and saving come with the gesture package.
 *
 * - Occurrences: one collector per period of `visible, previous, next`; a period that is no longer needed is
 *   dropped, so paging by one period reuses the data of the neighbour. Calendars hidden on this device (KA-02)
 *   are filtered here as well, so the views do not depend on the platform doing it.
 * - Time: [CalendarState.now] ticks at every full minute; a change of the system zone reloads the periods.
 * - Hour height: [setHourHeight] changes the live value and optionally persists it (AN-08).
 */
class CalendarModel(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val time: TimeSource,
    initialMode: CalendarMode? = null,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val minBlockHeightDp = GridMetrics.fromDensity(1f).minBlockHeight

    private val hourHeight = MutableStateFlow(TimeAxis.clampHourHeight(platform.settings.value.hourHeightDp.toFloat()))
    private var lastSeenSettingsHour = platform.settings.value.hourHeightDp
    private val loaders = HashMap<Period, Job>()

    /** The periods that are currently kept loaded; set before a collector starts, so it can deliver at once. */
    private var active: Set<Period> = emptySet()
    private var loadedZone: ZoneId = time.zone

    private val mutableState = MutableStateFlow(initialState(initialMode))

    /** The state for the views. */
    val state: StateFlow<CalendarState> = mutableState.asStateFlow()

    init {
        scope.launch { platform.settings.collect(::onSettings) }
        scope.launch { tick() }
        syncLoaders()
    }

    private fun initialState(initialMode: CalendarMode?): CalendarState {
        val settings = platform.settings.value
        val now = time.now()
        val today = time.today()
        return CalendarState(
            mode = initialMode ?: CalendarMode.initial(settings.lastView, today, settings.weekStart),
            weekStart = settings.weekStart,
            showWeekNumbers = settings.showWeekNumbers,
            hourHeightDp = hourHeight.value,
            now = now,
            zone = time.zone,
            today = today,
            pages = emptyMap(),
        )
    }

    // ---- Navigation ----

    /** Shows [mode] (for example from the app state). */
    fun setMode(mode: CalendarMode) {
        if (mode == mutableState.value.mode) return
        mutableState.update { it.copy(mode = mode) }
        syncLoaders()
    }

    /** Paging by [delta] periods (GE-10): a swipe or a later arrow. */
    fun page(delta: Int) {
        val current = mutableState.value
        applySelection(Periods.page(current.period, selectedDay(current.mode), delta))
    }

    /** Choice in the switcher (AN-01); the persisted last view follows (AN-06). */
    fun selectView(view: CalendarView) {
        val current = mutableState.value
        applySelection(Periods.switchView(current.period, selectedDay(current.mode), view, current.today, current.weekStart))
        platform.updateSettings { if (it.lastView == view) it else it.copy(lastView = view) }
    }

    /**
     * Tap on "Heute" (GE-11): the period that contains today, or, when it is already there, nothing changes and
     * the returned [TodayAction.SCROLL_TO_NOW] tells the view to scroll to the current time.
     */
    fun onTodayClicked(): TodayAction {
        val current = mutableState.value
        val action = current.todayState.action
        if (action == TodayAction.GO_TO_TODAY) {
            applySelection(Periods.goToToday(current.period, selectedDay(current.mode), current.today, current.weekStart))
        }
        return action
    }

    /** Tap on the selected day of the month with events (GE-06). */
    fun openDay(date: LocalDate) = applySelection(Periods.openDay(date))

    /** Back arrow of the day view (AN-05). */
    fun leaveDay() {
        val day = mutableState.value.mode as? CalendarMode.Day ?: return
        applySelection(Periods.leaveDay(Period.Day(day.date)))
    }

    private fun selectedDay(mode: CalendarMode): LocalDate? = (mode as? CalendarMode.Month)?.selected

    private fun applySelection(selection: PeriodSelection) {
        setMode(CalendarMode.fromPeriod(selection.period, selection.selected))
    }

    // ---- Hour height ----

    /** Sets the live hour height (clamped to 14..160, AN-08); [persist] stores it in the settings. */
    fun setHourHeight(dp: Float, persist: Boolean = false) {
        val clamped = TimeAxis.clampHourHeight(dp)
        hourHeight.value = clamped
        mutableState.update { it.copy(hourHeightDp = clamped) }
        if (persist) {
            val stored = clamped.roundToInt()
            lastSeenSettingsHour = stored
            platform.updateSettings { if (it.hourHeightDp == stored) it else it.copy(hourHeightDp = stored) }
        }
    }

    // ---- Settings and time ----

    private fun onSettings(settings: AppSettings) {
        val before = mutableState.value
        if (settings.hourHeightDp != lastSeenSettingsHour) {
            lastSeenSettingsHour = settings.hourHeightDp
            hourHeight.value = TimeAxis.clampHourHeight(settings.hourHeightDp.toFloat())
        }
        var mode = before.mode
        if (settings.weekStart != before.weekStart && mode is CalendarMode.Week) {
            // The week is rebuilt from its anchor when the week start changes (Periods.sameKind).
            mode = CalendarMode.fromPeriod(Periods.sameKind(mode.period, mode.period.anchor, settings.weekStart), selected = null)
        }
        mutableState.update {
            it.copy(
                weekStart = settings.weekStart,
                showWeekNumbers = settings.showWeekNumbers,
                hourHeightDp = hourHeight.value,
                mode = mode,
            )
        }
        syncLoaders()
    }

    private suspend fun tick() {
        while (true) {
            val now = time.now()
            val zone = time.zone
            mutableState.update { it.copy(now = now, zone = zone, today = time.today()) }
            if (zone != loadedZone) syncLoaders()
            delay(MINUTE_MILLIS - now.toEpochMilli().mod(MINUTE_MILLIS))
        }
    }

    // ---- Loading and preloading (9.6) ----

    /** The periods that are kept loaded: the visible one first, then its neighbours. */
    private fun wantedPeriods(period: Period): List<Period> =
        listOf(period, Periods.shifted(period, -1), Periods.shifted(period, 1))

    private fun syncLoaders() {
        val zone = time.zone
        if (zone != loadedZone) {
            loaders.values.forEach(Job::cancel)
            loaders.clear()
            loadedZone = zone
            mutableState.update { it.copy(pages = emptyMap(), zone = zone) }
        }
        val wanted = wantedPeriods(mutableState.value.period)
        active = wanted.toSet()
        loaders.keys.filter { it !in wanted }.forEach { loaders.remove(it)?.cancel() }
        mutableState.update { state -> state.copy(pages = state.pages.filterKeys { it in wanted }) }
        for (period in wanted) {
            if (period !in loaders) loaders[period] = launchLoader(period, zone)
        }
    }

    private fun launchLoader(period: Period, zone: ZoneId): Job {
        val weekStart = mutableState.value.weekStart
        val (from, to) = Periods.dataSpan(period, weekStart).toInstants(zone)
        val minVisual: Flow<Int> = hourHeight.map { LaneLayout.minVisualMinutes(minBlockHeightDp, it) }.distinctUntilChanged()
        val hidden: Flow<Set<CalendarId>> = platform.calendars.map { list -> list.filter { it.hidden }.map { it.id }.toSet() }.distinctUntilChanged()
        return scope.launch {
            combine(platform.occurrences(from, to), hidden, minVisual) { occurrences, hiddenIds, minutes ->
                buildPage(period, occurrences.filter { it.calendarId !in hiddenIds }, minutes, zone)
            }
                .flowOn(computeDispatcher)
                .collect { data ->
                    if (period in active) mutableState.update { it.copy(pages = it.pages + (period to data)) }
                }
        }
    }

    private companion object {
        const val MINUTE_MILLIS = 60_000L

        fun buildPage(period: Period, occurrences: List<Occurrence>, minVisualMinutes: Int, zone: ZoneId): PageData {
            val grid = when (period) {
                is Period.WorkWeek, is Period.Week -> WeekGridLayout.build(period.days, occurrences, zone, minVisualMinutes)
                is Period.Month, is Period.Day -> null
            }
            return PageData(period, occurrences, grid)
        }
    }
}
