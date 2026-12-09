package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.grid.Offset2
import de.lulurobb.nckalender.viewlogic.instant
import de.lulurobb.nckalender.viewlogic.occurrence
import de.lulurobb.nckalender.viewlogic.ref
import de.lulurobb.nckalender.viewlogic.allDay
import de.lulurobb.nckalender.viewlogic.timed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Bars of the all-day strip (GE-09, GE-12), pinch (AN-08) and auto-scroll (GE-13) of the week machine. */
class WeekGestureBarAndZoomTest {

    private fun bar(rig: WeekRig): ActiveSelection.Bar = assertIs<ActiveSelection.Bar>(rig.selection)

    private fun commit(effects: List<GestureEffect>): GestureEffect.CommitChange =
        assertIs<GestureEffect.CommitChange>(effects.single { it is GestureEffect.CommitChange })

    private val barRig get() = WeekRig(WeekRig.defaultEvents + WeekRig.trip + WeekRig.seriesBar + WeekRig.lockedBar)

    /** The all-day strip row 0 lies between y 56 and 74. */
    private val barY = 65f

    // ---- bars -------------------------------------------------------------------------------------------

    @Test
    fun `GE-09 a long press on a writable bar selects it with handles and allows moving at once`() {
        val rig = barRig
        rig.down(rig.x(1), barY, 0)
        val result = rig.timeout(400)
        val selected = bar(rig)
        assertEquals(listOf(GestureEffect.Haptic(HapticKind.LONG_PRESS), GestureEffect.ShowSelection(selected)), result.effects)
        assertEquals(1, selected.firstColumn)
        assertEquals(2, selected.lastColumn)
        assertEquals(0, selected.row)
        assertTrue(selected.hasStartHandle && selected.hasEndHandle)
        assertFalse(selected.changed)
    }

    @Test
    fun `GE-09 dragging moves the bar by whole days only within the visible days`() {
        val rig = barRig
        rig.longPress(rig.x(1), barY)
        rig.take()
        val move = rig.move(rig.x(2), barY, 450)
        assertEquals(listOf(GestureEffect.Haptic(HapticKind.DAY_CHANGE)), move.effects.filterIsInstance<GestureEffect.Haptic>())
        assertEquals(2, bar(rig).firstColumn)
        assertEquals(3, bar(rig).lastColumn)
        assertTrue(bar(rig).dragging)
        rig.move(rig.x(4), barY, 500)
        assertEquals(3, bar(rig).firstColumn)
        assertEquals(4, bar(rig).lastColumn)
        rig.move(-100f, barY, 550)
        assertEquals(0, bar(rig).firstColumn)
        assertEquals(1, bar(rig).lastColumn)
    }

    @Test
    fun `GE-09 the saved all-day event moves by whole days with its length unchanged`() {
        val rig = barRig
        rig.longPress(rig.x(1), barY)
        rig.move(rig.x(2), barY, 450)
        rig.up(rig.x(2), barY, 500)
        val end = rig.send(GestureInput.EndSelection(EndReason.BACK))
        val change = commit(end.effects)
        assertEquals(ref(5), change.ref)
        assertEquals(EventTime.AllDay(date(2026, 12, 9), date(2026, 12, 10)), change.newTime)
        assertFalse(change.isRecurring)
    }

