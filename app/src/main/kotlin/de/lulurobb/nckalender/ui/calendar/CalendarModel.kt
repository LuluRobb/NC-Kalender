package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.SelectionHandler
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.calendar.month.MonthData
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import de.lulurobb.nckalender.viewlogic.gesture.ActiveSelection
import de.lulurobb.nckalender.viewlogic.gesture.EndReason
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.gesture.GestureResult
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.LaneLayout
import de.lulurobb.nckalender.viewlogic.grid.TimeAxis
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.PeriodSelection
import de.lulurobb.nckalender.viewlogic.period.PeriodTitle
import de.lulurobb.nckalender.viewlogic.period.Periods
import de.lulurobb.nckalender.viewlogic.period.TodayAction
import de.lulurobb.nckalender.viewlogic.period.NewEventTimes
import de.lulurobb.nckalender.viewlogic.period.NewEventDefaults
import de.lulurobb.nckalender.viewlogic.period.TodayState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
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
 * bar layout of `:viewlogic` (AN-10, AN-12). [grid] is null for month and day; the month has its bar inputs in [month],
 * the day list is built from [occurrences] and the clock by the page (it changes every minute).
 */
data class PageData(
    val period: Period,
    val occurrences: List<Occurrence>,
    val grid: WeekGridLayout?,
    val month: MonthData? = null,
)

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
    /** The colour of a new draft: the preselected calendar (GE-02, TE-15). */
    val draftColor: Int = CalendarPalette.colorAt(0),
    /** Names of the calendars, for the screen reader descriptions of events. */
    val calendarNames: Map<CalendarId, String> = emptyMap(),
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
    private val messages: AppMessages = AppMessages(),
    initialMode: CalendarMode? = null,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : SelectionHandler {
    private val minBlockHeightDp = GridMetrics.fromDensity(1f).minBlockHeight

    private val hourHeight = MutableStateFlow(TimeAxis.clampHourHeight(platform.settings.value.hourHeightDp.toFloat()))
    private var lastSeenSettingsHour = platform.settings.value.hourHeightDp
    private val loaders = HashMap<Period, Job>()

    /** The periods that are currently kept loaded; set before a collector starts, so it can deliver at once. */
    private var active: Set<Period> = emptySet()
    private var loadedZone: ZoneId = time.zone
    private var loadedWeekStart: WeekStart = platform.settings.value.weekStart

    /** The period that was visible before the last change: its page stays for the transition (9.6). */
    private var retained: Period? = null
    private var retainJob: Job? = null

    /** The target of a running switch that is loaded before the view changes, so the new page does not start empty. */
    private var pendingTarget: Period? = null
    private var pendingSwitch: Job? = null

    private val mutableState = MutableStateFlow(initialState(initialMode))
    private val selectionPart = CalendarSelectionPart(platform, scope, time, messages) { pageFromGesture(it) }
    private val browsePart = CalendarBrowsePart(
        platform = platform,
        time = time,
        selectDay = ::selectDay,
        openDay = ::openDay,
        pageBy = ::pageFromGesture,
        selectedDay = { selectedDay(mutableState.value.mode) },
        daysWithEvents = { mutableState.value.page?.month?.daysWithEvents ?: emptySet() },
    )

    /** The state for the views. */
    val state: StateFlow<CalendarState> = mutableState.asStateFlow()

    /** The draft, event or bar to draw, null without one (GE-02, GE-03, GE-09). Separate from [state], it changes while dragging. */
    val selection: StateFlow<ActiveSelection?> get() = selectionPart.selection

    private val mergedEffects: SharedFlow<GestureEffect> = merge(selectionPart.effects, browsePart.effects).shareIn(scope, SharingStarted.Eagerly)

    /** The optimistic times that the layout applies before the data arrives (9.7): for tests. */
    internal val pendingOverrides: StateFlow<Map<OccurrenceRef, EventTime>> get() = selectionPart.overrides

    /** The open question "which events of the series?" (WH-05), null without one. */
    val seriesQuestion: StateFlow<SeriesQuestion?> get() = selectionPart.seriesQuestion

    /**
     * The effects for the screen of calls without a pointer event: ending a selection by back, tab, background or a view
     * change can stop the auto-scroll or give a haptic. The route hands them to the gesture adapter.
     */
    val gestureEffects: SharedFlow<GestureEffect> get() = mergedEffects

    /** The days that are dragged over in the month (GE-07), first and last day in order; null without a drag. */
    val dayRange: StateFlow<Pair<LocalDate, LocalDate>?> get() = browsePart.range

    init {
        scope.launch { platform.settings.collect(::onSettings) }
        scope.launch {
            platform.calendars.collect { calendars ->
                mutableState.update { it.copy(draftColor = draftColorOf(calendars), calendarNames = calendars.associate { c -> c.id to c.displayName }) }
            }
        }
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
            draftColor = draftColorOf(platform.calendars.value),
            calendarNames = platform.calendars.value.associate { it.id to it.displayName },
        )
    }

    /**
     * The colour of a new draft: the calendar that a new event is preselected into (GE-02, TE-15), approximated as the
     * server default when it is writable, else the first writable calendar, else the first palette colour.
     */
    private fun draftColorOf(calendars: List<CalendarInfo>): Int {
        val writable = calendars.filter { it.rights.canCreate && !it.hidden }.ifEmpty { calendars.filter { it.rights.canCreate } }
        return (writable.firstOrNull { it.isServerDefault } ?: writable.firstOrNull())?.color ?: CalendarPalette.colorAt(0)
    }

    // ---- Navigation ----

    /** Shows [mode] at once (for example from the app state). A selection ends first and saves its change (GE-03). */
    fun setMode(mode: CalendarMode) {
        if (mode == mutableState.value.mode) return
        selectionPart.end(EndReason.VIEW_CHANGE)
        browsePart.cancel()
        pendingSwitch?.cancel()
        pendingTarget = null
        commitMode(mode)
    }

    /** The mode changes; the page of the old period stays for the transition, then the loaders follow the new period. */
    private fun commitMode(mode: CalendarMode) {
        val old = mutableState.value.period
        mutableState.update { it.copy(mode = mode) }
        if (old != mode.period) retain(old)
        syncLoaders()
    }

    private fun retain(period: Period) {
        retained = period
        retainJob?.cancel()
        retainJob = scope.launch {
            delay(RETAIN_MILLIS)
            retained = null
            syncLoaders()
        }
    }

    /**
     * Navigation by the user (switcher, "Heute", day view): the target period is loaded first and the view switches when its
     * page is there, or after [PRELOAD_WAIT_MILLIS] at the latest, so the new page does not start empty (9.6).
     */
    private fun navigate(mode: CalendarMode) {
        if (mode == mutableState.value.mode && pendingTarget == null) return
        selectionPart.end(EndReason.VIEW_CHANGE)
        browsePart.cancel()
        pendingSwitch?.cancel()
        if (mode.period in mutableState.value.pages) {
            pendingTarget = null
            if (mode != mutableState.value.mode) commitMode(mode)
            return
        }
        pendingTarget = mode.period
        syncLoaders()
        pendingSwitch = scope.launch {
            withTimeoutOrNull(PRELOAD_WAIT_MILLIS) { mutableState.first { mode.period in it.pages } }
            pendingTarget = null
            if (mode != mutableState.value.mode) commitMode(mode)
        }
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
     * Tap on "Heute" (GE-11): the period that contains today, or, when it is already there, nothing changes (in the month today
     * becomes the selected day) and the returned [TodayAction.SCROLL_TO_NOW] tells the view to scroll to the current time.
     */
    fun onTodayClicked(): TodayAction {
        val current = mutableState.value
        val action = current.todayState.action
        if (action == TodayAction.GO_TO_TODAY) {
            applySelection(Periods.goToToday(current.period, selectedDay(current.mode), current.today, current.weekStart))
        } else if (current.mode is CalendarMode.Month) {
            // Today is shown in the month already: "Heute" selects it (there is no time axis to scroll).
            selectDay(current.today)
        }
        return action
    }

    /** Tap on the selected day of the month with events (GE-06). The day view is stored as the month (AN-06). */
    fun openDay(date: LocalDate) {
        applySelection(Periods.openDay(date))
        platform.updateSettings { if (it.lastView == CalendarView.MONTH) it else it.copy(lastView = CalendarView.MONTH) }
    }

    /** Back arrow of the day view (AN-05). */
    fun leaveDay() {
        val day = mutableState.value.mode as? CalendarMode.Day ?: return
        applySelection(Periods.leaveDay(Period.Day(day.date)))
    }

    /** Tap on a day of the month (GE-05): the day gets the tinted circle. Nothing happens outside the month view. */
    fun selectDay(day: LocalDate) {
        val mode = mutableState.value.mode as? CalendarMode.Month ?: return
        if (mode.selected == day) return
        mutableState.update { it.copy(mode = mode.copy(selected = day)) }
    }

    private fun selectedDay(mode: CalendarMode): LocalDate? = (mode as? CalendarMode.Month)?.selected

    /**
     * The times of the plus button (GE-08): the day is the selected one of the month, the shown day in the day view, in the
     * week views today when it is visible, else the first visible day; the start is the next full hour, the length the
     * default duration (ES-04). The caller opens the form with them after it ended a selection.
     */
    fun plusButtonTimes(): NewEventTimes {
        val current = mutableState.value
        return NewEventDefaults.plusButton(
            current.period,
            selectedDay(current.mode),
            time.localNow(),
            platform.settings.value.defaultDurationMinutes,
        )
    }

    /** The page effect of a swipe: no selection exists then, so nothing has to end first. */
    private fun pageFromGesture(delta: Int) {
        val current = mutableState.value
        val next = Periods.page(current.period, selectedDay(current.mode), delta)
        navigate(CalendarMode.fromPeriod(next.period, next.selected))
    }

    private fun applySelection(selection: PeriodSelection) {
        navigate(CalendarMode.fromPeriod(selection.period, selection.selected))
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

    // ---- Selection and gestures (9.7, 9.2, 9.9) ----

    /**
     * Feeds one input of the gesture adapter (9.7) built with the geometry of this very moment. Effects about data
     * (selection, saving, paging, the draft hint) are applied here; the returned result holds the rest for the adapter
     * (haptics, swipe progress, zoom, auto-scroll, open detail, open form) and whether to consume the pointer event.
     * [densityPx] is the display density, [bottomInsetPx] the part of the time axis covered by the navigation bar.
     */
    fun onGestureInput(input: GestureInput, geometry: GridGeometry, densityPx: Float, bottomInsetPx: Float = 0f): GestureResult =
        selectionPart.onInput(input, geometry, densityPx, bottomInsetPx)

    /** The page registers the geometry provider that [endSelection] needs; [detachGeometry] when it leaves. */
    fun attachGeometry(provider: () -> GridGeometry) = selectionPart.attachGeometry(provider)

    fun detachGeometry(provider: () -> GridGeometry) = selectionPart.detachGeometry(provider)

    /**
     * Feeds one input of the month adapter (9.7, GE-05 to GE-07, GE-10): selecting a day, opening the day view, the day range
     * and paging are applied here; the result holds what the adapter does (haptics, swipe offset, opening the form).
     * [geometry] is the month page of this very moment, [densityPx] the display density.
     */
    fun onMonthInput(input: GestureInput, geometry: MonthGeometry, densityPx: Float): GestureResult =
        browsePart.onMonthInput(input, geometry, densityPx)

    /** Feeds one input of the day adapter: the swipe to the neighbouring day (GE-10, AN-19), nothing else. */
    fun onDayInput(input: GestureInput, densityPx: Float): GestureResult = browsePart.onDayInput(input, densityPx)

    /** Ends the selection for [reason]: a draft is dropped, an unchanged event just ends, a changed one is saved (GE-01, GE-03). */
    fun endSelection(reason: EndReason) = selectionPart.end(reason)

    /**
     * Ends the selection for [reason] and runs [action] afterwards: at once, or, when the change of a recurring event asks the
     * series question first (WH-05), after the question was answered or cancelled. The menu and the plus button use it, so
     * they do not navigate away from an open question (9.7).
     */
    fun endSelectionThen(reason: EndReason, action: () -> Unit) {
        selectionPart.end(reason)
        selectionPart.whenSettled(action)
    }

    /** The undo of a change was done ("Rückgängig"): a pending optimistic time is dropped, the data delivers the old one. */
    fun onChangeUndone() = selectionPart.onUndone()

    /** Answer of the series question (WH-05). */
    fun answerSeriesQuestion(scope: SeriesScope) = selectionPart.answer(scope)

    /** "Abbrechen" of the series question: the event keeps its old state. */
    fun cancelSeriesQuestion() = selectionPart.cancelQuestion()

    override val isActive: Boolean get() = selectionPart.hasSelection

    /** Back, tab, drawer and screens end the selection through the app controller (AN-18, 9.2). */
    override fun endSelection() = selectionPart.end(EndReason.BACK)

    /** `ON_STOP`: a draft is dropped, a changed single event is saved, a changed series event keeps its change (9.2). */
    override fun onAppStopped() = selectionPart.end(EndReason.BACKGROUND)

    /** `ON_START`: the series question of a kept change is asked now (9.2, 14.1 Nr. 5). */
    override fun onAppStarted() = selectionPart.resume()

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

    /**
     * Reads the clock and the zone again: the now line, the faded past events, today and, after a change of the zone, the
     * periods. The model does it every full minute by itself; the wiring also calls it when the app comes back to the
     * foreground and on the time and zone change broadcasts, so a clock set by hand or a flight shows at once (AN-13).
     */
    fun refreshClock() {
        val now = time.now()
        val zone = time.zone
        mutableState.update { it.copy(now = now, zone = zone, today = time.today()) }
        if (zone != loadedZone) syncLoaders()
    }

    private suspend fun tick() {
        while (true) {
            refreshClock()
            delay(MINUTE_MILLIS - time.now().toEpochMilli().mod(MINUTE_MILLIS))
        }
    }

    // ---- Loading and preloading (9.6) ----

    /** The periods that are kept loaded: the visible one first, then its neighbours. */
    private fun wantedPeriods(period: Period): List<Period> =
        listOfNotNull(period, Periods.shifted(period, -1), Periods.shifted(period, 1), pendingTarget).distinct()

    private fun syncLoaders() {
        val zone = time.zone
        val weekStart = mutableState.value.weekStart
        if (zone != loadedZone || weekStart != loadedWeekStart) {
            // The data spans of all periods depend on the zone and (month) on the week start: load everything again.
            loaders.values.forEach(Job::cancel)
            loaders.clear()
            loadedZone = zone
            loadedWeekStart = weekStart
            retained = null
            mutableState.update { it.copy(pages = emptyMap(), zone = zone) }
        }
        val wanted = wantedPeriods(mutableState.value.period)
        active = wanted.toSet()
        loaders.keys.filter { it !in wanted }.forEach { loaders.remove(it)?.cancel() }
        val keep = retained
        mutableState.update { state -> state.copy(pages = state.pages.filterKeys { it in wanted || it == keep }) }
        for (period in wanted) {
            if (period !in loaders) loaders[period] = launchLoader(period, zone)
        }
    }

    private fun launchLoader(period: Period, zone: ZoneId): Job {
        val weekStart = mutableState.value.weekStart
        val (from, to) = Periods.dataSpan(period, weekStart).toInstants(zone)
        val minVisual: Flow<Int> = hourHeight.map { LaneLayout.minVisualMinutes(minBlockHeightDp, it) }.distinctUntilChanged()
        val overrides: Flow<Map<OccurrenceRef, EventTime>> = selectionPart.overrides
        val hidden: Flow<Set<CalendarId>> = platform.calendars.map { list -> list.filter { it.hidden }.map { it.id }.toSet() }.distinctUntilChanged()
        var delivered = false
        // A failing source must not crash the app: the last data stays, a source that never delivered shows an empty period.
        val source = platform.occurrences(from, to)
            .onEach {
                delivered = true
                selectionPart.onOccurrences(it)
            }
            .catch { if (!delivered) emit(emptyList()) }
        return scope.launch {
            combine(source, hidden, minVisual, overrides) { occurrences, hiddenIds, minutes, changed ->
                PageInputs(occurrences.filter { it.calendarId !in hiddenIds }, minutes, changed)
            }
                // Only the newest input is built: a pinch or a drag can deliver faster than a layout is computed.
                .conflate()
                .map { inputs -> buildPage(period, inputs.occurrences, inputs.minVisualMinutes, zone, inputs.overrides, weekStart) }
                .flowOn(computeDispatcher)
                .conflate()
                .collect { data ->
                    if (period in active) mutableState.update { it.copy(pages = it.pages + (period to data)) }
                }
        }
    }

    /** The inputs of one layout build. */
    private class PageInputs(val occurrences: List<Occurrence>, val minVisualMinutes: Int, val overrides: Map<OccurrenceRef, EventTime>)

    private companion object {
        const val MINUTE_MILLIS = 60_000L

        /** How long the page of the old period stays after a switch: longer than the paging animation (300 ms). */
        const val RETAIN_MILLIS = 400L

        /** How long a switch waits for the page of its target before the view changes anyway. */
        const val PRELOAD_WAIT_MILLIS = 250L

        fun buildPage(
            period: Period,
            occurrences: List<Occurrence>,
            minVisualMinutes: Int,
            zone: ZoneId,
            overrides: Map<OccurrenceRef, EventTime>,
            weekStart: WeekStart,
        ): PageData {
            val grid = when (period) {
                is Period.WorkWeek, is Period.Week -> WeekGridLayout.build(period.days, occurrences, zone, minVisualMinutes, overrides)
                is Period.Month, is Period.Day -> null
            }
            val month = (period as? Period.Month)?.let { MonthData.build(it.month, weekStart, occurrences, zone) }
            return PageData(period, occurrences, grid, month)
        }
    }
}
