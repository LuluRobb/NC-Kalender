package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * What the recurrence screen shows and edits (WH-01 to WH-04, WH-07, DESIGN 5.10). [frequency] null means "Nie"; with
 * [custom] set it means a rule the form cannot express (shown as "Benutzerdefiniert", kept untouched, WH-07).
 */
data class RecurrenceState(
    val frequency: Frequency? = null,
    val interval: Int = 1,
    /** WEEKLY only: the chosen weekdays, never empty then. */
    val weekdays: Set<DayOfWeek> = emptySet(),
    /** MONTHLY only. */
    val monthly: MonthlyMode = MonthlyMode.ByMonthDay,
    val end: RecurrenceEnd = RecurrenceEnd.Never,
    /** The raw rule of a rule the form cannot express; set only while [frequency] is null and the user has not chosen a new rule. */
    val custom: String? = null,
) {
    val isCustom: Boolean get() = frequency == null && custom != null

    /** The rule as the platform takes it, null for "Nie" and for a custom rule. */
    fun toSpec(): RecurrenceSpec? = frequency?.let {
        RecurrenceSpec(
            frequency = it,
            interval = interval,
            weekdays = if (it == Frequency.WEEKLY) weekdays else emptySet(),
            monthlyMode = if (it == Frequency.MONTHLY) monthly else MonthlyMode.ByMonthDay,
            end = end,
        )
    }

    companion object {
        /** The state of a rule as the platform delivers it (the detail view summarises it; weekdays may be empty). */
        fun of(spec: RecurrenceSpec): RecurrenceState = RecurrenceState(
            frequency = spec.frequency,
            interval = spec.interval,
            weekdays = spec.weekdays,
            monthly = spec.monthlyMode,
            end = spec.end,
        )
    }
}

/** One radio row of the monthly choice (WH-03): by date, by the n-th weekday, by the last weekday. */
enum class MonthlyOption { DATE, NTH, LAST }

/** The three end rows (WH-04). */
enum class EndKind { NEVER, UNTIL, COUNT }

/**
 * State holder of the recurrence screen (9.1, WH-01 to WH-04, WH-07). It works on the start date of the form: the
 * weekday, the day of the month and the n-th weekday of the options come from it, and [setStart] keeps the rule
 * consistent when the form moves the event. The form owns one instance for its whole life, so the recurrence screen
 * above the form edits the same state ("Fertig" just goes back).
 *
 * What the form saves ([choice]): a rule that was not touched stays [RecurrenceChoice.Unchanged] (WH-07: a custom
 * rule or a rule with details the form does not show is never rewritten by accident); a rule the user changed is
 * written as [RecurrenceChoice.Set], "Nie" on a series as [RecurrenceChoice.None].
 */
class RecurrenceModel(start: LocalDate) {

    private var startDate: LocalDate = start
    private var initial: RecurrenceState = RecurrenceState()
    private val mutableState = MutableStateFlow(RecurrenceState())

    val state: StateFlow<RecurrenceState> = mutableState.asStateFlow()

    /** The start date the options are derived from. */
    val start: LocalDate get() = startDate

    /** True when the event was a series before the form opened (it is the original that can be removed with "Nie"). */
    var wasSeries: Boolean = false
        private set

    /** Loads the recurrence the form starts with; the user's changes are measured against it. */
    fun load(info: RecurrenceInfo, start: LocalDate) {
        startDate = start
        wasSeries = info !is RecurrenceInfo.None
        initial = when (info) {
            RecurrenceInfo.None -> RecurrenceState()
            is RecurrenceInfo.Custom -> RecurrenceState(custom = info.rule)
            is RecurrenceInfo.Representable -> fromSpec(info.spec)
        }
        mutableState.value = initial
    }

    /** Takes a recurrence the user set before the form opened (a prefilled form): it counts as a change. */
    fun loadSpec(spec: RecurrenceSpec, start: LocalDate) {
        startDate = start
        wasSeries = false
        initial = RecurrenceState()
        mutableState.value = fromSpec(spec)
    }

    private fun fromSpec(spec: RecurrenceSpec): RecurrenceState = RecurrenceState(
        frequency = spec.frequency,
        interval = spec.interval.coerceIn(MIN_INTERVAL, MAX_INTERVAL),
        weekdays = if (spec.frequency == Frequency.WEEKLY) spec.weekdays.ifEmpty { setOf(startDate.dayOfWeek) } else emptySet(),
        monthly = if (spec.frequency == Frequency.MONTHLY) spec.monthlyMode else MonthlyMode.ByMonthDay,
        end = spec.end,
    )

