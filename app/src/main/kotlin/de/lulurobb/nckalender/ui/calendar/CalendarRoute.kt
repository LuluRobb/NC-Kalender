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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import de.lulurobb.nckalender.state.SelectionHandler
import de.lulurobb.nckalender.state.SyncHint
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
import de.lulurobb.nckalender.viewlogic.gesture.HapticKind
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.TodayAction
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Collects the [CalendarModel] and draws the main view (9.1: Route between Model and Screen) with the gestures of the
 * work week and the week (AP-19b). The month and the day view come with their own package and show an empty page until then.
 * Not wired into the app yet (AP-22a does that): the callbacks come from the caller.
 *
 * - [onSelectionHandler] gets the model as `SelectionHandler` while an event or draft is selected and null when it ends,
 *   so back, tabs, the drawer and screens end the selection first (AN-18). The lifecycle calls (`onAppStopped`,
 *   `onAppStarted`) reach the model through the app controller's handler.
 * - [onMenu] and [onAdd] end a selection first (GE-03, 9.7), then run.
 * - The series question (WH-05) is a dialog of this route; "Abbrechen" keeps the old state.
 */
@Composable
fun CalendarRoute(
    model: CalendarModel,
    syncHint: SyncHint?,
    onMenu: () -> Unit,
    onSyncHint: () -> Unit,
    onAdd: () -> Unit,
    onOpenDetail: (OccurrenceRef) -> Unit,
    onOpenNewForm: (LocalDateTime, LocalDateTime, Boolean) -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    onSelectionHandler: (SelectionHandler?) -> Unit = {},
) {
    val state by model.state.collectAsState()
    val selection = model.selection.collectAsState()
    val ghost by remember(selection) { derivedStateOf { selection.value.refOrNull() } }
    val hasSelection by remember(selection) { derivedStateOf { selection.value != null } }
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

    LaunchedEffect(hasSelection) { onSelectionHandler(if (hasSelection) model else null) }

    CalendarScreen(
        title = calendarTitleText(state.title),
        todayHighlighted = state.todayState.highlighted,
        selectedView = state.selectedView?.ordinal,
        syncHint = syncHint,
        onMenu = {
            model.endSelection(EndReason.OTHER_EVENT)
            onMenu()
        },
        onToday = { if (model.onTodayClicked() == TodayAction.SCROLL_TO_NOW) axis.focusOn(nowMinute) },
        onSelectView = { model.selectView(CalendarView.entries[it]) },
        onSyncHint = onSyncHint,
        onAdd = {
            model.endSelection(EndReason.OTHER_EVENT)
            onAdd()
        },
        bottomBarHeight = bottomBarHeight,
        modifier = modifier,
    ) {
        CalendarPager(period = state.period, dragOffset = { controller.swipeOffset }) { period ->
            CalendarPage(
                period = period,
                layout = state.pages[period]?.grid,
                now = state.now,
                zone = state.zone,
                calendarNames = state.calendarNames,
                draftColor = state.draftColor,
                bottomPadding = bottomBarHeight + PLUS_BUTTON_SPACE,
                axis = axis,
                controller = controller,
                model = model,
                selection = selection,
                ghost = ghost,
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

private fun ActiveSelection?.refOrNull(): OccurrenceRef? = when (this) {
    is ActiveSelection.Event -> ref
    is ActiveSelection.Bar -> ref
    else -> null
}

private fun HapticKind.toFeedback(): HapticFeedbackType = when (this) {
    HapticKind.LONG_PRESS -> HapticFeedbackType.LongPress
    HapticKind.TICK -> HapticFeedbackType.SegmentFrequentTick
    HapticKind.DAY_CHANGE -> HapticFeedbackType.SegmentTick
}

/**
 * One page of the pager: the week pages draw from the model data, other periods are drawn by later packages. Only what
 * the page draws is passed in (not the whole state), so a pinch frame or a clock tick does not recompose the pages.
 */
@Composable
private fun CalendarPage(
    period: Period,
    layout: WeekGridLayout?,
    now: Instant,
    zone: ZoneId,
    calendarNames: Map<CalendarId, String>,
    draftColor: Int,
    bottomPadding: Dp,
    axis: TimeAxisState,
    controller: WeekGestureController,
    model: CalendarModel,
    selection: androidx.compose.runtime.State<ActiveSelection?>,
    ghost: OccurrenceRef?,
) {
    when (period) {
        is Period.WorkWeek, is Period.Week -> WeekPage(
            layout = layout,
            days = period.days,
            now = now,
            zone = zone,
            axis = axis,
            ghost = ghost,
            calendarNames = calendarNames,
            bottomPadding = bottomPadding,
            pageModifier = { geometry ->
                DisposableEffect(model, geometry) {
                    model.attachGeometry(geometry)
                    onDispose { model.detachGeometry(geometry) }
                }
                Modifier.timeGridGestures(controller, geometry)
            },
            selectionLayer = { geometry ->
                SelectionLayer(selection, geometry, draftColor, Modifier.fillMaxSize())
            },
        )
        is Period.Month, is Period.Day -> Box(Modifier.fillMaxSize())
    }
}

/** The plus button (56) and its distance to the bar (16) and to the content (16): empty space below the hours (AN-07). */
private val PLUS_BUTTON_SPACE = 72.dp

/**
 * "Serientermin ändern" (WH-05, DESIGN 5.9 / dummy `askScope`): which events of the series are changed. Only the scopes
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
        buttons = options.map { (scope, label) -> NcDialogButton(stringResource(label), { onScope(scope) }) } +
            NcDialogButton(stringResource(R.string.calendar_series_cancel), onCancel),
    )
}
