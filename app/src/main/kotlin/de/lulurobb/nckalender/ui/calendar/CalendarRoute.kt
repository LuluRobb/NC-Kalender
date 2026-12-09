package de.lulurobb.nckalender.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import de.lulurobb.nckalender.model.settings.CalendarView
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.ui.calendar.week.TimeAxisState
import de.lulurobb.nckalender.ui.calendar.week.WeekPage
import de.lulurobb.nckalender.ui.calendar.week.rememberTimeAxisState
import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.TodayAction

/**
 * Collects the [CalendarModel] and draws the main view (9.1: Route between Model and Screen). The work week and the
 * week use [WeekPage]; the month and the day view come with their own package and show an empty page until then.
 * Not wired into the app yet (AP-22a does that): [onMenu], [onAdd] and the sync hint come from the caller.
 */
@Composable
fun CalendarRoute(
    model: CalendarModel,
    syncHint: SyncHint?,
    onMenu: () -> Unit,
    onSyncHint: () -> Unit,
    onAdd: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val state by model.state.collectAsState()
    val nowMinute = state.now.atZone(state.zone).let { it.hour * 60 + it.minute }
    val axis = rememberTimeAxisState(state.hourHeightDp, nowMinute)
    SideEffect { axis.setHourHeight(state.hourHeightDp) }

    CalendarScreen(
        title = calendarTitleText(state.title),
        todayHighlighted = state.todayState.highlighted,
        selectedView = state.selectedView?.ordinal,
        syncHint = syncHint,
        onMenu = onMenu,
        onToday = { if (model.onTodayClicked() == TodayAction.SCROLL_TO_NOW) axis.focusOn(nowMinute) },
        onSelectView = { model.selectView(CalendarView.entries[it]) },
        onSyncHint = onSyncHint,
        onAdd = onAdd,
        bottomBarHeight = bottomBarHeight,
        modifier = modifier,
    ) {
        CalendarPager(period = state.period) { period ->
            CalendarPage(period, state, axis)
        }
    }
}

/** One page of the pager: the week pages draw from the model state, other periods are drawn by later packages. */
@Composable
private fun CalendarPage(period: Period, state: CalendarState, axis: TimeAxisState) {
    when (period) {
        is Period.WorkWeek, is Period.Week -> WeekPage(
            layout = state.pages[period]?.grid,
            days = period.days,
            now = state.now,
            zone = state.zone,
            axis = axis,
        )
        is Period.Month, is Period.Day -> Box(Modifier.fillMaxSize())
    }
}
