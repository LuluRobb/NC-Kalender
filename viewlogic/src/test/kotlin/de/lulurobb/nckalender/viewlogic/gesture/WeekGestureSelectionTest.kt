package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.instant
import de.lulurobb.nckalender.viewlogic.onDay
import de.lulurobb.nckalender.viewlogic.ref
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Draft, selection with handles, dragging, ending and saving (9.7, GE-02, GE-03, GE-13, GE-14, TE-14). */
class WeekGestureSelectionTest {

    private fun draft(rig: WeekRig): ActiveSelection.Draft = assertIs<ActiveSelection.Draft>(rig.selection)
    private fun event(rig: WeekRig): ActiveSelection.Event = assertIs<ActiveSelection.Event>(rig.selection)

    private fun committed(effects: List<GestureEffect>): GestureEffect.CommitChange =
        assertIs<GestureEffect.CommitChange>(effects.single { it is GestureEffect.CommitChange })

    /** Long press on the meeting and release, so the selection stays and nothing was moved. */
    private fun selectMeeting(rig: WeekRig) {
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.up(rig.x(1), rig.y(10, 30), 450)
        rig.take()
    }

    // ---- draft (GE-02) ----------------------------------------------------------------------------------

    @Test
    fun `GE-02 a long press on free time draws a draft at the quarter hour with the default duration`() {
        val rig = WeekRig()
        rig.down(rig.x(0), rig.y(10, 29), 0)
        val result = rig.timeout(400)
        assertEquals(
            listOf(
                GestureEffect.Haptic(HapticKind.LONG_PRESS),
                GestureEffect.ShowSelection(ActiveSelection.Draft(WeekRig.monday, 0, 615, 675, showHint = true, dragging = true, edgeMinute = null)),
            ),
            result.effects,
        )
        assertEquals(TouchPhase.DRAGGING, rig.phase)
    }