    @Test
    fun `GE-09 a timed multi-day bar keeps its times of day when moved`() {
        val over = occurrence(10, timed(instant(2026, 12, 8, 22), instant(2026, 12, 9, 2)), title = "Night")
        val rig = WeekRig(listOf(WeekRig.meeting, over))
        rig.longPress(rig.x(1), barY)
        rig.move(rig.x(2), barY, 450)
        rig.up(rig.x(2), barY, 500)
        val time = assertIs<EventTime.Timed>(commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects).newTime)
        assertEquals(instant(2026, 12, 9, 22), time.start)
        assertEquals(instant(2026, 12, 10, 2), time.end)
    }

    @Test
    fun `GE-12 the right handle changes the end day`() {
        val rig = barRig
        rig.longPress(rig.x(1), barY)
        rig.up(rig.x(1), barY, 450)
        rig.take()
        rig.down(345f, barY, 1000)
        assertEquals(TouchPhase.DRAGGING, rig.phase)
        rig.move(rig.x(4), barY, 1050)
        assertEquals(1, bar(rig).firstColumn)
        assertEquals(4, bar(rig).lastColumn)
        rig.up(rig.x(4), barY, 1100)
        val change = commit(rig.send(GestureInput.EndSelection(EndReason.TAP_OUTSIDE)).effects)
        assertEquals(EventTime.AllDay(date(2026, 12, 8), date(2026, 12, 11)), change.newTime)
    }

    @Test
    fun `GE-12 the left handle changes the start day`() {
        val rig = barRig
        rig.longPress(rig.x(1), barY)
        rig.up(rig.x(1), barY, 450)
        rig.down(155f, barY, 1000)
        rig.move(20f, barY, 1050)
        assertEquals(0, bar(rig).firstColumn)
        assertEquals(2, bar(rig).lastColumn)
        rig.up(20f, barY, 1100)
        val change = commit(rig.send(GestureInput.EndSelection(EndReason.TAP_OUTSIDE)).effects)
        assertEquals(EventTime.AllDay(date(2026, 12, 7), date(2026, 12, 9)), change.newTime)
    }

    @Test
    fun `GE-12 at least one day stays when a handle is dragged across the other one`() {
        val rig = barRig
        rig.longPress(rig.x(1), barY)
        rig.up(rig.x(1), barY, 450)
        rig.down(345f, barY, 1000)
        rig.move(rig.x(0), barY, 1050)
        assertEquals(1, bar(rig).firstColumn)
        assertEquals(1, bar(rig).lastColumn)
        rig.up(rig.x(0), barY, 1100)
        val change = commit(rig.send(GestureInput.EndSelection(EndReason.TAP_OUTSIDE)).effects)
        assertEquals(EventTime.AllDay(date(2026, 12, 8), date(2026, 12, 8)), change.newTime)
    }

    @Test
    fun `GE-12 a one-day series bar can be pulled over several days and saves with the series flag`() {
        val rig = barRig
        rig.longPress(rig.x(3), barY)
        rig.up(rig.x(3), barY, 450)
        // the bar spans x 350 to 450, the right handle area is centred on its right edge
        rig.down(445f, barY, 1000)
        rig.move(rig.x(4), barY, 1050)
        rig.up(rig.x(4), barY, 1100)
        val change = commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects)
        assertEquals(EventTime.AllDay(date(2026, 12, 10), date(2026, 12, 11)), change.newTime)
        assertTrue(change.isRecurring)
    }

    @Test
    fun `TE-14 a long press on a read-only bar does nothing`() {
        val rig = barRig
        assertEquals(GestureResult.NONE, rig.longPress(rig.x(4), barY))
        assertNull(rig.selection)
        assertEquals(TouchPhase.IGNORED, rig.phase)
    }

    @Test
    fun `GE-09 an unchanged bar is not saved and a tap on it opens the detail view`() {
        val rig = barRig
        rig.longPress(rig.x(1), barY)
        rig.up(rig.x(1), barY, 450)
        rig.take()
        val tap = rig.tap(rig.x(1), barY, 1000)
        assertEquals(listOf(GestureEffect.ShowSelection(null), GestureEffect.OpenDetail(ref(5))), tap.effects)
    }

    @Test
    fun `GE-09 a bar that continues before the visible days has no start handle and moves only inside`() {
        val before = occurrence(11, allDay(date(2026, 12, 4), date(2026, 12, 8)), title = "Long trip")
        val rig = WeekRig(listOf(WeekRig.meeting, before))
        rig.longPress(rig.x(0), barY)
        val selected = bar(rig)
        assertEquals(-3, selected.firstColumn)
        assertEquals(1, selected.lastColumn)
        assertFalse(selected.hasStartHandle)
        assertTrue(selected.hasEndHandle)
        rig.up(rig.x(0), barY, 450)
        // the left edge is no handle: pressing there and dragging moves the bar to the right, not further left
        rig.down(55f, barY, 1000)
        rig.move(rig.x(1), barY, 1050)
        assertEquals(-2, bar(rig).firstColumn)
        assertEquals(2, bar(rig).lastColumn)
        rig.move(-100f, barY, 1100)
        assertEquals(-3, bar(rig).firstColumn)
        assertEquals(1, bar(rig).lastColumn)
        rig.move(9999f, barY, 1150)
        assertEquals(0, bar(rig).firstColumn)
        assertEquals(4, bar(rig).lastColumn)
    }

    @Test
    fun `GE-13 dragging a bar never scrolls the time axis`() {
        val rig = WeekRig(WeekRig.defaultEvents + WeekRig.trip, scrollY = 300f, viewport = 600f)
        rig.longPress(rig.x(1), barY)
        val move = rig.move(rig.x(2), 640f, 450)
        assertTrue(move.effects.none { it is GestureEffect.AutoScroll })
    }

    // ---- pinch (AN-08) ----------------------------------------------------------------------------------

    private val a0 = Offset2(200f, 300f)
    private val b0 = Offset2(200f, 400f)

    private fun pinchRig(): WeekRig = WeekRig(listOf(WeekRig.meeting), scrollY = 300f, viewport = 600f)

    @Test
    fun `AN-08 spreading two fingers zooms and keeps the point between them where it is`() {
        val rig = pinchRig()
        rig.down(a0.x, a0.y, 0)
        val start = rig.send(GestureInput.ExtraPointerDown(a0, b0, 10))
        assertTrue(start.consume)
        assertEquals(TouchPhase.PINCHING, rig.phase)
        val move = rig.send(GestureInput.PinchMove(Offset2(200f, 250f), Offset2(200f, 450f)))
        // fingers twice as far apart: 60 becomes 120; focus 294 below the top of the axis
        val zoom = assertIs<GestureEffect.Zoom>(move.effects.single())
        assertEquals(120f, zoom.hourHeightPx, 0.001f)
        assertEquals(894f, zoom.scrollY, 0.01f)
        assertEquals(294f, zoom.focusY, 0.001f)
        assertTrue(move.consume)
    }

    @Test
    fun `AN-08 the hour height stays between 14 dp and 160 dp, and 24 hours never get smaller than the viewport`() {
        val rig = pinchRig()
        rig.down(a0.x, a0.y, 0)
        rig.send(GestureInput.ExtraPointerDown(a0, b0, 10))
        val big = rig.send(GestureInput.PinchMove(Offset2(200f, -400f), Offset2(200f, 1100f)))
        assertEquals(160f, assertIs<GestureEffect.Zoom>(big.effects.single()).hourHeightPx, 0.001f)
        val small = rig.send(GestureInput.PinchMove(Offset2(200f, 349f), Offset2(200f, 351f)))
        val zoom = assertIs<GestureEffect.Zoom>(small.effects.single())
        // 600 / 24 = 25 is above 14
        assertEquals(25f, zoom.hourHeightPx, 0.001f)
        assertEquals(0f, zoom.scrollY, 0.001f)
    }

    @Test
    fun `AN-08 a selection stays when the second finger zooms`() {
        val rig = pinchRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.up(rig.x(1), rig.y(10, 30), 450)
        val before = rig.selection
        rig.take()
        rig.down(rig.x(3), rig.y(8), 1000)
        rig.send(GestureInput.ExtraPointerDown(Offset2(rig.x(3), rig.y(8)), Offset2(rig.x(3), rig.y(8) + 100f), 1010))
        val move = rig.send(GestureInput.PinchMove(Offset2(rig.x(3), rig.y(8) - 50f), Offset2(rig.x(3), rig.y(8) + 150f)))
        assertTrue(move.effects.single() is GestureEffect.Zoom)
        rig.send(GestureInput.PinchEnd)
        assertEquals(before, rig.selection)
        assertEquals(TouchPhase.IDLE, rig.phase)
        assertEquals(GestureResult.NONE, rig.up(rig.x(3), rig.y(8), 1100))
        assertEquals(before, rig.selection)
    }

    @Test
    fun `AN-08 a draft stays when the second finger zooms`() {
        val rig = pinchRig()
        rig.longPress(rig.x(0), rig.y(10))
        rig.up(rig.x(0), rig.y(10), 450)
        val before = rig.selection
        rig.down(rig.x(3), rig.y(8), 1000)
        rig.send(GestureInput.ExtraPointerDown(Offset2(rig.x(3), rig.y(8)), Offset2(rig.x(3), rig.y(8) + 100f), 1010))
        assertEquals(before, rig.selection)
        assertNotNull(rig.selection)
    }

    @Test
    fun `AN-08 the second finger is ignored while a drag is running`() {
        val rig = pinchRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.move(rig.x(1), rig.y(11, 30), 450)
        val extra = rig.send(GestureInput.ExtraPointerDown(a0, b0, 500))
        assertEquals(GestureResult.NONE, extra)
        assertEquals(TouchPhase.DRAGGING, rig.phase)
        assertEquals(GestureResult.NONE, rig.send(GestureInput.PinchMove(Offset2(0f, 0f), Offset2(0f, 500f))))
        assertEquals(660, assertIs<ActiveSelection.Event>(rig.selection).startMinute)
    }

    @Test
    fun `AN-08 a second finger before the long press time cancels the long press`() {
        val rig = pinchRig()
        rig.down(rig.x(0), rig.y(10), 0)
        rig.send(GestureInput.ExtraPointerDown(Offset2(rig.x(0), rig.y(10)), Offset2(rig.x(0), rig.y(10) + 80f), 100))
        assertEquals(GestureResult.NONE, rig.timeout(400))
        assertNull(rig.selection)
        assertEquals(TouchPhase.PINCHING, rig.phase)
    }

    @Test
    fun `AN-08 a second finger during a swipe settles the page without paging`() {
        val rig = pinchRig()
        rig.down(rig.x(2), rig.y(8), 0)
        rig.move(rig.x(2) - 100f, rig.y(8), 50)
        val extra = rig.send(GestureInput.ExtraPointerDown(Offset2(rig.x(2) - 100f, rig.y(8)), Offset2(rig.x(2), rig.y(8)), 60))
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), extra.effects)
        val end = rig.send(GestureInput.PinchEnd)
        assertEquals(GestureResult.NONE, end)
        assertEquals(GestureResult.NONE, rig.up(rig.x(2) - 100f, rig.y(8), 200))
    }

    // ---- auto-scroll (GE-13) ----------------------------------------------------------------------------

    private fun scrollRig(): WeekRig = WeekRig(listOf(WeekRig.meeting), scrollY = 300f, viewport = 600f)

    @Test
    fun `GE-13 near the bottom edge dragging scrolls faster the closer the finger is, and stops when it leaves`() {
        val rig = scrollRig()
        rig.longPress(rig.x(0), 400f)
        rig.take()
        val near = rig.move(rig.x(0), 640f, 450)
        val speed = assertIs<GestureEffect.AutoScroll>(near.effects.single { it is GestureEffect.AutoScroll }).pxPerSecond
        assertEquals(60f * (1f - 16f / 56f), speed, 0.01f)
        val nearer = rig.move(rig.x(0), 654f, 480)
        assertTrue(assertIs<GestureEffect.AutoScroll>(nearer.effects.single { it is GestureEffect.AutoScroll }).pxPerSecond > speed)
        val away = rig.move(rig.x(0), 400f, 520)
        assertEquals(GestureEffect.AutoScroll(0f), away.effects.single { it is GestureEffect.AutoScroll })
    }

    @Test
    fun `GE-13 near the top edge dragging scrolls up`() {
        val rig = scrollRig()
        rig.longPress(rig.x(0), 400f)
        val near = rig.move(rig.x(0), 60f, 450)
        val speed = assertIs<GestureEffect.AutoScroll>(near.effects.single { it is GestureEffect.AutoScroll }).pxPerSecond
        assertEquals(-60f * (1f - 4f / 56f), speed, 0.01f)
    }

    @Test
    fun `GE-13 releasing the finger stops the scrolling`() {
        val rig = scrollRig()
        rig.longPress(rig.x(0), 400f)
        rig.move(rig.x(0), 640f, 450)
        val up = rig.up(rig.x(0), 640f, 500)
        assertEquals(GestureEffect.AutoScroll(0f), up.effects.single { it is GestureEffect.AutoScroll })
    }

    @Test
    fun `GE-13 there is no scrolling at the end of the axis or for a finger that has not moved`() {
        val rig = scrollRig()
        rig.scrollY = rig.geometry().maxScrollY
        rig.longPress(rig.x(0), 400f)
        assertTrue(rig.move(rig.x(0), 650f, 450).effects.none { it is GestureEffect.AutoScroll })
        val still = scrollRig()
        val result = still.longPress(still.x(0), 640f)
        assertTrue(result.effects.none { it is GestureEffect.AutoScroll })
    }

    @Test
    fun `GE-13 a frame follows the content that moved under the held finger`() {
        val rig = scrollRig()
        rig.longPress(rig.x(0), 400f)
        rig.move(rig.x(0), 640f, 450)
        assertEquals(885, assertIs<ActiveSelection.Draft>(rig.selection).endMinute)
        rig.scrollY = 360f
        val frame = rig.send(GestureInput.Frame(480))
        assertTrue(frame.consume)
        val draft = assertIs<ActiveSelection.Draft>(rig.selection)
        assertEquals(630, draft.startMinute)
        assertEquals(945, draft.endMinute)
        assertTrue(frame.effects.contains(GestureEffect.Haptic(HapticKind.TICK)))
    }

    @Test
    fun `GE-13 a frame without a drag does nothing`() {
        val rig = scrollRig()
        assertEquals(GestureResult.NONE, rig.send(GestureInput.Frame(10)))
    }

    @Test
    fun `GE-13 dragging a selected event near the edge scrolls too`() {
        val rig = scrollRig()
        rig.longPress(rig.x(1), rig.y(10, 30) )
        val move = rig.move(rig.x(1), 640f, 450)
        assertTrue(move.effects.any { it is GestureEffect.AutoScroll })
    }
}
