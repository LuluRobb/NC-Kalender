package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.viewlogic.BERLIN
import de.lulurobb.nckalender.viewlogic.allDay
import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.LaneLayout
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.occurrence
import de.lulurobb.nckalender.viewlogic.onDay
import java.time.LocalDate

/**
 * Test rig for the week machine: density 1, five columns of 100 px (Monday 7 to Friday 11 December 2026,
 * moved by [weekShift] weeks), hour height 60, an hour column of 50 px. Builds the geometry fresh for every
 * input from the current [scrollY], [hourHeight] and [viewport], like the adapter does.
 */
class WeekRig(
    var occurrences: List<Occurrence> = defaultEvents,
    var scrollY: Float = 0f,
    var viewport: Float = 1500f,
    var hourHeight: Float = 60f,
    hintDone: Boolean = false,
    defaultDuration: Int = 60,
) {
    var weekShift = 0

    /** First of the five visible days before [weekShift]; Thursday 26 March 2026 puts the clock change into view. */
    var firstDay: LocalDate = date(2026, 12, 7)
    val metrics: GridMetrics = GridMetrics.fromDensity(1f)
    val machine = WeekGestureMachine(GestureConfig.fromDensity(1f, defaultDuration), hintDone)
    val log = ArrayList<GestureEffect>()

    val days: List<LocalDate> get() = (0..4).map { firstDay.plusDays(it + 7L * weekShift) }

    fun geometry(): GridGeometry {
        val minVisual = LaneLayout.minVisualMinutes(metrics.minBlockHeight, hourHeight)
        return GridGeometry(WeekGridLayout.build(days, occurrences, BERLIN, minVisual), metrics, 550f, viewport, hourHeight, scrollY)
    }

    /** Centre x of day column [col]. */
    fun x(col: Int): Float = 100f + 100f * col

    /** Screen y of [hour]:[minute] with the current scroll and layout. */
    fun y(hour: Int, minute: Int = 0): Float = geometry().yOfMinute(hour * 60f + minute)

    fun send(input: GestureInput): GestureResult {
        val result = machine.onInput(input, geometry(), BERLIN)
        log += result.effects
        return result
    }

    fun down(x: Float, y: Float, t: Long = 0) = send(GestureInput.Down(Offset2(x, y), t))
    fun move(x: Float, y: Float, t: Long) = send(GestureInput.Move(Offset2(x, y), t))
    fun up(x: Float, y: Float, t: Long) = send(GestureInput.Up(Offset2(x, y), t))
    fun timeout(t: Long = 400) = send(GestureInput.LongPressTimeout(t))

    /** Press, wait for the long press timer, no move. Returns the result of the timer. */
    fun longPress(x: Float, y: Float, t0: Long = 0): GestureResult {
        down(x, y, t0)
        return timeout(t0 + 400)
    }

    /** A quick tap. Returns the result of the Up. */
    fun tap(x: Float, y: Float, t0: Long = 0): GestureResult {
        down(x, y, t0)
        return up(x, y, t0 + 50)
    }

    val selection: ActiveSelection? get() = machine.state.selection
    val phase: TouchPhase get() = machine.state.phase

    /** Effects since the last call. */
    fun take(): List<GestureEffect> {
        val copy = log.toList()
        log.clear()
        return copy
    }

    companion object {
        val monday: LocalDate = date(2026, 12, 7)
        val tuesday: LocalDate = date(2026, 12, 8)
        val wednesday: LocalDate = date(2026, 12, 9)
        val thursday: LocalDate = date(2026, 12, 10)
        val friday: LocalDate = date(2026, 12, 11)

        /** Writable event on Tuesday 10:00 to 12:00. */
        val meeting: Occurrence = onDay(1, tuesday, 10 to 0, 12 to 0, "Meeting")

        /** Read-only event (calendar rights or invitation) on Wednesday. */
        val locked: Occurrence = onDay(2, wednesday, 10 to 0, 12 to 0, "Locked", readOnly = true)

        /** Recurring event on Thursday 14:00 to 15:00. */
        val series: Occurrence = onDay(3, thursday, 14 to 0, 15 to 0, "Series", recurring = true)

        /** Writable all-day bar Tuesday to Wednesday. */
        val trip: Occurrence = occurrence(5, allDay(tuesday, wednesday), title = "Trip")

        /** Read-only one-day bar on Friday. */
        val lockedBar: Occurrence = occurrence(6, allDay(friday), title = "Holiday", readOnly = true)

        /** Recurring one-day bar on Thursday. */
        val seriesBar: Occurrence = occurrence(7, allDay(thursday), title = "Weekly", recurring = true)

        val defaultEvents: List<Occurrence> = listOf(meeting, locked, series)
    }
}
