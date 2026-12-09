package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridHit
import de.lulurobb.nckalender.viewlogic.grid.GridSelection
import de.lulurobb.nckalender.viewlogic.grid.HandleEdge
import de.lulurobb.nckalender.viewlogic.grid.HandleSide
import de.lulurobb.nckalender.viewlogic.grid.LaneLayout
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import de.lulurobb.nckalender.viewlogic.period.NewEventDefaults
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

/**
 * The state machine of work week and week (9.7, GE-01 to GE-04, GE-09, GE-10, GE-12 to GE-15, AN-08).
 * It decides what a touch means; the Compose adapter only turns pointer events into [GestureInput]s and
 * [GestureEffect]s into actions. Pure: positions and times come with the input, the geometry and the zone
 * with every call, so the machine follows scrolling, zooming and paging.
 *
 * The persistent part is the draft or selection ([GestureState.selection]); the transient part is the
 * current touch. Both together implement the table of 9.7:
 * - press, then horizontal move: swipe (page), vertical move: scroll (not claimed), long press: draft,
 *   selection or bar selection;
 * - with a selection, a press on its block or handle drags at once, a sideways move never pages;
 * - a second finger zooms, also with a selection, but never while a drag is running;
 * - a selection ends by [GestureInput.EndSelection] or by a tap elsewhere and then saves a change.
 */
class WeekGestureMachine(var config: GestureConfig, draftHintDone: Boolean = false) {

    private enum class DragKind { CREATE, MOVE, HANDLE_TOP, HANDLE_BOTTOM, BAR_MOVE, BAR_START, BAR_END }

    private sealed interface Touch {
        data object Idle : Touch
        data class Pressed(val down: Offset2, val downTime: Long, val hit: GridHit) : Touch
        data class Swiping(val down: Offset2, val downTime: Long, val dx: Float) : Touch
        data object Scrolling : Touch

        /** Horizontal move with a selection: no paging (GE-10), nothing else either. */
        data object Sideways : Touch
        data object Ignored : Touch

        /** Finger on the selected block, not yet moved: a tap opens it, a move drags it. */
        data class BodyPressed(val down: Offset2, val grab: Float, val grabColumn: Int) : Touch
        data class Drag(
            val kind: DragKind,
            val down: Offset2,
            val pos: Offset2,
            val grab: Float,
            val grabColumn: Int,
            val baseFirst: Int,
            val baseLast: Int,
            val moved: Boolean,
            val m0: Float,
            val col0: Int,
        ) : Touch

        data class Pinch(val hourHeight0: Float, val scroll0: Float, val focus0: Float, val distance0: Float) : Touch
    }

    private enum class Ended { NOTHING, SINGLE, SERIES, KEPT }

    private class LastTap(val pos: Offset2, val timeMs: Long, val days: List<LocalDate>)

    private class Run(val g: GridGeometry, val zone: ZoneId) {
        val effects = ArrayList<GestureEffect>()
        var consume = false
        fun add(effect: GestureEffect) {
            effects += effect
        }
    }

    private var selection: ActiveSelection? = null
    private var touch: Touch = Touch.Idle
    private var hintDone: Boolean = draftHintDone
    private var lastTap: LastTap? = null
    private var autoSpeed: Float = 0f

    val state: GestureState
        get() = GestureState(selection, phaseOf(touch), hintDone)

    private fun phaseOf(t: Touch): TouchPhase = when (t) {
        Touch.Idle -> TouchPhase.IDLE
        is Touch.Pressed, is Touch.BodyPressed -> TouchPhase.PRESSED
        is Touch.Swiping -> TouchPhase.SWIPING
        Touch.Scrolling, Touch.Sideways -> TouchPhase.SCROLLING
        Touch.Ignored -> TouchPhase.IGNORED
        is Touch.Drag -> TouchPhase.DRAGGING
        is Touch.Pinch -> TouchPhase.PINCHING
    }

    /** Handles one input. [geometry] and [zone] are those of the moment of the input. */
    fun onInput(input: GestureInput, geometry: GridGeometry, zone: ZoneId): GestureResult {
        val r = Run(geometry, zone)
        when (input) {
            is GestureInput.Down -> down(r, input)
            is GestureInput.Move -> move(r, input.pos, input.timeMs)
            is GestureInput.Up -> up(r, input)
            is GestureInput.LongPressTimeout ->
                (touch as? Touch.Pressed)?.takeIf { input.timeMs - it.downTime >= config.longPressMs }?.let { longPress(r, it) }
            is GestureInput.ExtraPointerDown -> extraPointer(r, input)
            is GestureInput.PinchMove -> pinchMove(r, input)
            GestureInput.PinchEnd -> if (touch is Touch.Pinch) touch = Touch.Idle
            GestureInput.Cancel -> cancel(r)
            is GestureInput.Frame -> frame(r, input.timeMs)
            is GestureInput.EndSelection -> endByRequest(r, input.reason == EndReason.BACKGROUND)
            GestureInput.Resume -> resume(r)
        }
        return GestureResult(r.effects, r.consume)
    }

