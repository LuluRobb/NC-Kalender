package de.lulurobb.nckalender.viewlogic.gesture

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.viewlogic.BERLIN
import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.LaneLayout
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.instant
import de.lulurobb.nckalender.viewlogic.occurrence
import de.lulurobb.nckalender.viewlogic.ref
import de.lulurobb.nckalender.viewlogic.timed
import java.time.Duration
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Findings of the review of the gesture package: bar spans, grab offsets, dates, DST, time guards, relayout. */
class WeekGestureReviewTest {

    private fun event(rig: WeekRig) = assertIs<ActiveSelection.Event>(rig.selection)
    private fun bar(rig: WeekRig) = assertIs<ActiveSelection.Bar>(rig.selection)
    private fun commits(effects: List<GestureEffect>) = effects.filterIsInstance<GestureEffect.CommitChange>()
    private fun commit(effects: List<GestureEffect>) = commits(effects).single()
    private fun timeOf(c: GestureEffect.CommitChange) = assertIs<EventTime.Timed>(c.newTime)

    private val barY = 65f

    // ---- 1: minimum span of timed bars ------------------------------------------------------------------

    private fun timedBarRig(start: LocalDateTime, end: LocalDateTime): WeekRig {
        val bar = occurrence(10, timed(start.atZone(BERLIN).toInstant(), end.atZone(BERLIN).toInstant()), title = "Bar")
        return WeekRig(listOf(WeekRig.meeting, bar))
    }

    private fun selectBar(rig: WeekRig, col: Int) {
        rig.longPress(rig.x(col), barY)
        rig.up(rig.x(col), barY, 450)
        rig.take()
    }

    @Test
    fun `GE-12 the left handle cannot push the start day past the end of a bar that needs two days`() {
        // Tuesday 22:00 to Wednesday 02:00: one day would end before it starts
        val rig = timedBarRig(LocalDateTime.of(2026, 12, 8, 22, 0), LocalDateTime.of(2026, 12, 9, 2, 0))
        selectBar(rig, 1)
        assertEquals(2, bar(rig).minSpanDays)
        rig.down(155f, barY, 1000)
        rig.move(rig.x(2), barY, 1050)
        rig.up(rig.x(2), barY, 1100)
        assertEquals(1, bar(rig).firstColumn)
        assertEquals(2, bar(rig).lastColumn)
        assertFalse(bar(rig).changed)
        val end = rig.send(GestureInput.EndSelection(EndReason.BACK))
        assertTrue(commits(end.effects).isEmpty())
    }

    @Test
    fun `GE-12 the right handle cannot pull the end day before the start day of a bar that needs two days`() {
        val rig = timedBarRig(LocalDateTime.of(2026, 12, 8, 22, 0), LocalDateTime.of(2026, 12, 9, 2, 0))
        selectBar(rig, 1)
        rig.down(345f, barY, 1000)
        rig.move(rig.x(1), barY, 1050)
        rig.up(rig.x(1), barY, 1100)
        assertEquals(2, bar(rig).lastColumn)
        assertTrue(commits(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects).isEmpty())
    }

    @Test
    fun `GE-12 a bar of exactly 24 hours needs two days as well`() {
        // Monday 10:00 to Tuesday 10:00 on the columns 0 and 1 (x 50 to 250)
        val rig = timedBarRig(LocalDateTime.of(2026, 12, 7, 10, 0), LocalDateTime.of(2026, 12, 8, 10, 0))
        selectBar(rig, 0)
        assertEquals(2, bar(rig).minSpanDays)
        rig.down(245f, barY, 1000)
        rig.move(rig.x(0), barY, 1050)
        rig.up(rig.x(0), barY, 1100)
        assertEquals(1, bar(rig).lastColumn)
        assertFalse(bar(rig).changed)
    }