    /** The form moved the start date: weekday and n-th weekday of the rule follow it (the dummy's `normRrule`). */
    fun setStart(date: LocalDate) {
        val old = startDate
        startDate = date
        mutableState.update { state ->
            var next = state
            if (state.frequency == Frequency.WEEKLY && state.weekdays == setOf(old.dayOfWeek)) {
                next = next.copy(weekdays = setOf(date.dayOfWeek))
            }
            val mode = state.monthly
            if (state.frequency == Frequency.MONTHLY && mode is MonthlyMode.ByNthWeekday) {
                next = next.copy(monthly = normalizedNth(mode.nth))
            }
            // An end date before the new start would leave no occurrence: it moves to the start day (like [setUntil]).
            val end = state.end
            if (state.frequency != null && end is RecurrenceEnd.Until && end.date.isBefore(date)) {
                next = next.copy(end = RecurrenceEnd.Until(date))
            }
            next
        }
    }

    /** The n-th weekday mode for the current start date; the "last" choice stays while the date is in the last week. */
    private fun normalizedNth(nth: Int): MonthlyMode.ByNthWeekday {
        val position = nthOfMonth(startDate)
        val last = isLastWeek(startDate)
        val resolved = when {
            nth == LAST && last -> LAST
            // A rule of the 5th weekday stays that while the start is a 5th weekday (a 5th is not the same as the last).
            nth == MAX_NTH && position == MAX_NTH -> MAX_NTH
            position > MAX_NTH_OFFERED -> LAST
            else -> position
        }
        return MonthlyMode.ByNthWeekday(resolved, startDate.dayOfWeek)
    }

    // ---- Repeat ----

    /** Chooses "Nie", "Täglich", ... A different frequency starts a fresh rule like the dummy; the same one changes nothing. */
    fun setFrequency(frequency: Frequency?) {
        mutableState.update { state ->
            when {
                frequency == state.frequency && !state.isCustom -> state
                frequency == null -> RecurrenceState()
                else -> RecurrenceState(
                    frequency = frequency,
                    weekdays = if (frequency == Frequency.WEEKLY) setOf(startDate.dayOfWeek) else emptySet(),
                )
            }
        }
    }

    fun setInterval(value: Int) = mutableState.update { if (it.frequency == null) it else it.copy(interval = value.coerceIn(MIN_INTERVAL, MAX_INTERVAL)) }

    fun stepInterval(delta: Int) = setInterval(mutableState.value.interval + delta)

    /** Toggles a weekday of a weekly rule; at least one stays selected. */
    fun toggleWeekday(day: DayOfWeek) {
        mutableState.update { state ->
            if (state.frequency != Frequency.WEEKLY) return@update state
            val next = if (day in state.weekdays) state.weekdays - day else state.weekdays + day
            if (next.isEmpty()) state else state.copy(weekdays = next)
        }
    }

    // ---- Monthly ----

    /**
     * The radio rows of the monthly choice for the start date: by date; by n-th weekday up to the 4th (or the 5th, while the rule
     * is one); by the last weekday in the last week.
     */
    fun monthlyOptions(state: RecurrenceState = mutableState.value): List<MonthlyOption> = buildList {
        add(MonthlyOption.DATE)
        val mode = state.monthly
        val fifth = mode is MonthlyMode.ByNthWeekday && mode.nth == MAX_NTH
        if (nthOfMonth(startDate) <= MAX_NTH_OFFERED || fifth) add(MonthlyOption.NTH)
        if (isLastWeek(startDate)) add(MonthlyOption.LAST)
    }

    /** The option the current monthly mode stands for. */
    fun selectedMonthly(state: RecurrenceState = mutableState.value): MonthlyOption = when (val mode = state.monthly) {
        MonthlyMode.ByMonthDay -> MonthlyOption.DATE
        is MonthlyMode.ByNthWeekday -> if (mode.nth == LAST) MonthlyOption.LAST else MonthlyOption.NTH
    }