    // ---- touch down -------------------------------------------------------------------------------------

    private fun down(r: Run, input: GestureInput.Down) {
        if (touch !is Touch.Idle) cancel(r)
        val g = r.g
        val sel = selection
        val hit = g.hitTest(input.pos, sel?.toGridSelection(g))
        if (sel != null) {
            val handle = handleKind(sel, hit, g)
            if (handle != null) {
                val grab = when (handle) {
                    DragKind.HANDLE_TOP -> g.minuteAt(input.pos.y) - startOf(sel)
                    DragKind.HANDLE_BOTTOM -> g.minuteAt(input.pos.y) - endOf(sel)
                    else -> 0f
                }
                touch = newDrag(r, handle, input.pos, grab, g.columnAt(input.pos.x), sel)
                return
            }
            if (isSelectedBody(sel, hit)) {
                val grab = if (sel is ActiveSelection.Bar) 0f else g.minuteAt(input.pos.y) - startOf(sel)
                touch = Touch.BodyPressed(input.pos, grab, g.columnAt(input.pos.x))
                return
            }
        }
        touch = Touch.Pressed(input.pos, input.timeMs, hit)
    }

    private fun handleKind(sel: ActiveSelection, hit: GridHit, g: GridGeometry): DragKind? = when (sel) {
        is ActiveSelection.Draft -> (hit as? GridHit.DraftHandle)?.edge?.let(::edgeKind)
        is ActiveSelection.Event -> (hit as? GridHit.Handle)?.takeIf { it.ref == sel.ref }?.edge?.let(::edgeKind)
        is ActiveSelection.Bar -> (hit as? GridHit.BarHandle)?.takeIf { it.ref == sel.ref }?.let {
            when {
                it.side == HandleSide.LEFT && colOf(g, sel.firstDay) >= 0 -> DragKind.BAR_START
                it.side == HandleSide.RIGHT && colOf(g, sel.lastDay) <= g.columnCount - 1 -> DragKind.BAR_END
                else -> null
            }
        }
    }

    /** Index of [day] among the visible days; negative or beyond the last column when it lies outside them. */
    private fun colOf(g: GridGeometry, day: LocalDate): Int = ChronoUnit.DAYS.between(g.days.first(), day).toInt()

    private fun edgeKind(edge: HandleEdge): DragKind = if (edge == HandleEdge.TOP) DragKind.HANDLE_TOP else DragKind.HANDLE_BOTTOM

    private fun isSelectedBody(sel: ActiveSelection, hit: GridHit): Boolean = when (sel) {
        is ActiveSelection.Draft -> hit is GridHit.Draft
        is ActiveSelection.Event -> hit is GridHit.Event && hit.ref == sel.ref
        is ActiveSelection.Bar -> (hit is GridHit.AllDayBar && hit.ref == sel.ref) || (hit is GridHit.BarHandle && hit.ref == sel.ref)
    }

    private fun startOf(sel: ActiveSelection): Int = when (sel) {
        is ActiveSelection.Draft -> sel.startMinute
        is ActiveSelection.Event -> sel.startMinute
        is ActiveSelection.Bar -> 0
    }

    private fun endOf(sel: ActiveSelection): Int = when (sel) {
        is ActiveSelection.Draft -> sel.endMinute
        is ActiveSelection.Event -> sel.endMinute
        is ActiveSelection.Bar -> 0
    }

    private fun newDrag(
        r: Run,
        kind: DragKind,
        pos: Offset2,
        grab: Float,
        grabColumn: Int,
        sel: ActiveSelection?,
        m0: Float = 0f,
        col0: Int = 0,
    ): Touch.Drag = Touch.Drag(
        kind = kind,
        down = pos,
        pos = pos,
        grab = grab,
        grabColumn = grabColumn,
        baseFirst = (sel as? ActiveSelection.Bar)?.let { colOf(r.g, it.firstDay) } ?: 0,
        baseLast = (sel as? ActiveSelection.Bar)?.let { colOf(r.g, it.lastDay) } ?: 0,
        moved = false,
        m0 = m0,
        col0 = col0,
    )

    // ---- move -------------------------------------------------------------------------------------------

