package de.lulurobb.nckalender.model.event

import java.time.DayOfWeek
import java.time.LocalDate

/** Repeat unit of a recurrence the form can express (WH-01). */
enum class Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }

/** How a monthly recurrence picks its day. */
sealed interface MonthlyMode {
    /** Same day of the month as the start. */
    data object ByMonthDay : MonthlyMode

    /** For example the second Tuesday: [nth] 1..5, or -1 for the last. */
    data class ByNthWeekday(val nth: Int, val day: DayOfWeek) : MonthlyMode
}

/** When a recurrence stops. */
sealed interface RecurrenceEnd {
    data object Never : RecurrenceEnd

    /** Last day with an occurrence, inclusive. */
    data class Until(val date: LocalDate) : RecurrenceEnd

    data class Count(val n: Int) : RecurrenceEnd
}

/** A recurrence the form can express and write back without loss. */
data class RecurrenceSpec(
    val frequency: Frequency,
    val interval: Int = 1,
    /** WEEKLY only; empty = the weekday of the start. */
    val weekdays: Set<DayOfWeek> = emptySet(),
    /** MONTHLY only. */
    val monthlyMode: MonthlyMode = MonthlyMode.ByMonthDay,
    val end: RecurrenceEnd = RecurrenceEnd.Never,
)

/** What the source of an event says about repetition. */
sealed interface RecurrenceInfo {
    data object None : RecurrenceInfo

    /** The rule fits [RecurrenceSpec], so the form may edit it. */
    data class Representable(val spec: RecurrenceSpec) : RecurrenceInfo

    /** A rule the form cannot express; [rule] is the raw RRULE value and stays untouched (WH-07). */
    data class Custom(val rule: String) : RecurrenceInfo
}

/** What the form wants to do with the recurrence when saving. */
sealed interface RecurrenceChoice {
    data object Unchanged : RecurrenceChoice
    data object None : RecurrenceChoice
    data class Set(val spec: RecurrenceSpec) : RecurrenceChoice
}

/** Which part of a series a change or deletion applies to (WH-05, WH-06). */
enum class SeriesScope { THIS, THIS_AND_FOLLOWING, ALL }
