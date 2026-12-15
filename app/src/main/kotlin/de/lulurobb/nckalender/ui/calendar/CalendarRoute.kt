package de.lulurobb.nckalender.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import de.lulurobb.nckalender.R
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.state.CalendarMode
import de.lulurobb.nckalender.state.SelectionHandler
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.ui.calendar.day.DayPage
import de.lulurobb.nckalender.ui.calendar.month.MonthLabels
import de.lulurobb.nckalender.ui.calendar.month.MonthPageContent
import de.lulurobb.nckalender.ui.calendar.month.rememberMonthLabels
import de.lulurobb.nckalender.ui.calendar.week.TimeAxisState
import de.lulurobb.nckalender.ui.calendar.week.SelectionLayer
import de.lulurobb.nckalender.ui.calendar.week.WeekGestureController
import de.lulurobb.nckalender.ui.calendar.week.WeekPage
import de.lulurobb.nckalender.ui.calendar.week.rememberTimeAxisState
import de.lulurobb.nckalender.ui.calendar.week.timeGridGestures
import de.lulurobb.nckalender.ui.components.NcDialog
import de.lulurobb.nckalender.ui.components.NcDialogButton
import de.lulurobb.nckalender.viewlogic.gesture.ActiveSelection
import de.lulurobb.nckalender.viewlogic.gesture.EndReason
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.grid.BarPlacement
import de.lulurobb.nckalender.viewlogic.grid.GridBar
import de.lulurobb.nckalender.viewlogic.grid.GridEvent
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.grid.LanePlacement
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import de.lulurobb.nckalender.viewlogic.period.NewEventTimes
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.TodayAction
import java.time.LocalDate
import java.time.Instant
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

/**
 * Collects the [CalendarModel] and draws the main view (9.1: Route between Model and Screen) with the work week, the week
 * (AP-19b), the month and the day list (AP-20) and their gestures. Not wired into the app yet (AP-22a does that): the
 * callbacks come from the caller.
 *
 * - [onSelectionHandler] gets the model as `SelectionHandler` while an event or draft is selected and null when it ends,
 *   so back, tabs, the drawer and screens end the selection first (AN-18). The lifecycle calls (`onAppStopped`,
 *   `onAppStarted`) reach the model through the app controller's handler.
 * - [onMenu], [onAccount] (the profile picture button, KO-07) and [onAdd] end a selection first (GE-03, 9.7), then run. [onAdd] gets the times of the plus button (GE-08):
 *   the selected day of the month, the shown day, today or the first visible day, the next full hour, the default duration.
 * - [onOpenDetail] opens the detail view of an event: a tap on a row of the day list, and in the week views a tap on a block.
 * - "Heute" in the day view scrolls to the now marker when today is shown (GE-11); the back arrow of the day view leaves it
 *   for the month (AN-05).
 * - The series question (WH-05) is a dialog of this route; "Abbrechen" keeps the old state.
 */