    private fun move(r: Run, pos: Offset2, timeMs: Long) {
        implicitLongPress(r, timeMs)
        when (val t = touch) {
            is Touch.Pressed -> {
                val dx = pos.x - t.down.x
                val dy = pos.y - t.down.y
                if (hypot(dx, dy) > config.touchSlopPx) {
                    if (abs(dx) > abs(dy)) {
                        if (selection != null) {
                            touch = Touch.Sideways
                        } else {
                            touch = Touch.Swiping(t.down, t.downTime, dx)
                            r.add(GestureEffect.SwipeProgress(dx))
                        }
                        r.consume = true
                    } else {
                        touch = Touch.Scrolling
                    }
                }
            }
            is Touch.Swiping -> {
                val dx = pos.x - t.down.x
                touch = t.copy(dx = dx)
                r.add(GestureEffect.SwipeProgress(dx))
                r.consume = true
            }
            Touch.Sideways -> r.consume = true
            is Touch.BodyPressed -> {
                if (hypot(pos.x - t.down.x, pos.y - t.down.y) > config.touchSlopPx) {
                    val sel = selection
                    val kind = if (sel is ActiveSelection.Bar) DragKind.BAR_MOVE else DragKind.MOVE
                    val drag = newDrag(r, kind, t.down, t.grab, t.grabColumn, sel).copy(pos = pos, moved = true)
                    touch = drag
                    r.consume = true
                    dragUpdate(r, drag)
                }
            }
            is Touch.Drag -> {
                // Creating a draft: only vertical movement counts, its column is fixed (sideways jitter must not collapse it).
                val travelled = if (t.kind == DragKind.CREATE) abs(pos.y - t.down.y) else hypot(pos.x - t.down.x, pos.y - t.down.y)
                val moved = t.moved || travelled > config.touchSlopPx
                val drag = t.copy(pos = pos, moved = moved)
                touch = drag
                r.consume = true
                dragUpdate(r, drag)
            }
            else -> Unit
        }
    }

    /** A move, up or frame after the long press time with the timer event still on its way counts as long press (no race). */
    private fun implicitLongPress(r: Run, timeMs: Long) {
        val t = touch as? Touch.Pressed ?: return
        if (timeMs - t.downTime >= config.longPressMs) longPress(r, t)
    }

    // ---- long press -------------------------------------------------------------------------------------

    private fun longPress(r: Run, p: Touch.Pressed) {
        val g = r.g
        val hit = p.hit
        val allowed = when (hit) {
            is GridHit.FreeTime -> true
            is GridHit.Event -> hit.writable
            is GridHit.AllDayBar -> hit.writable
            else -> false
        }
        if (!allowed) {
            touch = Touch.Ignored
            return
        }
        val gridEvent = (hit as? GridHit.Event)?.let { h -> g.layout.events.firstOrNull { it.ref == h.ref } }
        val gridBar = (hit as? GridHit.AllDayBar)?.let { h -> g.layout.bars.firstOrNull { it.ref == h.ref } }
        if ((hit is GridHit.Event && gridEvent == null) || (hit is GridHit.AllDayBar && gridBar == null)) {
            touch = Touch.Ignored
            return
        }
        // A long press elsewhere ends the old selection first and saves its change (a series asks its question instead).
        if (endSelection(r, background = false) == Ended.SERIES) {
            touch = Touch.Ignored
            return
        }
        r.add(GestureEffect.Haptic(HapticKind.LONG_PRESS))
        when {
            hit is GridHit.FreeTime -> {
                val col0 = g.columnAt(p.down.x)
                val drag = newDrag(r, DragKind.CREATE, p.down, 0f, 0, null, m0 = g.minuteAt(p.down.y), col0 = col0)
                touch = drag
                dragUpdate(r, drag)
            }
            gridEvent != null -> {
                val place = gridEvent.placement
                val minLength = config.minDurationMinutes
                // Minutes on the snap grid: an event not aligned to it that is dragged away and back stays unchanged.
                val start = snapInt(place.startMinute).coerceIn(0, 1440 - minLength)
                val end = maxOf(snapInt(place.endMinute), start + minLength).coerceAtMost(1440)
                val day = g.days[gridEvent.column]
                val slot = EventSlot(day, gridEvent.column, start, end, place.lane, place.laneCount)
                val sel = ActiveSelection.Event(
                    gridEvent.occurrence, slot, day, slot.column, start, end, slot.lane, slot.laneCount,
                    dragging = false, edgeMinute = null,
                )
                selection = sel
                r.add(GestureEffect.ShowSelection(sel))
                touch = newDrag(r, DragKind.MOVE, p.down, g.minuteAt(p.down.y) - start, g.columnAt(p.down.x), sel)
            }
            gridBar != null -> {
                val span = EventSpan.of(gridBar.occurrence.time, r.zone)
                val sel = ActiveSelection.Bar(
                    occurrence = gridBar.occurrence,
                    originalFirstDay = span.firstDay,
                    originalLastDay = span.lastDay,
                    firstDay = span.firstDay,
                    lastDay = span.lastDay,
                    firstColumn = colOf(g, span.firstDay),
                    lastColumn = colOf(g, span.lastDay),
                    row = gridBar.placement.row,
                    columnCount = g.columnCount,
                    minSpanDays = minSpanDays(gridBar.occurrence.time, r.zone),
                    dragging = false,
                )
                selection = sel
                r.add(GestureEffect.ShowSelection(sel))
                touch = newDrag(r, DragKind.BAR_MOVE, p.down, 0f, g.columnAt(p.down.x), sel)
            }
            else -> touch = Touch.Ignored
        }
    }