    fun setMonthly(option: MonthlyOption) {
        val nth = nthOfMonth(startDate)
        val mode = when (option) {
            MonthlyOption.DATE -> MonthlyMode.ByMonthDay
            MonthlyOption.NTH -> MonthlyMode.ByNthWeekday(nth.coerceAtMost(MAX_NTH_OFFERED), startDate.dayOfWeek)
            MonthlyOption.LAST -> MonthlyMode.ByNthWeekday(LAST, startDate.dayOfWeek)
        }
        mutableState.update { if (it.frequency == Frequency.MONTHLY) it.copy(monthly = mode) else it }
    }

    // ---- End ----

    fun endKind(state: RecurrenceState = mutableState.value): EndKind = when (state.end) {
        RecurrenceEnd.Never -> EndKind.NEVER
        is RecurrenceEnd.Until -> EndKind.UNTIL
        is RecurrenceEnd.Count -> EndKind.COUNT
    }

    /** Chooses an end row. "Am" starts 60 days after the start (two years for a yearly rule), "Nach" at 10, like the dummy. */
    fun setEndKind(kind: EndKind) {
        mutableState.update { state ->
            if (state.frequency == null || endKind(state) == kind) return@update state
            val end = when (kind) {
                EndKind.NEVER -> RecurrenceEnd.Never
                EndKind.UNTIL -> RecurrenceEnd.Until(defaultUntil(startDate, state.frequency))
                EndKind.COUNT -> RecurrenceEnd.Count(DEFAULT_COUNT)
            }
            state.copy(end = end)
        }
    }

    /** The last day of the recurrence; a day before the start counts as the start day. */
    fun setUntil(date: LocalDate) {
        mutableState.update { if (it.frequency == null) it else it.copy(end = RecurrenceEnd.Until(maxOf(date, startDate))) }
    }

    fun setCount(value: Int) {
        mutableState.update { if (it.frequency == null) it else it.copy(end = RecurrenceEnd.Count(value.coerceIn(MIN_COUNT, MAX_COUNT))) }
    }

    fun stepCount(delta: Int) {
        val end = mutableState.value.end
        if (end is RecurrenceEnd.Count) setCount(end.n + delta)
    }

    // ---- Result ----

    /** True when the user changed the rule compared to what the form opened with. */
    val changed: Boolean get() = mutableState.value != initial

    /** The recurrence as the form shows it now. */
    fun info(): RecurrenceInfo {
        val state = mutableState.value
        return when {
            state.isCustom -> RecurrenceInfo.Custom(requireNotNull(state.custom))
            else -> state.toSpec()?.let { RecurrenceInfo.Representable(it) } ?: RecurrenceInfo.None
        }
    }

    /**
     * What the platform gets (WH-07): an untouched rule is [RecurrenceChoice.Unchanged] for an existing event and
     * [RecurrenceChoice.None] for a new one; a changed rule is [RecurrenceChoice.Set], "Nie" is [RecurrenceChoice.None].
     */
    fun choice(newEvent: Boolean): RecurrenceChoice {
        if (!changed) return if (newEvent) toChoice(mutableState.value) else RecurrenceChoice.Unchanged
        return toChoice(mutableState.value)
    }

    private fun toChoice(state: RecurrenceState): RecurrenceChoice =
        state.toSpec()?.let { RecurrenceChoice.Set(it) } ?: RecurrenceChoice.None

    /**
     * True when saving removes a series: it was one and the user chose "Nie". The platform then drops the changed single
     * occurrences of it (decision of the owner), so the form warns before saving.
     */
    fun removesSeries(state: RecurrenceState = mutableState.value): Boolean = wasSeries && changed && state.frequency == null && !state.isCustom