    @Test
    fun `GE-12 a timed bar whose end time of day is after its start time may shrink to one day`() {
        // Tuesday 10:00 to Wednesday 18:00
        val rig = timedBarRig(LocalDateTime.of(2026, 12, 8, 10, 0), LocalDateTime.of(2026, 12, 9, 18, 0))
        selectBar(rig, 1)
        assertEquals(1, bar(rig).minSpanDays)
        rig.down(345f, barY, 1000)
        rig.move(rig.x(1), barY, 1050)
        rig.up(rig.x(1), barY, 1100)
        val c = commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects)
        val time = timeOf(c)
        assertEquals(instant(2026, 12, 8, 10), time.start)
        assertEquals(instant(2026, 12, 8, 18), time.end)
    }

    @Test
    fun `GE-12 an end at midnight counts as the end of the day for the minimum span`() {
        // Tuesday 22:00 to Thursday 00:00 covers Tuesday and Wednesday and may shrink to one day
        val rig = timedBarRig(LocalDateTime.of(2026, 12, 8, 22, 0), LocalDateTime.of(2026, 12, 10, 0, 0))
        selectBar(rig, 1)
        assertEquals(1, bar(rig).minSpanDays)
    }

    // ---- 2: grab offset of bar handles ------------------------------------------------------------------

    private fun tripRig(): WeekRig = WeekRig(WeekRig.defaultEvents + WeekRig.trip)

    @Test
    fun `GE-12 pressing the outer half of the left handle area does not change the bar by itself`() {
        val rig = tripRig()
        selectBar(rig, 1)
        // the bar starts at x 150, the handle area reaches from 128: x 135 lies in the neighbouring column
        rig.down(135f, barY, 1000)
        assertEquals(TouchPhase.DRAGGING, rig.phase)
        rig.move(144f, barY, 1050)
        assertEquals(1, bar(rig).firstColumn)
        assertFalse(bar(rig).changed)
        // moving the finger one column to the right shrinks the bar by one day
        rig.move(165f, barY, 1100)
        assertEquals(2, bar(rig).firstColumn)
    }

    @Test
    fun `GE-12 pressing the outer half of the right handle area does not change the bar by itself`() {
        val rig = tripRig()
        selectBar(rig, 1)
        // the bar ends at x 350, the handle area reaches to 372: x 365 lies in the neighbouring column
        rig.down(365f, barY, 1000)
        rig.move(356f, barY, 1050)
        assertEquals(2, bar(rig).lastColumn)
        assertFalse(bar(rig).changed)
        rig.move(340f, barY, 1100)
        assertEquals(1, bar(rig).lastColumn)
        rig.move(460f, barY, 1150)
        assertEquals(3, bar(rig).lastColumn)
    }

    // ---- 3: dates, not columns --------------------------------------------------------------------------

    private fun movedMeetingToWednesday(): WeekRig {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.move(rig.x(2), rig.y(11, 30), 450)
        rig.up(rig.x(2), rig.y(11, 30), 500)
        rig.take()
        return rig
    }

    @Test
    fun `a change is written to the dates it was made on, also when another week is shown at the end`() {
        val rig = movedMeetingToWednesday()
        assertEquals(WeekRig.wednesday, event(rig).day)
        rig.weekShift = 1
        val end = rig.send(GestureInput.EndSelection(EndReason.VIEW_CHANGE))
        val time = timeOf(commit(end.effects))
        assertEquals(instant(2026, 12, 9, 11), time.start)
        assertEquals(instant(2026, 12, 9, 13), time.end)
    }

    @Test
    fun `a kept series change is written to the dates it was made on after the app is back with another week`() {
        val rig = WeekRig()
        rig.longPress(rig.x(3), rig.y(14, 30))
        rig.move(rig.x(4), rig.y(15, 30), 450)
        rig.up(rig.x(4), rig.y(15, 30), 500)
        rig.send(GestureInput.EndSelection(EndReason.BACKGROUND))
        assertNotNull(rig.selection)
        rig.weekShift = -1
        val back = rig.send(GestureInput.Resume)
        val change = commit(back.effects)
        assertTrue(change.isRecurring)
        assertEquals(instant(2026, 12, 11, 15), timeOf(change).start)
    }

    @Test
    fun `a bar change is written to the dates it was made on, also when another week is shown at the end`() {
        val rig = tripRig()
        selectBar(rig, 1)
        rig.down(rig.x(1), barY, 1000)
        rig.move(rig.x(2), barY, 1050)
        rig.up(rig.x(2), barY, 1100)
        assertEquals(WeekRig.wednesday, bar(rig).firstDay)
        rig.weekShift = 2
        val change = commit(rig.send(GestureInput.EndSelection(EndReason.VIEW_CHANGE)).effects)
        assertEquals(EventTime.AllDay(date(2026, 12, 9), date(2026, 12, 10)), change.newTime)
    }

    @Test
    fun `a draft knows its day`() {
        val rig = WeekRig()
        rig.longPress(rig.x(3), rig.y(10))
        assertEquals(WeekRig.thursday, assertIs<ActiveSelection.Draft>(rig.selection).day)
        rig.up(rig.x(3), rig.y(10), 450)
        rig.weekShift = 1
        rig.take()
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowSelection(null)), rig.send(GestureInput.EndSelection(EndReason.VIEW_CHANGE)).effects)
    }

    @Test
    fun `GE-12 the old time rides along with the new one`() {
        val rig = movedMeetingToWednesday()
        val change = commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects)
        assertEquals(WeekRig.meeting.time, change.oldTime)
    }

    // ---- 4: elapsed time and exact edges ----------------------------------------------------------------

    private fun springRig(vararg events: de.lulurobb.nckalender.model.Occurrence): WeekRig =
        WeekRig(events.toList()).also { it.firstDay = date(2026, 3, 26) }

    @Test
    fun `4 a pure move keeps the elapsed duration over the change to summer time`() {
        // Sunday 29 March 2026, 01:00 CET to 04:00 CEST lasts two hours; Thu 26 = column 0, Sun 29 = column 3
        val over = occurrence(30, timed(instant(2026, 3, 29, 1, 0), instant(2026, 3, 29, 4, 0)), title = "Night")
        val rig = springRig(over)
        rig.longPress(rig.x(3), rig.y(2))
        rig.move(rig.x(4), rig.y(2), 450)
        rig.up(rig.x(4), rig.y(2), 500)
        val time = timeOf(commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects))
        assertEquals(instant(2026, 3, 30, 1, 0), time.start)
        assertEquals(Duration.ofHours(2), Duration.between(time.start, time.end))
    }

    @Test
    fun `4 a handle drag keeps the untouched start exactly, also at the second 02 30 of the autumn change`() {
        // Sunday 25 October 2026: 02:30 happens twice. Thu 22 = column 0, Sun 25 = column 3. The start has seconds
        val start = LocalDateTime.of(2026, 10, 25, 2, 30).atZone(BERLIN).withLaterOffsetAtOverlap().toInstant().plusSeconds(30)
        val end = instant(2026, 10, 25, 4, 0)
        val rig = WeekRig(listOf(occurrence(31, EventTime.Timed(start, end, "Europe/Berlin"), title = "Late"))).also { it.firstDay = date(2026, 10, 22) }
        rig.longPress(rig.x(3), rig.y(3))
        rig.up(rig.x(3), rig.y(3), 450)
        rig.take()
        rig.down(rig.x(3), rig.y(4) - 5f, 1000)
        rig.move(rig.x(3), rig.y(5), 1050)
        rig.up(rig.x(3), rig.y(5), 1100)
        val time = timeOf(commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects))
        assertEquals(start, time.start)
        assertEquals(instant(2026, 10, 25, 5, 0), time.end)
    }

    @Test
    fun `4 a time dragged into the gap of the spring change moves to the end of the gap`() {
        val day = occurrence(32, timed(instant(2026, 3, 29, 8, 0), instant(2026, 3, 29, 9, 0)), title = "Morning")
        val rig = springRig(day)
        rig.longPress(rig.x(3), rig.y(8, 30))
        // 02:15 does not exist on that day
        rig.move(rig.x(3), rig.y(2, 45), 450)
        assertEquals(180, event(rig).startMinute)
        assertEquals(240, event(rig).endMinute)
        rig.up(rig.x(3), rig.y(2, 45), 500)
        val time = timeOf(commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects))
        assertEquals(instant(2026, 3, 29, 3, 0), time.start)
        assertEquals(Duration.ofHours(1), Duration.between(time.start, time.end))
    }

    @Test
    fun `4 an event in another zone than the device zone keeps its zone and its duration`() {
        val newYork = occurrence(33, EventTime.Timed(instant(2026, 12, 8, 10), instant(2026, 12, 8, 12), "America/New_York"), title = "Call")
        val rig = WeekRig(listOf(newYork))
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.move(rig.x(1), rig.y(11, 30), 450)
        rig.up(rig.x(1), rig.y(11, 30), 500)
        val time = timeOf(commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects))
        assertEquals("America/New_York", time.zoneId)
        assertEquals(instant(2026, 12, 8, 11), time.start)
        assertEquals(Duration.ofHours(2), Duration.between(time.start, time.end))
    }

    @Test
    fun `4 a drag of the top handle keeps the end instant exactly`() {
        val end = instant(2026, 12, 8, 12).plusSeconds(20)
        val rig = WeekRig(listOf(occurrence(34, EventTime.Timed(instant(2026, 12, 8, 10), end, "Europe/Berlin"), title = "Seconds")))
        rig.longPress(rig.x(1), rig.y(11))
        rig.up(rig.x(1), rig.y(11), 450)
        rig.down(rig.x(1), rig.y(10) + 5f, 1000)
        rig.move(rig.x(1), rig.y(9, 30), 1050)
        rig.up(rig.x(1), rig.y(9, 30), 1100)
        val time = timeOf(commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects))
        assertEquals(end, time.end)
        assertEquals(instant(2026, 12, 8, 9, 30), time.start)
    }

    // ---- 8: unaligned times -----------------------------------------------------------------------------

    private val unaligned = occurrence(
        20,
        timed(instant(2026, 12, 8, 10, 7), instant(2026, 12, 8, 11, 52)),
        title = "Odd",
    )

    @Test
    fun `8 an event not aligned to 15 minutes that is dragged away and back counts as unchanged`() {
        val rig = WeekRig(listOf(unaligned))
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.move(rig.x(1), rig.y(11, 30), 450)
        assertTrue(event(rig).changed)
        rig.move(rig.x(1), rig.y(10, 30), 500)
        assertFalse(event(rig).changed)
        rig.up(rig.x(1), rig.y(10, 30), 550)
        assertNull(event(rig).pendingTime)
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowSelection(null)), rig.send(GestureInput.EndSelection(EndReason.BACK)).effects)
    }

    @Test
    fun `8 a moved event of unaligned times keeps its duration`() {
        val rig = WeekRig(listOf(unaligned))
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.move(rig.x(1), rig.y(11, 30), 450)
        rig.up(rig.x(1), rig.y(11, 30), 500)
        val time = timeOf(commit(rig.send(GestureInput.EndSelection(EndReason.BACK)).effects))
        assertEquals(instant(2026, 12, 8, 11, 0), time.start)
        assertEquals(Duration.ofMinutes(105), Duration.between(time.start, time.end))
    }

    @Test
    fun `8 the Up position counts like a last move`() {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.up(rig.x(1), rig.y(10, 30), 450)
        rig.down(rig.x(1), rig.y(11), 1000)
        rig.up(rig.x(1), rig.y(12), 1050)
        assertEquals(660, event(rig).startMinute)
        assertEquals(TouchPhase.IDLE, rig.phase)
        // a drag that has no Move at all
        val drag = WeekRig()
        drag.longPress(drag.x(1), drag.y(10, 30))
        drag.up(drag.x(3), drag.y(10, 30), 450)
        assertEquals(3, event(drag).column)
    }

    @Test
    fun `8 a flick that arrives as Down and Up only still pages`() {
        val rig = WeekRig()
        rig.down(rig.x(2), rig.y(8), 0)
        val up = rig.up(rig.x(2) - 100f, rig.y(8), 50)
        assertEquals(
            listOf(GestureEffect.SwipeProgress(-100f), GestureEffect.SwipeProgress(0f), GestureEffect.Page(1)),
            up.effects,
        )
    }

    // ---- 9: lanes after the release ---------------------------------------------------------------------

    @Test
    fun `9 after the release the moved event is laid out next to the one it overlaps`() {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        val drag = rig.move(rig.x(2), rig.y(10, 30), 450)
        // while dragging: the full width
        assertEquals(1, assertIs<ActiveSelection.Event>(drag.effects.filterIsInstance<GestureEffect.ShowSelection>().last().selection).laneCount)
        rig.up(rig.x(2), rig.y(10, 30), 500)
        val settled = event(rig)
        assertFalse(settled.dragging)
        assertEquals(2, settled.laneCount)
        assertEquals(0, settled.lane)
        val pending = assertIs<EventTime.Timed>(settled.pendingTime)
        assertEquals(instant(2026, 12, 9, 10), pending.start)
        assertEquals(instant(2026, 12, 9, 12), pending.end)
    }

    @Test
    fun `9 a bar settles in the row the layout with the change gives it`() {
        val rig = WeekRig(WeekRig.defaultEvents + WeekRig.trip + WeekRig.seriesBar)
        // the series bar on Thursday moves onto Wednesday, where the trip bar stands in row 0
        rig.longPress(rig.x(3), barY)
        rig.move(rig.x(2), barY, 450)
        rig.up(rig.x(2), barY, 500)
        val settled = bar(rig)
        assertEquals(WeekRig.wednesday, settled.firstDay)
        assertEquals(1, settled.row)
        assertNotNull(settled.pendingTime)
    }

    @Test
    fun `9 the layout can be built with a pending time in place of an occurrence time`() {
        val days = (0..4).map { date(2026, 12, 7).plusDays(it.toLong()) }
        val minVisual = LaneLayout.minVisualMinutes(GridMetrics.fromDensity(1f).minBlockHeight, 60f)
        val plain = WeekGridLayout.build(days, WeekRig.defaultEvents, BERLIN, minVisual)
        assertTrue(plain.events.all { it.placement.laneCount == 1 })
        val override = WeekGridLayout.build(
            days,
            WeekRig.defaultEvents,
            BERLIN,
            minVisual,
            overrides = mapOf(ref(1) to timed(instant(2026, 12, 9, 11), instant(2026, 12, 9, 13))),
        )
        val wednesday = override.events.filter { it.column == 2 }
        assertEquals(2, wednesday.size)
        assertTrue(wednesday.all { it.placement.laneCount == 2 })
        assertEquals(0, override.events.count { it.column == 1 })
        // the occurrences themselves are untouched
        assertEquals(WeekRig.meeting.time, plain.events.first { it.ref == ref(1) }.occurrence.time)
        assertEquals(instant(2026, 12, 9, 11), assertIs<EventTime.Timed>(override.events.first { it.ref == ref(1) }.occurrence.time).start)
    }

    // ---- 5, 6: jitter and time guards -------------------------------------------------------------------

    @Test
    fun `5 sideways jitter after the long press does not collapse the draft`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(10, 29))
        val move = rig.move(rig.x(0) + 20f, rig.y(10, 29) + 2f, 450)
        val draft = assertIs<ActiveSelection.Draft>(rig.selection)
        assertEquals(615, draft.startMinute)
        assertEquals(675, draft.endMinute)
        assertNull(draft.edgeMinute)
        assertTrue(move.effects.none { it is GestureEffect.Haptic })
        assertEquals(0, draft.column)
        // vertical movement beyond the slop still sets the range
        rig.move(rig.x(0) + 20f, rig.y(11, 50), 500)
        assertEquals(720, assertIs<ActiveSelection.Draft>(rig.selection).endMinute)
    }

    @Test
    fun `6 a stale long press timeout of an earlier touch does not fire early`() {
        val rig = WeekRig()
        rig.down(rig.x(0), rig.y(10), 1000)
        assertEquals(GestureResult.NONE, rig.timeout(1100))
        assertEquals(TouchPhase.PRESSED, rig.phase)
        assertEquals(GestureResult.NONE, rig.timeout(900))
        assertNull(rig.selection)
        assertTrue(rig.timeout(1400).effects.isNotEmpty())
    }

    @Test
    fun `6 a negative time difference is no double tap and no flick`() {
        val rig = WeekRig()
        rig.tap(rig.x(0), rig.y(10), 1000)
        assertEquals(GestureResult.NONE, rig.tap(rig.x(0), rig.y(10), 100))
        rig.down(rig.x(2), rig.y(8), 5000)
        rig.move(rig.x(2) - 40f, rig.y(8), 5010)
        val up = rig.up(rig.x(2) - 40f, rig.y(8), 4900)
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), up.effects)
    }

    // ---- 10: missing cases ------------------------------------------------------------------------------

    @Test
    fun `10 a pointer cancel during the creation of a draft keeps the draft and stops the scrolling`() {
        val rig = WeekRig(listOf(WeekRig.meeting), scrollY = 300f, viewport = 600f)
        rig.longPress(rig.x(0), 400f)
        rig.move(rig.x(0), 640f, 450)
        rig.take()
        val cancel = rig.send(GestureInput.Cancel)
        assertTrue(cancel.effects.contains(GestureEffect.AutoScroll(0f)))
        assertEquals(TouchPhase.IDLE, rig.phase)
        assertFalse(assertIs<ActiveSelection.Draft>(rig.selection).dragging)
    }

    @Test
    fun `10 an Up without a Down changes nothing`() {
        val rig = WeekRig()
        assertEquals(GestureResult.NONE, rig.up(rig.x(1), rig.y(11), 100))
        assertEquals(GestureResult.NONE, rig.move(rig.x(1), rig.y(12), 150))
        assertEquals(TouchPhase.IDLE, rig.phase)
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.up(rig.x(1), rig.y(10, 30), 450)
        rig.take()
        assertEquals(GestureResult.NONE, rig.up(rig.x(1), rig.y(11), 600))
        assertNotNull(rig.selection)
    }

    @Test
    fun `10 a second Down without an Up ends the first touch cleanly`() {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.move(rig.x(1), rig.y(11, 30), 450)
        assertEquals(TouchPhase.DRAGGING, rig.phase)
        val down = rig.down(rig.x(3), rig.y(8), 1000)
        assertTrue(down.effects.any { it is GestureEffect.ShowSelection })
        assertEquals(TouchPhase.PRESSED, rig.phase)
        assertFalse(event(rig).dragging)
        // and a swipe in progress settles
        val swipe = WeekRig()
        swipe.down(swipe.x(2), swipe.y(8), 0)
        swipe.move(swipe.x(2) - 100f, swipe.y(8), 50)
        val again = swipe.down(swipe.x(2), swipe.y(8), 100)
        assertEquals(listOf<GestureEffect>(GestureEffect.SwipeProgress(0f)), again.effects)
    }

    @Test
    fun `10 two quick taps on free time while a selection exists only end the selection`() {
        val rig = WeekRig()
        rig.longPress(rig.x(1), rig.y(10, 30))
        rig.up(rig.x(1), rig.y(10, 30), 450)
        rig.take()
        val first = rig.tap(rig.x(4), rig.y(8), 1000)
        assertEquals(listOf<GestureEffect>(GestureEffect.ShowSelection(null)), first.effects)
        assertEquals(GestureResult.NONE, rig.tap(rig.x(4), rig.y(8), 1100))
    }

    @Test
    fun `10 a draft is not turned into a form by a double tap beside it`() {
        val rig = WeekRig()
        rig.longPress(rig.x(0), rig.y(10))
        rig.up(rig.x(0), rig.y(10), 450)
        rig.take()
        rig.tap(rig.x(4), rig.y(8), 1000)
        assertEquals(GestureResult.NONE, rig.tap(rig.x(4), rig.y(8), 1100))
        assertTrue(rig.take().none { it is GestureEffect.OpenNewForm })
    }

    @Test
    fun `GE-04 the effects of a tap on a changed single event come in the order end, save, open`() {
        val rig = movedMeetingToWednesday()
        val effects = rig.tap(rig.x(2), rig.y(12), 2000).effects
        assertEquals(3, effects.size)
        assertEquals(GestureEffect.ShowSelection(null), effects[0])
        assertIs<GestureEffect.CommitChange>(effects[1])
        assertEquals(GestureEffect.OpenDetail(ref(1)), effects[2])
    }
}