    /**
     * Least number of days a bar may be shrunk to (GE-12): 1 for an all-day bar and for a timed bar whose end time of
     * day is after its start time of day (an end at midnight counts as 24:00), else 2, so the end stays after the start.
     */
    private fun minSpanDays(time: EventTime, zone: ZoneId): Int {
        val timed = time as? EventTime.Timed ?: return 1
        val start = timed.start.atZone(zone).toLocalTime()
        val end = timed.end.atZone(zone).toLocalTime()
        val startMinute = start.hour * 60 + start.minute
        val endMinute = if (end == LocalTime.MIDNIGHT && timed.end.isAfter(timed.start)) 1440 else end.hour * 60 + end.minute
        return if (endMinute > startMinute) 1 else 2
    }

    // ---- dragging ---------------------------------------------------------------------------------------

    private fun snap(minutes: Float): Int {
        val s = config.snapMinutes
        return (floor(minutes / s + 0.5f) * s).toInt()
    }

    private fun snapInt(minutes: Int): Int = snap(minutes.toFloat())

    private fun floorSnap(minutes: Float): Int = floor(minutes / config.snapMinutes).toInt() * config.snapMinutes

    private fun ceilSnap(minutes: Float): Int = ceil(minutes / config.snapMinutes).toInt() * config.snapMinutes

    /** A minute inside the gap of a clock change does not exist: it moves to the end of the gap (03:00 on 29 March 2026). */
    private fun skipGap(day: LocalDate, minute: Int, zone: ZoneId): Int {
        if (minute !in 0 until 1440) return minute
        val local = LocalDateTime.of(day, LocalTime.of(minute / 60, minute % 60))
        val transition = zone.rules.getTransition(local) ?: return minute
        if (!transition.isGap) return minute
        val after = transition.dateTimeAfter
        return if (after.toLocalDate() == day) after.hour * 60 + after.minute else minute
    }

    private fun dragUpdate(r: Run, d: Touch.Drag) {
        val g = r.g
        val sel = selection
        val minute = g.minuteAt(d.pos.y)
        val minLength = config.minDurationMinutes
        val n = g.columnCount
        val next: ActiveSelection? = when (d.kind) {
            DragKind.CREATE -> {
                var s0: Int
                var e0: Int
                if (!d.moved) {
                    s0 = floorSnap(d.m0)
                    e0 = s0 + config.defaultDurationMinutes
                } else {
                    s0 = floorSnap(minOf(d.m0, minute))
                    e0 = ceilSnap(maxOf(d.m0, minute))
                    if (e0 <= s0) e0 = s0 + minLength
                }
                s0 = s0.coerceIn(0, 1440 - minLength)
                e0 = e0.coerceIn(s0 + minLength, 1440)
                val edge = if (d.moved) (if (minute < d.m0) s0 else e0) else null
                ActiveSelection.Draft(g.days[d.col0], d.col0, s0, e0, showHint = !hintDone, dragging = true, edgeMinute = edge)
            }
            DragKind.MOVE -> when {
                !d.moved -> null
                sel is ActiveSelection.Event -> {
                    val dur = sel.endMinute - sel.startMinute
                    val column = g.columnAt(d.pos.x)
                    val day = g.days[column]
                    val start = skipGap(day, snap(minute - d.grab).coerceIn(0, maxOf(0, 1440 - dur)), r.zone)
                    sel.copy(
                        day = day, column = column, startMinute = start, endMinute = minOf(1440, start + dur),
                        lane = 0, laneCount = 1, dragging = true, edgeMinute = start, pendingTime = null,
                    )
                }
                sel is ActiveSelection.Draft -> {
                    val dur = sel.endMinute - sel.startMinute
                    val column = g.columnAt(d.pos.x)
                    val start = snap(minute - d.grab).coerceIn(0, maxOf(0, 1440 - dur))
                    sel.copy(day = g.days[column], column = column, startMinute = start, endMinute = start + dur, dragging = true, edgeMinute = start)
                }
                else -> null
            }
            DragKind.HANDLE_TOP -> when {
                !d.moved -> null
                sel is ActiveSelection.Event -> {
                    val start = skipGap(sel.day, snap(minute - d.grab).coerceIn(0, maxOf(0, sel.endMinute - minLength)), r.zone)
                    sel.copy(startMinute = minOf(start, sel.endMinute - minLength).coerceAtLeast(0), lane = 0, laneCount = 1, dragging = true, edgeMinute = start, pendingTime = null)
                }
                sel is ActiveSelection.Draft -> {
                    val start = snap(minute - d.grab).coerceIn(0, maxOf(0, sel.endMinute - minLength))
                    sel.copy(startMinute = start, dragging = true, edgeMinute = start)
                }
                else -> null
            }
            DragKind.HANDLE_BOTTOM -> when {
                !d.moved -> null
                sel is ActiveSelection.Event -> {
                    val lowest = minOf(1440, sel.startMinute + minLength)
                    val end = maxOf(lowest, skipGap(sel.day, snap(minute - d.grab).coerceIn(lowest, 1440), r.zone))
                    sel.copy(endMinute = end, lane = 0, laneCount = 1, dragging = true, edgeMinute = end, pendingTime = null)
                }
                sel is ActiveSelection.Draft -> {
                    val end = snap(minute - d.grab).coerceIn(minOf(1440, sel.startMinute + minLength), 1440)
                    sel.copy(endMinute = end, dragging = true, edgeMinute = end)
                }
                else -> null
            }
            DragKind.BAR_MOVE -> if (sel is ActiveSelection.Bar && d.moved) {
                val minShift = if (d.baseFirst >= 0) -d.baseFirst else 0
                val maxShift = if (d.baseLast <= n - 1) n - 1 - d.baseLast else 0
                val shift = (g.columnAt(d.pos.x) - d.grabColumn).coerceIn(minShift, maxShift)
                barAt(g, sel, d.baseFirst + shift, d.baseLast + shift)
            } else {
                null
            }
            DragKind.BAR_START -> if (sel is ActiveSelection.Bar && d.moved) {
                // The edge moves by the columns the finger travelled since it grabbed the handle, wherever in the handle area that was.
                val lastColumn = colOf(g, sel.lastDay)
                val highest = maxOf(0, lastColumn - (sel.minSpanDays - 1))
                val first = (d.baseFirst + g.columnAt(d.pos.x) - d.grabColumn).coerceIn(0, highest)
                barAt(g, sel, first, lastColumn)
            } else {
                null
            }
            DragKind.BAR_END -> if (sel is ActiveSelection.Bar && d.moved) {
                val firstColumn = colOf(g, sel.firstDay)
                val lowest = firstColumn + sel.minSpanDays - 1
                val last = maxOf(lowest, minOf(n - 1, d.baseLast + g.columnAt(d.pos.x) - d.grabColumn))
                barAt(g, sel, firstColumn, last)
            } else {
                null
            }
        }
        if (next != null) publish(r, sel, next)
        updateAutoScroll(r, d)
    }

