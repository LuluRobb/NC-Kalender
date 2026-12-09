package de.lulurobb.nckalender.viewlogic.period

import java.time.LocalDate

/** What the "Heute" button does when tapped (GE-11). */
enum class TodayAction {
    /** Today is not in the view: jump to the period that contains it. */
    GO_TO_TODAY,

    /** Today is in the view: scroll the time axis to the current time, in the day view to the now marker. */
    SCROLL_TO_NOW,
}

/**
 * State of the "Heute" button (GE-11): highlighted in the accent colour only when today is not visible,
 * otherwise pale but still tappable.
 */
data class TodayState(val todayVisible: Boolean) {

    val highlighted: Boolean get() = !todayVisible

    val action: TodayAction get() = if (todayVisible) TodayAction.SCROLL_TO_NOW else TodayAction.GO_TO_TODAY

    companion object {
        /**
         * In the work week on a Saturday or Sunday the Monday-to-Friday week of the current ISO week counts as
         * the period that contains today (the button is pale and scrolls to the current time).
         */
        fun of(period: Period, today: LocalDate): TodayState {
            if (period is Period.WorkWeek) return TodayState(period.monday == Periods.mondayOf(today))
            return TodayState(Periods.contains(period, today))
        }
    }
}
