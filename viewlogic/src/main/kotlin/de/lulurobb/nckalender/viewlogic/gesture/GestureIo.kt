package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import java.time.LocalDate
import java.time.LocalDateTime

/** Why a selection or draft ends (GE-01, GE-03, 9.7). */
enum class EndReason { BACK, TAP_OUTSIDE, OTHER_EVENT, VIEW_CHANGE, BACKGROUND }

/** Haptic feedback kinds (GE-14). */
enum class HapticKind { LONG_PRESS, TICK, DAY_CHANGE }

/**
 * Input of the machines. The Compose adapter translates pointer events into these; every event that has a
 * time carries it, the machines never read a clock. Positions are pixels in the coordinate system of
 * [de.lulurobb.nckalender.viewlogic.grid.GridGeometry] (week) or MonthGeometry (month).
 */
sealed interface GestureInput {
    data class Down(val pos: Offset2, val timeMs: Long) : GestureInput
    data class Move(val pos: Offset2, val timeMs: Long) : GestureInput
    data class Up(val pos: Offset2, val timeMs: Long) : GestureInput

    /** The long press timer of the adapter fired (400 ms after Down without leaving the slop). */
    data class LongPressTimeout(val timeMs: Long) : GestureInput

    /** A second finger touched down: [first] is where the first finger is now, [second] the new finger. */
    data class ExtraPointerDown(val first: Offset2, val second: Offset2, val timeMs: Long) : GestureInput

    /** Both fingers moved while pinching. */
    data class PinchMove(val first: Offset2, val second: Offset2) : GestureInput

    /** One of the two fingers lifted: the pinch is over, the other finger does nothing more. */
    data object PinchEnd : GestureInput

    /** The system cancelled the touch (pointer cancel). */
    data object Cancel : GestureInput

    /** A frame during auto-scroll or while the geometry changes under a held finger (GE-13). */
    data class Frame(val timeMs: Long) : GestureInput

    data class EndSelection(val reason: EndReason) : GestureInput

    /** The app is back in the foreground: a pending series change asks its question now (14.1 Nr. 5). */
    data object Resume : GestureInput
}

/** What the adapter must do (9.7). */
sealed interface GestureEffect {
    data class Haptic(val kind: HapticKind) : GestureEffect

    /** The page follows the finger by [dx] pixels (the adapter damps it to 40 %, 9.6); 0 ends the swipe without paging. */
    data class SwipeProgress(val dx: Float) : GestureEffect

    /** Switch to the next ([delta] 1) or previous (-1) period (GE-10). Comes after `SwipeProgress(0f)`. */
    data class Page(val delta: Int) : GestureEffect

    /** New hour height and scroll offset of the time axis after a pinch (AN-08); the focus point stays put. */
    data class Zoom(val hourHeightPx: Float, val scrollY: Float, val focusY: Float) : GestureEffect

    /** Scroll the time axis by this many pixels per second (negative = up); 0 stops (GE-13). */
    data class AutoScroll(val pxPerSecond: Float) : GestureEffect

    /** Draw this draft or selection, or none (GE-02, GE-03, GE-09, GE-12). */
    data class ShowSelection(val selection: ActiveSelection?) : GestureEffect

    /** Highlight the days from [first] to [last] while dragging in the month (GE-07); null clears. */
    data class ShowDayRange(val first: LocalDate?, val last: LocalDate?) : GestureEffect

    /** Open the detail view (GE-04). */
    data class OpenDetail(val ref: OccurrenceRef) : GestureEffect

    /** Open the form for a new event with these times (GE-02, GE-07, GE-15). */
    data class OpenNewForm(val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean) : GestureEffect

    /** Open the form for a new event on [day] with the plus button times (GE-06, GE-07 one day); needs the clock of the app. */
    data class OpenNewFormForDay(val day: LocalDate) : GestureEffect

    /** Month: select this day (GE-05). */
    data class SelectDay(val day: LocalDate) : GestureEffect

    /** Month: open the day view of this day (GE-06). */
    data class OpenDay(val day: LocalDate) : GestureEffect

    /**
     * Save a changed event or bar (GE-03, GE-09). With [isRecurring] the app asks the series question once
     * (WH-05) and "Abbrechen" simply keeps the old state, then shows "Termin geändert" with undo.
     */
    data class CommitChange(val ref: OccurrenceRef, val newTime: EventTime, val isRecurring: Boolean) : GestureEffect

    /** The hint "Tippen zum Anlegen" was used: the form was opened from a draft once, persist it (GE-02). */
    data object DraftHintDone : GestureEffect
}

/** Effects in order plus whether the machine claims the event: the adapter then calls `consume()` (9.7). */
data class GestureResult(val effects: List<GestureEffect>, val consume: Boolean) {
    companion object {
        val NONE = GestureResult(emptyList(), false)
    }
}

/** Coarse phase of the touch, for the adapter and for tests. */
enum class TouchPhase { IDLE, PRESSED, SCROLLING, SWIPING, DRAGGING, PINCHING, IGNORED }

/** A block of the original layout of an event, to detect "no change" and to restore its lane. */
data class EventSlot(val column: Int, val startMinute: Int, val endMinute: Int, val lane: Int, val laneCount: Int)

/**
 * A draft or selection (GE-02, GE-03, GE-09). The same objects are the machine state and the payload of
 * [GestureEffect.ShowSelection]. While [dragging] a block has the full column width (9.7, DESIGN 7).
 */
sealed interface ActiveSelection {

    /** A new event not yet saved. [showHint] shows "Tippen zum Anlegen". [edgeMinute] is the dragged edge for the time pill. */
    data class Draft(
        val column: Int,
        val startMinute: Int,
        val endMinute: Int,
        val showHint: Boolean,
        val dragging: Boolean,
        val edgeMinute: Int?,
    ) : ActiveSelection

    /** An event of the time axis with handles on its top and bottom edge. */
    data class Event(
        val occurrence: Occurrence,
        val original: EventSlot,
        val column: Int,
        val startMinute: Int,
        val endMinute: Int,
        val lane: Int,
        val laneCount: Int,
        val dragging: Boolean,
        val edgeMinute: Int?,
    ) : ActiveSelection {
        val ref: OccurrenceRef get() = occurrence.ref
        val changed: Boolean
            get() = column != original.column || startMinute != original.startMinute || endMinute != original.endMinute
    }

    /**
     * A bar of the all-day strip with handles left and right. Columns are indexes of the visible days and may
     * lie outside them when the event continues past the visible days.
     */
    data class Bar(
        val occurrence: Occurrence,
        val originalFirst: Int,
        val originalLast: Int,
        val firstColumn: Int,
        val lastColumn: Int,
        val row: Int,
        val columnCount: Int,
        val dragging: Boolean,
    ) : ActiveSelection {
        val ref: OccurrenceRef get() = occurrence.ref
        val changed: Boolean get() = firstColumn != originalFirst || lastColumn != originalLast

        /** The handle on the left edge exists only when the bar starts on a visible day. */
        val hasStartHandle: Boolean get() = firstColumn >= 0
        val hasEndHandle: Boolean get() = lastColumn <= columnCount - 1
    }
}

/** State of a week machine for the adapter and tests. */
data class GestureState(
    val selection: ActiveSelection?,
    val phase: TouchPhase,
    val draftHintDone: Boolean,
) {
    val hasSelection: Boolean get() = selection != null
}