    @Test
    fun `GE-02 dragging down without lifting sets the end, every quarter hour ticks`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(10, 29))
        rig.take()
        val move = rig.move(rig.x(0), rig.y(11, 50), 450)
        assertTrue(move.consume)
        assertEquals(
            listOf(
                GestureEffect.Haptic(HapticKind.TICK),
                GestureEffect.ShowSelection(ActiveSelection.Draft(WeekRig.monday, 0, 615, 720, showHint = true, dragging = true, edgeMinute = 720)),
            ),
            move.effects,
        )
        val up = rig.up(rig.x(0), rig.y(11, 50), 500)
        assertEquals(
            listOf<GestureEffect>(GestureEffect.ShowSelection(ActiveSelection.Draft(WeekRig.monday, 0, 615, 720, showHint = true, dragging = false, edgeMinute = null))),
            up.effects,
        )
        assertEquals(TouchPhase.IDLE, rig.phase)
        assertNotNull(rig.selection)
    }

    @Test
    fun `GE-02 dragging up sets the start and keeps the pressed quarter as the end`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(10, 29))
        rig.move(rig.x(0), rig.y(9, 10), 450)
        val d = draft(rig)
        assertEquals(540, d.startMinute)
        assertEquals(630, d.endMinute)
        assertEquals(540, d.edgeMinute)
    }

    @Test
    fun `GE-02 a draft keeps its column while the finger moves sideways`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(10, 29))
        rig.move(rig.x(3), rig.y(11), 450)
        assertEquals(0, draft(rig).column)
    }

    @Test
    fun `GE-02 tapping the draft opens the form with its range and uses up the hint`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(10, 29))
        rig.up(rig.x(0), rig.y(10, 29), 450)
        rig.take()
        val tap = rig.tap(rig.x(0), rig.y(10, 45), 1000)
        assertEquals(
            listOf(
                GestureEffect.ShowSelection(null),
                GestureEffect.DraftHintDone,
                GestureEffect.OpenNewForm(LocalDateTime.of(2026, 12, 7, 10, 15), LocalDateTime.of(2026, 12, 7, 11, 15), false),
            ),
            tap.effects,
        )
        assertTrue(rig.machine.state.draftHintDone)
        assertNull(rig.selection)
        // the next draft shows no hint and the form does not report it again
        rig.longPress(rig.x(0), rig.y(8), 2000)
        assertFalse(draft(rig).showHint)
        rig.up(rig.x(0), rig.y(8), 2450)
        rig.take()
        val again = rig.tap(rig.x(0), rig.y(8, 30), 3000)
        assertFalse(again.effects.contains(GestureEffect.DraftHintDone))
    }

    @Test
    fun `GE-02 a draft ending at midnight opens the form with 23 59`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(23, 10))
        rig.up(rig.x(0), rig.y(23, 10), 450)
        val d = draft(rig)
        assertEquals(1440, d.endMinute)
        rig.take()
        val tap = rig.tap(rig.x(0), rig.y(23, 35), 1000)
        val form = assertIs<GestureEffect.OpenNewForm>(tap.effects.last())
        assertEquals(LocalDateTime.of(2026, 12, 7, 23, 59), form.end)
    }

    @Test
    fun `GE-02 a draft can be moved and resized with its handles, the hint stays`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(10))
        rig.up(rig.x(0), rig.y(10), 450)
        // body: from 10:00 to 11:00, press in the middle at 10:30 and drag to column 2 at 14:30
        rig.down(rig.x(0), rig.y(10, 30), 1000)
        rig.move(rig.x(2), rig.y(14, 30), 1050)
        rig.up(rig.x(2), rig.y(14, 30), 1100)
        assertEquals(ActiveSelection.Draft(WeekRig.wednesday, 2, 840, 900, showHint = true, dragging = false, edgeMinute = null), rig.selection)
        // bottom handle down to 16:00
        rig.down(rig.x(2), rig.y(15), 2000)
        rig.move(rig.x(2), rig.y(16), 2050)
        rig.up(rig.x(2), rig.y(16), 2100)
        assertEquals(ActiveSelection.Draft(WeekRig.wednesday, 2, 840, 960, showHint = true, dragging = false, edgeMinute = null), rig.selection)
        // top handle up to 13:00
        rig.down(rig.x(2), rig.y(14), 3000)
        rig.move(rig.x(2), rig.y(13), 3050)
        rig.up(rig.x(2), rig.y(13), 3100)
        assertEquals(780, draft(rig).startMinute)
    }

    @Test
    fun `GE-01 a tap beside the draft discards it without asking and opens nothing`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(10))
        rig.up(rig.x(0), rig.y(10), 450)
        rig.take()
        val tap = rig.tap(rig.x(3), rig.y(8), 1000)
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowSelection(null)), tap.effects)
        // and the next tap on free time is a first tap, not half of a double tap
        assertEquals(GestureResult.NONE, rig.tap(rig.x(3), rig.y(8), 1100))
    }

    @Test
    fun `GE-02 every end reason discards a draft, also in the background`() {
        for (reason in EndReason.entries) {
            val rig = WeekRig()
            rig.longPress(rig.x(0), rig.y(10))
            rig.up(rig.x(0), rig.y(10), 450)
            rig.take()
            val result = rig.send(GestureInput.EndSelection(reason))
            assertEquals(listOf<GestureEffect>(GestureEffect.ShowSelection(null)), result.effects, "reason $reason")
            assertNull(rig.selection)
        }
    }

    @Test
    fun `GE-02 a long press elsewhere replaces the draft by a new one`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(10))
        rig.up(rig.x(0), rig.y(10), 450)
        rig.take()
        val second = rig.longPress(rig.x(3), rig.y(8), 1000)
        assertEquals(GestureEffect.ShowSelection(null), second.effects.first())
        assertEquals(3, draft(rig).column)
    }

    // ---- selecting an event (GE-03) ---------------------------------------------------------------------

    @Test
    fun `GE-03 a long press on a writable event selects it at its lane and allows moving at once`() {
        val rig = WeekRig()
        rig.down(rig.x(1), rig.y(10, 30), 0)
        val result = rig.timeout(400)
        val selected = event(rig)
        assertEquals(
            listOf(GestureEffect.Haptic(HapticKind.LONG_PRESS), GestureEffect.ShowSelection(selected)),
            result.effects,
        )
        assertEquals(EventSlot(WeekRig.tuesday, 1, 600, 720, 0, 1), selected.original)
        assertFalse(selected.dragging)
        assertFalse(selected.changed)
        assertEquals(TouchPhase.DRAGGING, rig.phase)
    }

    @Test
    fun `GE-03 moving without lifting snaps to 15 minutes, ticks, and uses the full column width`() {
        val rig = WeekRig(WeekRig.defaultEvents + onDay(8, WeekRig.tuesday, 11 to 0, 13 to 0, "Neighbour"))
        rig.longPress(rig.x(1) - 20f, rig.y(10, 30))
        val before = event(rig)
        assertEquals(0, before.lane)
        assertEquals(2, before.laneCount)
        rig.take()
        val move = rig.move(rig.x(1) - 20f, rig.y(11, 30), 450)
        val dragged = event(rig)
        assertEquals(660, dragged.startMinute)
        assertEquals(780, dragged.endMinute)
        assertEquals(0, dragged.lane)
        assertEquals(1, dragged.laneCount)
        assertTrue(dragged.dragging)
        assertEquals(660, dragged.edgeMinute)
        assertEquals(listOf(GestureEffect.Haptic(HapticKind.TICK), GestureEffect.ShowSelection(dragged)), move.effects)
        assertTrue(move.consume)
    }

    @Test
    fun `GE-14 a step of 15 minutes ticks once and a smaller move does not`() {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.take()
        // 5 minutes: snaps back to the same place, so not even a change
        assertEquals(emptyList(), rig.move(rig.x(1), rig.y(10, 35), 450).effects.filterIsInstance<GestureEffect.Haptic>())
        val step = rig.move(rig.x(1), rig.y(10, 45), 500)
        assertEquals(1, step.effects.filterIsInstance<GestureEffect.Haptic>().size)
        val same = rig.move(rig.x(1), rig.y(10, 46), 520)
        assertEquals(emptyList(), same.effects.filterIsInstance<GestureEffect.Haptic>())
    }

    @Test
    fun `GE-03 moving to another visible day gives the day change haptic and no further than the visible days`() {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.take()
        val move = rig.move(rig.x(3), rig.y(10, 30), 450)
        assertEquals(listOf(GestureEffect.Haptic(HapticKind.DAY_CHANGE)), move.effects.filterIsInstance<GestureEffect.Haptic>())
        assertEquals(3, event(rig).column)
        rig.move(9999f, rig.y(10, 30), 500)
        assertEquals(4, event(rig).column)
        rig.move(-500f, rig.y(10, 30), 550)
        assertEquals(0, event(rig).column)
    }

    @Test
    fun `GE-03 the block stays inside the day`() {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.move(rig.x(1), rig.y(23, 59) + 500f, 450)
        assertEquals(1320, event(rig).startMinute)
        assertEquals(1440, event(rig).endMinute)
        rig.move(rig.x(1), -300f, 500)
        assertEquals(0, event(rig).startMinute)
        assertEquals(120, event(rig).endMinute)
    }

    @Test
    fun `GE-03 after the release a changed block keeps the full width and an unchanged one its lane`() {
        val rig = WeekRig(WeekRig.defaultEvents + onDay(8, WeekRig.tuesday, 11 to 0, 13 to 0, "Neighbour"))
        // the neighbour stands in lane 1 of 2
        rig.longPress(rig.x(1) + 20f, rig.y(12, 30))
        assertEquals(1, event(rig).lane)
        rig.move(rig.x(1) + 20f, rig.y(16), 450)
        rig.up(rig.x(1) + 20f, rig.y(16), 500)
        val moved = event(rig)
        assertTrue(moved.changed)
        assertFalse(moved.dragging)
        assertNull(moved.edgeMinute)
        assertEquals(1, moved.laneCount)
        // drag it back to where it was: the original lane returns
        rig.down(rig.x(1) + 20f, rig.y(15, 30), 1000)
        rig.move(rig.x(1) + 20f, rig.y(12), 1100)
        rig.up(rig.x(1) + 20f, rig.y(12), 1200)
        val back = event(rig)
        assertFalse(back.changed)
        assertEquals(1, back.lane)
        assertEquals(2, back.laneCount)
    }

    // ---- read only (TE-14) ------------------------------------------------------------------------------

    @Test
    fun `TE-14 a long press on a read-only event, the day header or the free strip does nothing`() {
        val rig = WeekRig(WeekRig.defaultEvents + WeekRig.trip)
        val locked = rig.longPress(rig.x(2), rig.y(11))
        assertEquals(GestureResult.NONE, locked)
        assertEquals(TouchPhase.IGNORED, rig.phase)
        assertNull(rig.selection)
        assertEquals(GestureResult.NONE, rig.move(rig.x(2), rig.y(12), 450))
        assertEquals(GestureResult.NONE, rig.up(rig.x(2), rig.y(12), 500))
        assertEquals(TouchPhase.IDLE, rig.phase)

        assertEquals(GestureResult.NONE, rig.longPress(rig.x(1), 20f, 1000))
        assertNull(rig.selection)
        rig.up(rig.x(1), 20f, 1500)
        assertEquals(GestureResult.NONE, rig.longPress(rig.x(4), 65f, 2000))
        assertNull(rig.selection)
    }

    @Test
    fun `TE-14 a long press on a read-only event does not end the selection of another one`() {
        val rig = WeekRig()
        selectMeeting(rig)
        rig.longPress(rig.x(2), rig.y(11), 1000)
        assertNotNull(rig.selection)
        assertEquals(ref(1), event(rig).ref)
    }

    // ---- dragging an existing selection and its handles -------------------------------------------------

    @Test
    fun `GE-03 with a selection a press on the block drags without a new long press`() {
        val rig = WeekRig()
        selectMeeting(rig)
        rig.down(rig.x(1), rig.y(11), 1000)
        assertEquals(TouchPhase.PRESSED, rig.phase)
        val move = rig.move(rig.x(1), rig.y(12), 1050)
        assertTrue(move.consume)
        assertEquals(660, event(rig).startMinute)
        assertFalse(move.effects.contains(GestureEffect.Haptic(HapticKind.LONG_PRESS)))
        rig.up(rig.x(1), rig.y(12), 1100)
        assertEquals(TouchPhase.IDLE, rig.phase)
    }

    @Test
    fun `GE-03 the top handle changes the start but leaves at least 15 minutes`() {
        val rig = WeekRig()
        selectMeeting(rig)
        rig.down(rig.x(1), rig.y(10) + 10f, 1000)
        assertEquals(TouchPhase.DRAGGING, rig.phase)
        // 10 px below the edge when pressed: no jump while dragging
        rig.move(rig.x(1), rig.y(10, 20), 1050)
        assertEquals(615, event(rig).startMinute)
        rig.move(rig.x(1), rig.y(9, 0), 1100)
        assertEquals(525, event(rig).startMinute)
        assertEquals(720, event(rig).endMinute)
        rig.move(rig.x(1), rig.y(13), 1150)
        assertEquals(705, event(rig).startMinute)
        assertEquals(720, event(rig).endMinute)
    }

    @Test
    fun `GE-03 the bottom handle changes the end but leaves at least 15 minutes`() {
        val rig = WeekRig()
        selectMeeting(rig)
        rig.down(rig.x(1), rig.y(12) - 10f, 1000)
        rig.move(rig.x(1), rig.y(13, 50), 1050)
        assertEquals(840, event(rig).endMinute)
        rig.move(rig.x(1), rig.y(8), 1100)
        assertEquals(615, event(rig).endMinute)
        assertEquals(600, event(rig).startMinute)
        rig.move(rig.x(1), rig.y(23, 59) + 800f, 1150)
        assertEquals(1440, event(rig).endMinute)
    }

    @Test
    fun `DESIGN 7 on a short block the handle area lies outside and the block stays grabbable`() {
        val rig = WeekRig(listOf(onDay(9, WeekRig.tuesday, 8 to 0, 8 to 30, "Short")))
        rig.longPress(rig.x(1), rig.y(8, 15))
        rig.up(rig.x(1), rig.y(8, 15), 450)
        rig.take()
        // inside the block: the body, a tap opens the detail view
        val tap = rig.tap(rig.x(1), rig.y(8, 20), 1000)
        assertEquals(listOf(GestureEffect.ShowSelection(null), GestureEffect.OpenDetail(ref(9))), tap.effects)
        rig.longPress(rig.x(1), rig.y(8, 15), 2000)
        rig.up(rig.x(1), rig.y(8, 15), 2450)
        // 10 px above the top edge: the handle
        rig.down(rig.x(1), rig.y(8) - 10f, 3000)
        rig.move(rig.x(1), rig.y(7, 30), 3050)
        assertEquals(465, event(rig).startMinute)
        assertEquals(510, event(rig).endMinute)
    }

    @Test
    fun `GE-10 with a selection sideways swiping never pages and vertical scrolling goes on`() {
        val rig = WeekRig()
        selectMeeting(rig)
        rig.down(rig.x(3), rig.y(8), 1000)
        val sideways = rig.move(rig.x(3) - 120f, rig.y(8), 1050)
        assertEquals(emptyList(), sideways.effects)
        assertTrue(sideways.consume)
        assertEquals(TouchPhase.SCROLLING, rig.phase)
        val up = rig.up(rig.x(3) - 120f, rig.y(8), 1100)
        assertEquals(emptyList(), up.effects)
        assertNotNull(rig.selection)

        rig.down(rig.x(3), rig.y(8), 2000)
        val vertical = rig.move(rig.x(3), rig.y(8) + 80f, 2050)
        assertFalse(vertical.consume)
        rig.up(rig.x(3), rig.y(8) + 80f, 2100)
        assertNotNull(rig.selection)
    }

    @Test
    fun `GE-03 pressing the selected block and a cancel keep the selection`() {
        val rig = WeekRig()
        selectMeeting(rig)
        rig.down(rig.x(1), rig.y(11), 1000)
        rig.move(rig.x(1), rig.y(12), 1050)
        val cancel = rig.send(GestureInput.Cancel)
        assertEquals(TouchPhase.IDLE, rig.phase)
        assertNotNull(rig.selection)
        assertTrue(cancel.effects.none { it is GestureEffect.CommitChange })
        assertEquals(660, event(rig).startMinute)
        assertFalse(event(rig).dragging)
    }

    // ---- tap while selecting ----------------------------------------------------------------------------

    @Test
    fun `GE-04 a tap on another event only ends the selection`() {
        val rig = WeekRig()
        selectMeeting(rig)
        val tap = rig.tap(rig.x(2), rig.y(11), 1000)
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowSelection(null)), tap.effects)
        assertNull(rig.selection)
    }

    @Test
    fun `GE-01 a tap on free time ends the selection and saves a change`() {
        val rig = WeekRig()
        selectMeeting(rig)
        rig.down(rig.x(1), rig.y(11), 1000)
        rig.move(rig.x(1), rig.y(12), 1050)
        rig.up(rig.x(1), rig.y(12), 1100)
        val tap = rig.tap(rig.x(4), rig.y(8), 2000)
        assertEquals(GestureEffect.ShowSelection(null), tap.effects.first())
        val change = committed(tap.effects)
        assertEquals(ref(1), change.ref)
        assertFalse(change.isRecurring)
        val time = assertIs<EventTime.Timed>(change.newTime)
        assertEquals(instant(2026, 12, 8, 11), time.start)
        assertEquals(instant(2026, 12, 8, 13), time.end)
        assertEquals("Europe/Berlin", time.zoneId)
    }

    @Test
    fun `GE-04 a tap on the selected event opens its detail view`() {
        val rig = WeekRig()
        selectMeeting(rig)
        val tap = rig.tap(rig.x(1), rig.y(11), 1000)
        assertEquals(listOf(GestureEffect.ShowSelection(null), GestureEffect.OpenDetail(ref(1))), tap.effects)
    }

    @Test
    fun `GE-04 a tap on the selected event after a change saves and then opens the detail view`() {
        val rig = WeekRig()
        selectMeeting(rig)
        rig.down(rig.x(1), rig.y(11), 1000)
        rig.move(rig.x(3), rig.y(11), 1050)
        rig.up(rig.x(3), rig.y(11), 1100)
        val tap = rig.tap(rig.x(3), rig.y(11), 2000)
        assertEquals(GestureEffect.ShowSelection(null), tap.effects[0])
        assertIs<GestureEffect.CommitChange>(tap.effects[1])
        assertEquals(GestureEffect.OpenDetail(ref(1)), tap.effects[2])
        val time = assertIs<EventTime.Timed>(committed(tap.effects).newTime)
        assertEquals(instant(2026, 12, 10, 10), time.start)
    }

    @Test
    fun `WH-05 a changed series event commits with the series flag and does not open the detail view`() {
        val rig = WeekRig()
        rig.longPress(rig.x(3), rig.y(14, 30))
        rig.move(rig.x(3), rig.y(16, 30), 450)
        rig.up(rig.x(3), rig.y(16, 30), 500)
        val tap = rig.tap(rig.x(3), rig.y(16, 30), 1000)
        assertTrue(committed(tap.effects).isRecurring)
        assertTrue(tap.effects.none { it is GestureEffect.OpenDetail })
    }

    // ---- ending -----------------------------------------------------------------------------------------

    @Test
    fun `GE-03 without a change nothing is saved`() {
        val rig = WeekRig()
        selectMeeting(rig)
        val end = rig.send(GestureInput.EndSelection(EndReason.BACK))
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowSelection(null)), end.effects)
    }

    @Test
    fun `GE-03 every end reason saves a changed single event`() {
        for (reason in EndReason.entries) {
            val rig = WeekRig()
            rig.longPress(rig.x(1), rig.y(10, 30))
            rig.move(rig.x(1), rig.y(11, 30), 450)
            rig.up(rig.x(1), rig.y(11, 30), 500)
            rig.take()
            val end = rig.send(GestureInput.EndSelection(reason))
            assertEquals(GestureEffect.ShowSelection(null), end.effects.first(), "reason $reason")
            assertEquals(ref(1), committed(end.effects).ref, "reason $reason")
            assertNull(rig.selection)
        }
    }

    @Test
    fun `GE-03 an end request during a drag finishes the drag first`() {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.move(rig.x(1), rig.y(11, 30), 450)
        val end = rig.send(GestureInput.EndSelection(EndReason.BACK))
        assertEquals(TouchPhase.IDLE, rig.phase)
        assertEquals(instant(2026, 12, 8, 11), assertIs<EventTime.Timed>(committed(end.effects).newTime).start)
    }

    @Test
    fun `14-1 Nr 5 in the background a changed single event is saved`() {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.move(rig.x(1), rig.y(11, 30), 450)
        rig.up(rig.x(1), rig.y(11, 30), 500)
        rig.take()
        val end = rig.send(GestureInput.EndSelection(EndReason.BACKGROUND))
        assertFalse(committed(end.effects).isRecurring)
        assertNull(rig.selection)
    }

    @Test
    fun `14-1 Nr 5 in the background a changed series event keeps selection and change until the app is back`() {
        val rig = WeekRig()
        rig.longPress(rig.x(3), rig.y(14, 30))
        rig.move(rig.x(3), rig.y(15, 30), 450)
        rig.up(rig.x(3), rig.y(15, 30), 500)
        rig.take()
        val kept = rig.send(GestureInput.EndSelection(EndReason.BACKGROUND))
        assertEquals(emptyList(), kept.effects)
        val selected = event(rig)
        assertTrue(selected.changed)
        assertEquals(900, selected.startMinute)

        val back = rig.send(GestureInput.Resume)
        assertEquals(GestureEffect.ShowSelection(null), back.effects.first())
        val change = committed(back.effects)
        assertTrue(change.isRecurring)
        assertEquals(instant(2026, 12, 10, 15), assertIs<EventTime.Timed>(change.newTime).start)
        assertNull(rig.selection)
    }

    @Test
    fun `14-1 Nr 5 in the background an unchanged selection simply ends and a resume without change does nothing`() {
        val rig = WeekRig()
        rig.longPress(rig.x(3), rig.y(14, 30))
        rig.up(rig.x(3), rig.y(14, 30), 450)
        rig.take()
        assertEquals(emptyList(), rig.send(GestureInput.Resume).effects)
        val end = rig.send(GestureInput.EndSelection(EndReason.BACKGROUND))
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowSelection(null)), end.effects)
    }

    @Test
    fun `GE-03 a long press elsewhere saves the old change first and selects the new event`() {
        val rig = WeekRig()
        selectMeeting(rig)
        rig.down(rig.x(1), rig.y(11), 1000)
        rig.move(rig.x(1), rig.y(12), 1050)
        rig.up(rig.x(1), rig.y(12), 1100)
        rig.take()
        val result = rig.longPress(rig.x(3), rig.y(14, 30), 2000)
        assertEquals(GestureEffect.ShowSelection(null), result.effects[0])
        assertEquals(ref(1), assertIs<GestureEffect.CommitChange>(result.effects[1]).ref)
        assertEquals(GestureEffect.Haptic(HapticKind.LONG_PRESS), result.effects[2])
        assertEquals(ref(3), event(rig).ref)
    }

    @Test
    fun `WH-05 a long press on free time over a changed series asks the question instead of drawing a draft`() {
        val rig = WeekRig()
        rig.longPress(rig.x(3), rig.y(14, 30))
        rig.move(rig.x(3), rig.y(16), 450)
        rig.up(rig.x(3), rig.y(16), 500)
        rig.take()
        val result = rig.longPress(rig.x(0), rig.y(9), 2000)
        assertTrue(committed(result.effects).isRecurring)
        assertEquals(TouchPhase.IGNORED, rig.phase)
        assertNull(rig.selection)
        assertTrue(result.effects.none { it is GestureEffect.Haptic })
    }

    @Test
    fun `an event moved over midnight of its day ends at 24 00 as the next midnight`() {
        val rig = WeekRig(listOf(onDay(9, WeekRig.tuesday, 21 to 0, 22 to 0, "Late")))
        rig.longPress(rig.x(1), rig.y(21, 30))
        rig.move(rig.x(1), rig.y(23, 59) + 300f, 450)
        rig.up(rig.x(1), rig.y(23, 59) + 300f, 500)
        val end = rig.send(GestureInput.EndSelection(EndReason.BACK))
        val time = assertIs<EventTime.Timed>(committed(end.effects).newTime)
        assertEquals(instant(2026, 12, 8, 23), time.start)
        assertEquals(instant(2026, 12, 9, 0), time.end)
        assertEquals(date(2026, 12, 9), time.end.atZone(de.lulurobb.nckalender.viewlogic.BERLIN).toLocalDate())
    }
}