@Composable
fun CalendarRoute(
    model: CalendarModel,
    syncHint: SyncHint?,
    onMenu: () -> Unit,
    onSyncHint: () -> Unit,
    onAdd: (NewEventTimes) -> Unit,
    onOpenDetail: (OccurrenceRef) -> Unit,
    onOpenNewForm: (LocalDateTime, LocalDateTime, Boolean) -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    onSelectionHandler: (SelectionHandler?) -> Unit = {},
    account: TopBarAccount? = null,
    onAccount: () -> Unit = {},
) {
    val state by model.state.collectAsState()
    val selection = model.selection.collectAsState()
    val ghost by remember(selection) { derivedStateOf { selection.value.refOrNull() } }
    val hasSelection by remember(selection) { derivedStateOf { selection.value != null } }
    val ghostEvent by remember(selection) { derivedStateOf { selection.value.ghostEventOrNull() } }
    val ghostBarSelection by remember(selection) { derivedStateOf { (selection.value as? ActiveSelection.Bar)?.takeIf { it.changed } } }
    val nowMinute = state.now.atZone(state.zone).let { it.hour * 60 + it.minute }
    val axis = rememberTimeAxisState(state.hourHeightDp, nowMinute)
    // An external change of the hour height (settings) reaches the axis; a pinch writes the axis first and the model at its end.
    LaunchedEffect(state.hourHeightDp) { axis.setHourHeight(state.hourHeightDp) }

    val density = LocalDensity.current.density
    val navigationInset = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toFloat() }
    val haptics = LocalHapticFeedback.current
    val detail by rememberUpdatedState(onOpenDetail)
    val newForm by rememberUpdatedState(onOpenNewForm)
    val barHeightPx = with(LocalDensity.current) { bottomBarHeight.toPx() }
    val densityNow by rememberUpdatedState(density)
    val insetNow by rememberUpdatedState(maxOf(barHeightPx, navigationInset))
    val host = remember { PageHost() }
    val periodNow by rememberUpdatedState(state.period)
    // While the pages slide (300 ms) a touch would hit the geometry of the new page on the moving old one: no input then (m5).
    var pagerBusy by remember { mutableStateOf(false) }
    val busyNow by rememberUpdatedState(pagerBusy)
    val controller = remember(model, axis) {
        WeekGestureController(
            model = model,
            axis = axis,
            densityPx = { densityNow },
            bottomInsetPx = { insetNow },
            haptic = { kind -> haptics.performHapticFeedback(kind.toFeedback()) },
            onOpenDetail = { ref -> detail(ref) },
            onOpenNewForm = { start, end, allDay -> newForm(start, end, allDay) },
        )
    }

    val monthController = remember(model) {
        MonthGestureController(
            model = model,
            densityPx = { densityNow },
            haptic = { kind -> haptics.performHapticFeedback(kind.toFeedback()) },
            onOpenNewForm = { start, end, allDay -> newForm(start, end, allDay) },
        )
    }
    val dayController = remember(model) { DayGestureController(model, densityPx = { densityNow }) }
    val monthRange = model.dayRange.collectAsState()
    // The day numbers and weekday names are measured once for all month pages (m10).
    val monthLabels = rememberMonthLabels()
    var dayScrollTick by remember { mutableIntStateOf(0) }

    val selectionHandler by rememberUpdatedState(onSelectionHandler)
    LaunchedEffect(hasSelection) { selectionHandler(if (hasSelection) model else null) }
    // Leaving the route unregisters the model: a handler of a view that is gone must not be asked to end a selection (A10).
    DisposableEffect(model) { onDispose { selectionHandler(null) } }
    // Effects of calls without a pointer event (ending a selection by back, a tab or the background, 9.7): the adapter applies them.
    LaunchedEffect(model, controller, monthController, dayController) {
        model.gestureEffects.collect {
            controller.applyExternal(it)
            monthController.applyExternal(it)
            dayController.applyExternal(it)
        }
    }
    // A change of the view ends every swipe in progress: no adapter keeps an offset of the view that is gone (m6).
    LaunchedEffect(state.period) {
        val reset = GestureEffect.SwipeProgress(0f)
        controller.applyExternal(reset)
        monthController.applyExternal(reset)
        dayController.applyExternal(reset)
    }

    // One handler per kind of view, outside the moving container: only the adapter of the shown view takes a touch (A2, A7).
    val gestures = Modifier
        .timeGridGestures(controller, enabled = { !busyNow && periodNow.isWeekType() && host.hasWeek() }) { host.weekGeometry() }
        .touchGestures(monthController, monthController.longPressMs, enabled = { !busyNow && periodNow is Period.Month && host.hasMonth() }) { input ->
            monthController.dispatch(input, host.monthGeometry())
        }
        .touchGestures(dayController, 0L, enabled = { !busyNow && periodNow is Period.Day }) { input -> dayController.dispatch(input) }

    CalendarScreen(
        title = calendarTitleText(state.title),
        todayHighlighted = state.todayState.highlighted,
        selectedView = state.selectedView?.ordinal,
        syncHint = syncHint,
        // Menu and plus button end a selection first; a recurring change asks its series question before they go on (9.7).
        onMenu = { model.endSelectionThen(EndReason.OTHER_EVENT) { onMenu() } },
        onToday = {
            if (model.onTodayClicked() == TodayAction.SCROLL_TO_NOW) {
                when (state.period) {
                    is Period.Day -> dayScrollTick++
                    is Period.Month -> Unit
                    else -> axis.focusOn(nowMinute)
                }
            }
        },
        onSelectView = { index ->
            val view = CalendarView.entries[index]
            val before = state.period
            model.selectView(view)
            // From the month or the day list to a week view the time axis starts at the current time (AN-07, DESIGN 6.4).
            if ((before is Period.Month || before is Period.Day) && view != CalendarView.MONTH) axis.focusOn(nowMinute)
        },
        onSyncHint = onSyncHint,
        onAdd = { model.endSelectionThen(EndReason.OTHER_EVENT) { onAdd(model.plusButtonTimes()) } },
        account = account,
        onAccount = { model.endSelectionThen(EndReason.OTHER_EVENT) { onAccount() } },
        modifier = modifier,
    ) {
        CalendarPager(
            period = state.period,
            gestures = gestures,
            onTransitionRunning = { pagerBusy = it },
            dragOffset = {
                when (state.period) {
                    is Period.Month -> monthController.swipeOffset
                    is Period.Day -> dayController.swipeOffset
                    else -> controller.swipeOffset
                }
            },
        ) { period ->
            CalendarPage(
                period = period,
                data = state.pages[period],
                now = state.now,
                zone = state.zone,
                calendarNames = state.calendarNames,
                draftColor = state.draftColor,
                weekStart = state.weekStart,
                showWeekNumbers = state.showWeekNumbers,
                selectedDay = (state.mode as? CalendarMode.Month)?.selected,
                currentPeriod = state.period,
                host = host,
                bottomBarHeight = bottomBarHeight,
                axis = axis,
                controller = controller,
                monthController = monthController,
                dayController = dayController,
                monthRange = monthRange,
                monthLabels = monthLabels,
                dayScrollTick = dayScrollTick,
                model = model,
                selection = selection,
                ghost = ghost,
                ghostEvent = ghostEvent,
                ghostBarSelection = ghostBarSelection,
                onOpenDetail = { ref -> detail(ref) },
            )
        }
    }

    val question by model.seriesQuestion.collectAsState()
    question?.let {
        SeriesQuestionDialog(
            allowed = it.allowed,
            onScope = model::answerSeriesQuestion,
            onCancel = model::cancelSeriesQuestion,
        )
    }
}