    /** The bar with first and last column given in the columns of the current geometry; the days follow from them. */
    private fun barAt(g: GridGeometry, sel: ActiveSelection.Bar, first: Int, last: Int): ActiveSelection.Bar =
        sel.copy(
            firstDay = g.days.first().plusDays(first.toLong()),
            lastDay = g.days.first().plusDays(last.toLong()),
            firstColumn = first,
            lastColumn = last,
            dragging = true,
            pendingTime = null,
        )

    /** Stores the new selection and gives the haptic tick of GE-14 when the snapped position changed. */
    private fun publish(r: Run, previous: ActiveSelection?, next: ActiveSelection) {
        selection = next
        if (previous != null) {
            val kind = hapticFor(previous, next)
            if (kind != null) r.add(GestureEffect.Haptic(kind))
        }
        if (previous != next) r.add(GestureEffect.ShowSelection(next))
    }

    private fun hapticFor(a: ActiveSelection, b: ActiveSelection): HapticKind? = when {
        a is ActiveSelection.Draft && b is ActiveSelection.Draft ->
            if (a.day != b.day) {
                HapticKind.DAY_CHANGE
            } else if (a.startMinute != b.startMinute || a.endMinute != b.endMinute) {
                HapticKind.TICK
            } else {
                null
            }
        a is ActiveSelection.Event && b is ActiveSelection.Event ->
            if (a.day != b.day) {
                HapticKind.DAY_CHANGE
            } else if (a.startMinute != b.startMinute || a.endMinute != b.endMinute) {
                HapticKind.TICK
            } else {
                null
            }
        a is ActiveSelection.Bar && b is ActiveSelection.Bar ->
            if (a.firstDay != b.firstDay || a.lastDay != b.lastDay) HapticKind.DAY_CHANGE else null
        else -> null
    }

    /** Auto-scroll runs only for a moved finger that drags a time block (GE-13); bars scroll nothing. */
    private fun updateAutoScroll(r: Run, d: Touch.Drag) {
        val timeDrag = d.kind == DragKind.CREATE || d.kind == DragKind.MOVE || d.kind == DragKind.HANDLE_TOP || d.kind == DragKind.HANDLE_BOTTOM
        setAutoScroll(r, if (timeDrag && d.moved) AutoScroll.speed(d.pos.y, r.g, config) else 0f)
    }

    private fun setAutoScroll(r: Run, speed: Float) {
        if (speed != autoSpeed) {
            autoSpeed = speed
            r.add(GestureEffect.AutoScroll(speed))
        }
    }

