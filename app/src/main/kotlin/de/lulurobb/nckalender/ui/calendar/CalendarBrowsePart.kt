package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.viewlogic.gesture.DaySwipeMachine
import de.lulurobb.nckalender.viewlogic.gesture.GestureConfig
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.gesture.GestureResult
import de.lulurobb.nckalender.viewlogic.gesture.MonthGestureContext
import de.lulurobb.nckalender.viewlogic.gesture.MonthGestureMachine
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import de.lulurobb.nckalender.viewlogic.period.NewEventDefaults
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.YearMonth

/**
 * The gesture part of the [CalendarModel] for the month and the day view (AP-20, 9.7, GE-05 to GE-07, GE-10): it owns
 * the [MonthGestureMachine] and the [DaySwipeMachine] and applies the effects that concern data (selecting a day, opening
 * the day view, the day range that is dragged, paging); the rest (haptics, swipe offset, opening the form) goes back to
 * the Compose adapter in the [GestureResult]. A new event on one day gets the times of the plus button (GE-07, GE-06).
 * All calls come from the main thread.
 *
 * The three lambdas read the state of the model at the moment of the call: the selected day of the month, and the days
 * of the visible month that have events (GE-06).
 */
internal class CalendarBrowsePart(
    private val platform: AppPlatform,
    private val time: TimeSource,
    private val selectDay: (LocalDate) -> Unit,
    private val openDay: (LocalDate) -> Unit,
    private val pageBy: (Int) -> Unit,
    private val selectedDay: () -> LocalDate?,
    private val daysWithEvents: () -> Set<LocalDate>,
) {
    private val mutableRange = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)

    /** The days that are dragged over in the month (GE-07), null without a drag. Separate from the state: it changes while dragging. */
    val range: StateFlow<Pair<LocalDate, LocalDate>?> = mutableRange.asStateFlow()

    private val mutableEffects = MutableSharedFlow<GestureEffect>(extraBufferCapacity = 16)

    /** The effects for the screen of a cancelled touch (view change, app stop): the swipe offset goes back to zero. */
    val effects: SharedFlow<GestureEffect> = mutableEffects.asSharedFlow()

    private var month: MonthGestureMachine? = null
    private var day: DaySwipeMachine? = null
    private var configDensity = 0f

    /** One input of the month adapter, with the geometry of this very moment. [densityPx] gives the thresholds of the machine. */
    fun onMonthInput(input: GestureInput, geometry: MonthGeometry, densityPx: Float): GestureResult {
        val machine = month(densityPx)
        val context = MonthGestureContext(geometry, selectedDay(), daysWithEvents())
        return apply(machine.onInput(input, context))
    }

    /** One input of the day adapter: only the swipe to the neighbouring day is decided here (AN-19). */
    fun onDayInput(input: GestureInput, densityPx: Float): GestureResult = apply(day(densityPx).onInput(input))

    /** The month touch ends without effect on the data (view change, app stop): a running range is cleared. */
    fun cancel() {
        month?.let { for (effect in apply(it.onInput(GestureInput.Cancel, EMPTY_CONTEXT)).effects) mutableEffects.tryEmit(effect) }
        day?.let { for (effect in it.onInput(GestureInput.Cancel).effects) mutableEffects.tryEmit(effect) }
        mutableRange.value = null
    }

    /** The times of a new event on [day]: the plus button times for that day (GE-06, GE-07 one day, GE-08). */
    fun newEventOn(day: LocalDate): GestureEffect.OpenNewForm {
        val times = NewEventDefaults.plusButton(day, time.localNow(), platform.settings.value.defaultDurationMinutes)
        return GestureEffect.OpenNewForm(times.start, times.end, times.allDay)
    }

    private fun apply(result: GestureResult): GestureResult {
        val ui = ArrayList<GestureEffect>(result.effects.size)
        for (effect in result.effects) {
            when (effect) {
                is GestureEffect.SelectDay -> selectDay(effect.day)
                is GestureEffect.OpenDay -> openDay(effect.day)
                is GestureEffect.ShowDayRange -> mutableRange.value = effect.first?.let { first -> effect.last?.let { last -> first to last } }
                is GestureEffect.Page -> pageBy(effect.delta)
                is GestureEffect.OpenNewFormForDay -> ui += newEventOn(effect.day)
                else -> ui += effect
            }
        }
        return GestureResult(ui, result.consume)
    }

    private fun month(densityPx: Float): MonthGestureMachine {
        configure(densityPx)
        return month ?: MonthGestureMachine(config(densityPx)).also { month = it }
    }

    private fun day(densityPx: Float): DaySwipeMachine {
        configure(densityPx)
        return day ?: DaySwipeMachine(config(densityPx)).also { day = it }
    }

    /** A change of the display density (another screen, a changed display size) replaces the thresholds of both machines. */
    private fun configure(densityPx: Float) {
        if (densityPx == configDensity) return
        configDensity = densityPx
        month?.config = config(densityPx)
        day?.config = config(densityPx)
    }

    private fun config(densityPx: Float) = GestureConfig.fromDensity(densityPx, platform.settings.value.defaultDurationMinutes)

    private companion object {
        /** A geometry that is never asked: a cancel does not read positions. */
        val EMPTY_CONTEXT = MonthGestureContext(
            MonthGeometry(
                grid = MonthGrid.of(YearMonth.of(2000, 1), WeekStart.MONDAY),
                width = 1f,
                height = 1f,
                headerHeight = 0f,
                weekNumberWidth = 0f,
            ),
            selected = null,
            daysWithEvents = emptySet(),
        )
    }
}