/**
 * The page geometry providers of the page that is shown, set by the page: the gesture handlers sit outside the pages and
 * ask here (A2, A7). Plain fields: they are read in pointer handlers, never in composition.
 */
internal class PageHost {
    var week: (() -> GridGeometry)? = null
    var month: (() -> MonthGeometry)? = null
    private var lastWeek: GridGeometry? = null
    private var lastMonth: MonthGeometry? = null

    fun hasWeek(): Boolean = week != null
    fun hasMonth(): Boolean = month != null

    /**
     * The geometry of the shown week page; when the page has gone (it left during a touch) the last one, so the handler, and the
     * `Cancel` in its `finally`, never throw (M2). Without any page ever: an empty one.
     */
    fun weekGeometry(): GridGeometry {
        val current = week?.invoke()
        if (current != null) lastWeek = current
        return current ?: lastWeek ?: EMPTY_WEEK
    }

    /** The same for the month page. */
    fun monthGeometry(): MonthGeometry {
        val current = month?.invoke()
        if (current != null) lastMonth = current
        return current ?: lastMonth ?: EMPTY_MONTH
    }

    private companion object {
        val EMPTY_WEEK = GridGeometry(WeekGridLayout(listOf(LocalDate.of(2000, 1, 3)), emptyList(), emptyList(), 0), GridMetrics.fromDensity(1f), 1f, 1f, 60f, 0f)
        val EMPTY_MONTH = MonthGeometry(MonthGrid.of(YearMonth.of(2000, 1), WeekStart.MONDAY), 1f, 1f, 0f, 0f)
    }
}

private fun Period.isWeekType(): Boolean = this is Period.WorkWeek || this is Period.Week

/**
 * The selected event at the place it had before it was moved or resized, for the faded placeholder (DESIGN 7): null
 * while its time is unchanged (the block of the layout is the placeholder then).
 */
internal fun ActiveSelection?.ghostEventOrNull(): GridEvent? {
    val event = this as? ActiveSelection.Event ?: return null
    if (!event.changed) return null
    val slot = event.original
    return GridEvent(event.occurrence, slot.column, LanePlacement(event.ref, slot.startMinute, slot.endMinute, slot.endMinute, slot.lane, slot.laneCount))
}

/** The selected bar at its original days, for the faded placeholder; [days] are the visible days of the page. */
internal fun ActiveSelection.Bar.ghostBar(days: List<LocalDate>): GridBar? {
    val first = days.indexOf(originalFirstDay).let { if (it >= 0) it else if (originalFirstDay.isBefore(days.first())) 0 else return null }
    val last = days.indexOf(originalLastDay).let { if (it >= 0) it else if (originalLastDay.isAfter(days.last())) days.size - 1 else return null }
    val placement = BarPlacement(ref, first, last, row, originalFirstDay.isBefore(days.first()), originalLastDay.isAfter(days.last()))
    return GridBar(occurrence, placement)
}

private fun ActiveSelection?.refOrNull(): OccurrenceRef? = when (this) {
    is ActiveSelection.Event -> ref
    is ActiveSelection.Bar -> ref
    else -> null
}

/**
 * One page of the pager: the week pages draw from the model data, the month and the day page from the data of their period.
 * Only what the page draws is passed in, so a pinch frame or a clock tick does not recompose pages that do not show it.
 */