    private fun frame(r: Run, timeMs: Long) {
        implicitLongPress(r, timeMs)
        val d = touch as? Touch.Drag ?: return
        // The finger stands still but the content moved under it: the same position now means another minute.
        dragUpdate(r, d)
        r.consume = true
    }

    // ---- up and cancel ----------------------------------------------------------------------------------

    private fun up(r: Run, input: GestureInput.Up) {
        // The Up position counts like a last move (a flick or a drag that arrives as Down and Up only).
        if (touch is Touch.Pressed || touch is Touch.BodyPressed || touch is Touch.Drag) move(r, input.pos, input.timeMs)
        implicitLongPress(r, input.timeMs)
        when (val t = touch) {
            is Touch.Pressed -> {
                touch = Touch.Idle
                tap(r, t, input)
            }
            is Touch.BodyPressed -> {
                touch = Touch.Idle
                lastTap = null
                selectionTap(r)
            }
            is Touch.Swiping -> {
                touch = Touch.Idle
                lastTap = null
                r.add(GestureEffect.SwipeProgress(0f))
                val delta = PageSwipe.delta(input.pos.x - t.down.x, input.timeMs - t.downTime, config)
                if (delta != 0) r.add(GestureEffect.Page(delta))
                r.consume = true
            }
            is Touch.Drag -> {
                touch = Touch.Idle
                lastTap = null
                finishDrag(r)
                r.consume = true
            }
            Touch.Scrolling, Touch.Sideways, Touch.Ignored -> {
                touch = Touch.Idle
                lastTap = null
            }
            is Touch.Pinch -> touch = Touch.Idle
            Touch.Idle -> Unit
        }
    }

    /** The system cancelled the touch: a swipe settles back, a drag ends where it is, the selection stays. */
    private fun cancel(r: Run) {
        when (touch) {
            is Touch.Swiping -> r.add(GestureEffect.SwipeProgress(0f))
            is Touch.Drag -> finishDrag(r)
            else -> Unit
        }
        touch = Touch.Idle
    }

    /** The drag is over: stop auto-scroll, the block settles (original lane when unchanged, else full width). */
    private fun finishDrag(r: Run) {
        setAutoScroll(r, 0f)
        val sel = selection ?: return
        val settled: ActiveSelection = when (sel) {
            is ActiveSelection.Draft -> sel.copy(dragging = false, edgeMinute = null)
            is ActiveSelection.Event -> {
                val pending = pendingTimeOf(r, sel)
                val laid = relayout(r, sel.ref, pending).events.firstOrNull { it.ref == sel.ref }?.placement
                sel.copy(
                    lane = laid?.lane ?: 0,
                    laneCount = laid?.laneCount ?: 1,
                    dragging = false,
                    edgeMinute = null,
                    pendingTime = pending,
                )
            }
            is ActiveSelection.Bar -> {
                val pending = pendingTimeOf(r, sel)
                val laid = relayout(r, sel.ref, pending).bars.firstOrNull { it.ref == sel.ref }?.placement
                sel.copy(row = laid?.row ?: sel.row, dragging = false, pendingTime = pending)
            }
        }
        if (settled != sel) {
            selection = settled
            r.add(GestureEffect.ShowSelection(settled))
        }
    }

    /**
     * The layout of the visible days with the selected occurrence at its pending time: after the release the lanes
     * apply again, nothing may hide another event (AN-10, 9.7).
     */
    private fun relayout(r: Run, ref: OccurrenceRef, pending: EventTime?): WeekGridLayout {
        val g = r.g
        val occurrences = g.layout.events.map { it.occurrence } + g.layout.bars.map { it.occurrence }
        val minVisual = LaneLayout.minVisualMinutes(g.metrics.minBlockHeight, g.hourHeight)
        return WeekGridLayout.build(g.days, occurrences, r.zone, minVisual, if (pending != null) mapOf(ref to pending) else emptyMap())
    }

    // ---- tap --------------------------------------------------------------------------------------------

    private fun tap(r: Run, p: Touch.Pressed, up: GestureInput.Up) {
        if (selection != null) {
            // GE-01, GE-04: any tap elsewhere only ends the selection (and saves a change).
            lastTap = null
            endSelection(r, background = false)
            r.consume = true
            return
        }
        when (val hit = p.hit) {
            is GridHit.Event -> {
                lastTap = null
                r.add(GestureEffect.OpenDetail(hit.ref))
                r.consume = true
            }
            is GridHit.AllDayBar -> {
                lastTap = null
                r.add(GestureEffect.OpenDetail(hit.ref))
                r.consume = true
            }
            is GridHit.FreeTime -> freeTap(r, hit, up)
            else -> lastTap = null
        }
    }