    companion object {
        const val MIN_INTERVAL = 1
        const val MAX_INTERVAL = 99
        const val MIN_COUNT = 1
        const val MAX_COUNT = 999
        const val DEFAULT_COUNT = 10
        const val DEFAULT_UNTIL_DAYS = 60L
        const val DEFAULT_UNTIL_YEARLY_DAYS = 730L

        /** The end date "Am" starts with: 60 days after [start], two years for a yearly rule. */
        fun defaultUntil(start: LocalDate, frequency: Frequency?): LocalDate =
            start.plusDays(if (frequency == Frequency.YEARLY) DEFAULT_UNTIL_YEARLY_DAYS else DEFAULT_UNTIL_DAYS)

        /** The weekday of the last week of the month ([MonthlyMode.ByNthWeekday.nth]). */
        const val LAST = -1

        private const val DAYS_PER_WEEK = 7
        private const val MAX_NTH_OFFERED = 4
        private const val MAX_NTH = 5

        /** The n-th (1..5) of an n-th weekday rule, or [LAST]; null for a rule by date. */
        fun nthOf(mode: MonthlyMode): Int? = (mode as? MonthlyMode.ByNthWeekday)?.nth

        /** The n-th weekday of the month [date] is: the 9th of a month is at most the 2nd of its weekday. */
        fun nthOfMonth(date: LocalDate): Int = (date.dayOfMonth - 1) / DAYS_PER_WEEK + 1

        /** Whether no later date with the same weekday is in the month. */
        fun isLastWeek(date: LocalDate): Boolean = date.dayOfMonth + DAYS_PER_WEEK > date.lengthOfMonth()
    }
}

/**
 * The summary line of a rule (WH-01 to WH-04): "Jede Woche am Montag und Donnerstag, bis 9. Dez. 2026". A custom rule
 * reads "Benutzerdefiniert", no rule "Keine Wiederholung".
 */
class RecurrenceTexts(private val source: TextSource, private val dates: DateTexts) {

    fun summary(state: RecurrenceState, start: LocalDate): String {
        val frequency = state.frequency
            ?: return source.string(if (state.isCustom) R.string.rec_sum_custom else R.string.rec_sum_none)
        val base = base(state, frequency, start)
        return when (val end = state.end) {
            RecurrenceEnd.Never -> base
            is RecurrenceEnd.Until -> source.string(R.string.rec_sum_until, base, dates.numericDate(end.date))
            is RecurrenceEnd.Count -> source.string(R.string.rec_sum_count, base, end.n)
        }
    }

    private fun base(state: RecurrenceState, frequency: Frequency, start: LocalDate): String {
        val n = state.interval
        return when (frequency) {
            Frequency.DAILY -> if (n == 1) source.string(R.string.rec_sum_daily) else source.string(R.string.rec_sum_daily_n, n)
            Frequency.WEEKLY -> {
                val days = weekdayList(state.weekdays.ifEmpty { setOf(start.dayOfWeek) })
                if (n == 1) source.string(R.string.rec_sum_weekly, days) else source.string(R.string.rec_sum_weekly_n, n, days)
            }
            Frequency.MONTHLY -> {
                val on = monthlyPhrase(state.monthly, start)
                if (n == 1) source.string(R.string.rec_sum_monthly, on) else source.string(R.string.rec_sum_monthly_n, n, on)
            }
            Frequency.YEARLY -> {
                val on = source.string(R.string.rec_sum_yearly_date, start.dayOfMonth, dates.monthLong(start.monthValue))
                if (n == 1) source.string(R.string.rec_sum_yearly, on) else source.string(R.string.rec_sum_yearly_n, n, on)
            }
        }
    }

    /** "Montag", "Montag und Donnerstag", "Montag, Mittwoch und Freitag"; the week order is Monday first. */
    private fun weekdayList(days: Set<DayOfWeek>): String {
        val names = days.sortedBy { it.value }.map { dates.weekdayLong(it) }
        if (names.size == 1) return names[0]
        val front = names.dropLast(1).reduce { a, b -> source.string(R.string.rec_sum_list_comma, a, b) }
        return source.string(R.string.rec_sum_list_and, front, names.last())
    }

    /** "15." or "zweiten Dienstag" or "letzten Freitag". */
    private fun monthlyPhrase(mode: MonthlyMode, start: LocalDate): String = when (mode) {
        MonthlyMode.ByMonthDay -> source.string(R.string.rec_sum_monthly_date, start.dayOfMonth)
        is MonthlyMode.ByNthWeekday -> source.string(R.string.rec_sum_monthly_nth, ordinal(mode.nth), dates.weekdayLong(mode.day))
    }

    /** The dative ordinal of [nth]: 1..5, or -1 for the last ("ersten" ... "fünften", "letzten"). */
    fun ordinal(nth: Int): String {
        val names = source.array(R.array.event_ordinals)
        return if (nth == RecurrenceModel.LAST) names[names.size - 1] else names[(nth - 1).coerceIn(0, names.size - 2)]
    }
}