@Composable
private fun CalendarPage(
    period: Period,
    data: PageData?,
    now: Instant,
    zone: ZoneId,
    calendarNames: Map<CalendarId, String>,
    draftColor: Int,
    weekStart: WeekStart,
    showWeekNumbers: Boolean,
    selectedDay: LocalDate?,
    currentPeriod: Period,
    host: PageHost,
    bottomBarHeight: Dp,
    axis: TimeAxisState,
    controller: WeekGestureController,
    monthController: MonthGestureController,
    dayController: DayGestureController,
    monthRange: androidx.compose.runtime.State<Pair<LocalDate, LocalDate>?>,
    monthLabels: MonthLabels,
    dayScrollTick: Int,
    model: CalendarModel,
    selection: androidx.compose.runtime.State<ActiveSelection?>,
    ghost: OccurrenceRef?,
    ghostEvent: GridEvent?,
    ghostBarSelection: ActiveSelection.Bar?,
    onOpenDetail: (OccurrenceRef) -> Unit,
) {
    val isCurrent = period == currentPeriod
    val listPadding = bottomBarHeight + LIST_END_GAP
    when (period) {
        is Period.WorkWeek, is Period.Week -> WeekPage(
            layout = data?.grid,
            days = period.days,
            now = now,
            zone = zone,
            axis = axis,
            ghost = ghost,
            ghostEvent = ghostEvent,
            ghostBar = remember(ghostBarSelection, period) { ghostBarSelection?.ghostBar(period.days) },
            onOpenEvent = onOpenDetail,
            calendarNames = calendarNames,
            bottomPadding = listPadding,
            pageModifier = { geometry ->
                // Only the page that is shown hands its geometry to the model and the adapter; a page in transition does not (A7).
                DisposableEffect(model, geometry, isCurrent) {
                    if (isCurrent) {
                        model.attachGeometry(geometry)
                        host.week = geometry
                    }
                    onDispose {
                        model.detachGeometry(geometry)
                        if (host.week === geometry) host.week = null
                    }
                }
                Modifier
            },
            selectionLayer = { geometry ->
                SelectionLayer(selection, geometry, draftColor, Modifier.fillMaxSize())
            },
        )
        is Period.Month -> MonthPageContent(
            month = period.month,
            weekStart = weekStart,
            showWeekNumbers = showWeekNumbers,
            data = data?.month,
            now = now,
            zone = zone,
            selected = selectedDay,
            range = monthRange,
            calendarNames = calendarNames,
            // The month grid ends above the navigation bar.
            bottomPadding = bottomBarHeight,
            labels = monthLabels,
            onDayClick = { day, geometry -> monthController.activate(day, geometry) },
            pageModifier = { geometry ->
                DisposableEffect(geometry, isCurrent) {
                    if (isCurrent) host.month = geometry
                    onDispose { if (host.month === geometry) host.month = null }
                }
                Modifier
            },
        )
        is Period.Day -> DayPage(
            day = period.date,
            occurrences = data?.occurrences,
            now = now,
            zone = zone,
            calendarNames = calendarNames,
            bottomPadding = listPadding,
            onBack = model::leaveDay,
            onOpenDetail = onOpenDetail,
            scrollToNowSignal = dayScrollTick,
        )
    }
}

/**
 * The small gap between the last row of the week views and the day list and the translucent navigation bar: scrolled to the end,
 * 24:00 stands just above the bar (AN-07, DESIGN 6.2). The plus button is in the top bar, so nothing else needs space.
 */
internal val LIST_END_GAP = 8.dp

/**
 * "Serientermin ändern" (WH-05, DESIGN 6.8): which events of the series are changed. Only the scopes
 * the platform allows are offered; "Abbrechen" and tapping outside keep the old state.
 */
@Composable
private fun SeriesQuestionDialog(allowed: Set<SeriesScope>, onScope: (SeriesScope) -> Unit, onCancel: () -> Unit) {
    val options = listOf(
        SeriesScope.THIS to R.string.calendar_series_this,
        SeriesScope.THIS_AND_FOLLOWING to R.string.calendar_series_following,
        SeriesScope.ALL to R.string.calendar_series_all,
    ).filter { it.first in allowed }
    NcDialog(
        title = stringResource(R.string.calendar_series_title),
        text = stringResource(R.string.calendar_series_text),
        onDismissRequest = onCancel,
        choices = options.map { (scope, label) -> NcDialogButton(stringResource(label), { onScope(scope) }) },
        buttons = listOf(NcDialogButton(stringResource(R.string.calendar_series_cancel), onCancel)),
    )
}