    /** First tap on free time does nothing but is remembered; a second one close in time and place opens the form (GE-15). */
    private fun freeTap(r: Run, hit: GridHit.FreeTime, up: GestureInput.Up) {
        val previous = lastTap
        val days = r.g.days
        if (previous != null &&
            previous.days == days &&
            (up.timeMs - previous.timeMs) in 0..config.doubleTapMs &&
            hypot(up.pos.x - previous.pos.x, up.pos.y - previous.pos.y) <= config.doubleTapSlopPx
        ) {
            lastTap = null
            val times = NewEventDefaults.atMinute(hit.day, hit.minute, config.defaultDurationMinutes)
            r.add(GestureEffect.OpenNewForm(times.start, times.end, allDay = false))
            r.consume = true
        } else {
            lastTap = LastTap(up.pos, up.timeMs, days)
        }
    }

    /** Tap on the selected block without moving (GE-02, GE-04). */
    private fun selectionTap(r: Run) {
        val sel = selection ?: return
        when (sel) {
            is ActiveSelection.Draft -> {
                selection = null
                r.add(GestureEffect.ShowSelection(null))
                val day = sel.day
                val start = day.atStartOfDay().plusMinutes(sel.startMinute.toLong())
                val end = day.atStartOfDay().plusMinutes(minOf(sel.endMinute, 1439).toLong())
                if (!hintDone) {
                    hintDone = true
                    r.add(GestureEffect.DraftHintDone)
                }
                r.add(GestureEffect.OpenNewForm(start, end, allDay = false))
            }
            is ActiveSelection.Event -> openAfterEnd(r, sel.ref)
            is ActiveSelection.Bar -> openAfterEnd(r, sel.ref)
        }
        r.consume = true
    }

    private fun openAfterEnd(r: Run, ref: OccurrenceRef) {
        // A recurring change asks its question first (WH-05) and does not open the detail view.
        if (endSelection(r, background = false) != Ended.SERIES) r.add(GestureEffect.OpenDetail(ref))
    }

    // ---- ending a selection -----------------------------------------------------------------------------

    private fun endByRequest(r: Run, background: Boolean) {
        val t = touch
        if (t is Touch.Swiping) r.add(GestureEffect.SwipeProgress(0f))
        if (t is Touch.Drag) finishDrag(r)
        touch = Touch.Idle
        lastTap = null
        endSelection(r, background)
    }

    /**
     * Ends the draft or selection. A draft is dropped without asking; an unchanged selection just ends; a
     * changed one is committed. In the background a changed recurring event keeps its selection and change
     * until [GestureInput.Resume] (14.1 Nr. 5).
     */
    private fun endSelection(r: Run, background: Boolean): Ended {
        val sel = selection ?: return Ended.NOTHING
        val commit: GestureEffect? = when (sel) {
            is ActiveSelection.Draft -> null
            is ActiveSelection.Event -> if (sel.changed) pendingTimeOf(r, sel)?.let { commitEffect(sel.occurrence, it) } else null
            is ActiveSelection.Bar -> if (sel.changed) pendingTimeOf(r, sel)?.let { commitEffect(sel.occurrence, it) } else null
        }
        val recurring = when (sel) {
            is ActiveSelection.Event -> sel.occurrence.isRecurring
            is ActiveSelection.Bar -> sel.occurrence.isRecurring
            is ActiveSelection.Draft -> false
        }
        if (commit != null && recurring && background) return Ended.KEPT
        selection = null
        r.add(GestureEffect.ShowSelection(null))
        if (commit == null) return Ended.NOTHING
        r.add(commit)
        return if (recurring) Ended.SERIES else Ended.SINGLE
    }

    private fun commitEffect(occurrence: de.lulurobb.nckalender.model.Occurrence, newTime: EventTime): GestureEffect =
        GestureEffect.CommitChange(occurrence.ref, newTime, occurrence.isRecurring, occurrence.time)

    private fun resume(r: Run) {
        val sel = selection
        val pending = (sel is ActiveSelection.Event && sel.changed) || (sel is ActiveSelection.Bar && sel.changed)
        if (pending) endSelection(r, background = false)
    }

    // ---- new times of a committed change ---------------------------------------------------------------

    /**
     * The time that would be saved for a changed event, from the dates and minutes stored in the selection (never from
     * the current geometry). A pure move keeps the elapsed duration, a handle drag keeps the untouched instant exactly
     * and rebuilds only the changed edge. Null when nothing changed or when the result would not have its end after its
     * start (then the original stays).
     */
    private fun pendingTimeOf(r: Run, sel: ActiveSelection.Event): EventTime? {
        if (!sel.changed) return null
        val old = sel.occurrence.time as? EventTime.Timed ?: return null
        val slot = sel.original
        val pureMove = sel.endMinute - sel.startMinute == slot.endMinute - slot.startMinute
        val startKept = sel.day == slot.day && sel.startMinute == slot.startMinute
        val endKept = sel.day == slot.day && sel.endMinute == slot.endMinute
        val start: Instant
        val end: Instant
        if (pureMove) {
            start = instantAt(sel.day, sel.startMinute, r.zone)
            end = start.plus(Duration.between(old.start, old.end))
        } else {
            start = if (startKept) old.start else instantAt(sel.day, sel.startMinute, r.zone)
            end = if (endKept) old.end else instantAt(sel.day, sel.endMinute, r.zone)
        }
        if (!endAfterStart(start, end, old)) return null
        return EventTime.Timed(start, end, old.zoneId)
    }

    /** Whole days only (GE-09, GE-12); the edge that was not touched keeps its instant, a pure move keeps the elapsed duration. */
    private fun pendingTimeOf(r: Run, sel: ActiveSelection.Bar): EventTime? {
        if (!sel.changed) return null
        val dStart = ChronoUnit.DAYS.between(sel.originalFirstDay, sel.firstDay)
        val dEnd = ChronoUnit.DAYS.between(sel.originalLastDay, sel.lastDay)
        return when (val old = sel.occurrence.time) {
            is EventTime.AllDay -> {
                val start = old.start.plusDays(dStart)
                EventTime.AllDay(start, maxOf(start, old.endInclusive.plusDays(dEnd)))
            }
            is EventTime.Timed -> {
                val start: Instant
                val end: Instant
                if (dStart == dEnd) {
                    start = old.start.atZone(r.zone).plusDays(dStart).toInstant()
                    end = start.plus(Duration.between(old.start, old.end))
                } else {
                    start = if (dStart == 0L) old.start else old.start.atZone(r.zone).plusDays(dStart).toInstant()
                    end = if (dEnd == 0L) old.end else old.end.atZone(r.zone).plusDays(dEnd).toInstant()
                }
                if (endAfterStart(start, end, old)) EventTime.Timed(start, end, old.zoneId) else null
            }
        }
    }

    /** Safety net: the end lies after the start; an original without length may stay without length. */
    private fun endAfterStart(start: Instant, end: Instant, old: EventTime.Timed): Boolean =
        if (old.end.isAfter(old.start)) end.isAfter(start) else !end.isBefore(start)

    /** Wall clock [minute] of [day] (1440 is the midnight that ends the day) as an instant in [zone]. */
    private fun instantAt(day: LocalDate, minute: Int, zone: ZoneId): Instant =
        LocalDateTime.of(day, LocalTime.MIDNIGHT).plusMinutes(minute.toLong()).atZone(zone).toInstant()

    // ---- pinch ------------------------------------------------------------------------------------------

    private fun extraPointer(r: Run, input: GestureInput.ExtraPointerDown) {
        if (touch is Touch.Drag) return // zoom is ignored while dragging (9.7)
        if (touch is Touch.Swiping) r.add(GestureEffect.SwipeProgress(0f))
        lastTap = null
        val g = r.g
        val focus = (input.first.y + input.second.y) / 2f - g.gridTop
        touch = Touch.Pinch(g.hourHeight, g.scrollY, focus, PinchZoom.distance(input.first, input.second))
        r.consume = true
    }

    private fun pinchMove(r: Run, input: GestureInput.PinchMove) {
        val t = touch as? Touch.Pinch ?: return
        val g = r.g
        val distance = PinchZoom.distance(input.first, input.second)
        val h = PinchZoom.hourHeight(t.hourHeight0, t.distance0, distance, g.viewportHeight, config.minHourHeightPx, config.maxHourHeightPx)
        val focus = (input.first.y + input.second.y) / 2f - g.gridTop
        val scroll = PinchZoom.scrollFor(t.hourHeight0, h, t.scroll0, t.focus0, focus, g.viewportHeight, g.metrics.bottomPadding)
        r.add(GestureEffect.Zoom(h, scroll, focus))
        r.consume = true
    }
}

/**
 * The selection in the form [GridGeometry.hitTest] wants, derived from its dates; null when it lies outside the
 * visible days (then nothing is hit as part of it).
 */
private fun ActiveSelection.toGridSelection(g: GridGeometry): GridSelection? {
    val n = g.columnCount
    fun col(day: LocalDate): Int = ChronoUnit.DAYS.between(g.days.first(), day).toInt()
    return when (this) {
        is ActiveSelection.Draft -> col(day).takeIf { it in 0 until n }?.let { GridSelection.Draft(it, startMinute, endMinute) }
        is ActiveSelection.Event -> col(day).takeIf { it in 0 until n }?.let { GridSelection.Event(ref, it, startMinute, endMinute, lane, laneCount) }
        is ActiveSelection.Bar -> {
            val first = col(firstDay)
            val last = col(lastDay)
            if (last < 0 || first > n - 1) null else GridSelection.Bar(ref, first.coerceAtLeast(0), last.coerceAtMost(n - 1), row)
        }
    }
}
