package de.lulurobb.nckalender.viewlogic.grid

import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.viewlogic.BERLIN
import de.lulurobb.nckalender.viewlogic.allDay
import de.lulurobb.nckalender.viewlogic.date
import de.lulurobb.nckalender.viewlogic.instant
import de.lulurobb.nckalender.viewlogic.occurrence
import de.lulurobb.nckalender.viewlogic.onDay
import de.lulurobb.nckalender.viewlogic.ref
import de.lulurobb.nckalender.viewlogic.timed
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Density 1 (one pixel per dp): hour column 50, header 56, bar 18 plus gap 4, minimum block 20, handle area 44.
 * Five columns of 100 px (work week, width 550), hour height 60, viewport 1500 (the whole day).
 */
class GridGeometryTest {

    private val monday: LocalDate = date(2026, 12, 7)
    private val days = (0..4).map { monday.plusDays(it.toLong()) }
    private val metrics = GridMetrics.fromDensity(1f)

    private fun geometry(
        list: List<Occurrence>,
        scrollY: Float = 0f,
        hourHeight: Float = 60f,
        viewport: Float = 1500f,
        width: Float = 550f,
    ): GridGeometry {
        val min = LaneLayout.minVisualMinutes(metrics.minBlockHeight, hourHeight)
        return GridGeometry(WeekGridLayout.build(days, list, BERLIN, min), metrics, width, viewport, hourHeight, scrollY)
    }

    private fun at(x: Float, y: Float) = Offset2(x, y)

    /** Screen y of a time of day at hour height 60, no scroll, no bars: header 56 plus minutes. */
    private fun y(hour: Int, minute: Int = 0) = 56f + hour * 60f + minute

    /** Centre x of day column [c]. */
    private fun cx(c: Int) = 50f + c * 100f + 50f

    private val meeting = onDay(1, days[1], 10 to 0, 12 to 0, "Meeting")
    private val locked = onDay(2, days[2], 10 to 0, 12 to 0, "Locked", readOnly = true)

    @Test
    fun `layout measures`() {
        val g = geometry(listOf(occurrence(3, allDay(days[0], days[1]))), viewport = 600f)
        assertEquals(100f, g.columnWidth)
        assertEquals(30f, g.allDayHeight)
        assertEquals(86f, g.gridTop)
        assertEquals(1440f + 160f - 600f, g.maxScrollY)
        assertEquals(150f, g.columnLeft(1))
        assertEquals(2, g.columnAt(260f))
        assertEquals(0, g.columnAt(10f))
        assertEquals(4, g.columnAt(900f))
        assertEquals(days[3], g.dayAt(360f))
    }

    @Test
    fun `GE-02 free time reports the day and the minute under the finger`() {
        val g = geometry(emptyList())
        assertEquals(GridHit.FreeTime(days[0], 8 * 60 + 15), g.hitTest(at(cx(0), y(8, 15))))
        assertEquals(GridHit.FreeTime(days[4], 0), g.hitTest(at(cx(4), 56f)))
        assertEquals(GridHit.FreeTime(days[4], 1439), g.hitTest(at(cx(4), 56f + 1499f)))
    }

    @Test
    fun `free time follows the scroll position`() {
        val g = geometry(emptyList(), scrollY = 300f, viewport = 600f)
        assertEquals(GridHit.FreeTime(days[0], 5 * 60 + 10), g.hitTest(at(cx(0), 56f + 10f)))
        assertEquals(5f * 60f + 10f, g.minuteAt(66f))
        assertEquals(66f, g.yOfMinute(310f))
        val end = geometry(emptyList(), scrollY = 840f, viewport = 600f)
        assertEquals(GridHit.FreeTime(days[0], 1439), end.hitTest(at(cx(0), 655f)))
    }

    @Test
    fun `GE-04 an event reports its reference and whether it is writable`() {
        val g = geometry(listOf(meeting, locked))
        assertEquals(GridHit.Event(ref(1), writable = true), g.hitTest(at(cx(1), y(11))))
        assertEquals(GridHit.Event(ref(2), writable = false), g.hitTest(at(cx(2), y(11))))
        assertEquals(GridHit.FreeTime(days[1], 12 * 60 + 30), g.hitTest(at(cx(1), y(12, 30))))
    }

    @Test
    fun `AN-10 overlapping events are hit in their own lane`() {
        val a = onDay(1, days[0], 10 to 0, 12 to 0)
        val b = onDay(2, days[0], 11 to 0, 13 to 0)
        val g = geometry(listOf(a, b))
        assertEquals(GridHit.Event(ref(1), true), g.hitTest(at(50f + 25f, y(11, 30))))
        assertEquals(GridHit.Event(ref(2), true), g.hitTest(at(50f + 75f, y(11, 30))))
        assertTrue(g.hitTest(at(50f + 75f, y(10, 30))) is GridHit.FreeTime)
    }

    @Test
    fun `a very short event is still as high as the minimum block`() {
        val short = onDay(1, days[0], 10 to 0, 10 to 5)
        val g = geometry(listOf(short))
        assertEquals(GridHit.Event(ref(1), true), g.hitTest(at(cx(0), y(10, 15))))
        assertTrue(g.hitTest(at(cx(0), y(10, 25))) is GridHit.FreeTime)
    }

    @Test
    fun `hits above the viewport and in the hour column are outside or header`() {
        val g = geometry(listOf(meeting))
        assertEquals(GridHit.Outside, g.hitTest(at(20f, y(11))))
        assertEquals(GridHit.DayHeader(days[2]), g.hitTest(at(cx(2), 20f)))
        assertEquals(GridHit.Outside, g.hitTest(at(20f, 20f)))
        assertEquals(GridHit.Outside, g.hitTest(at(cx(1), 56f + 1500f + 5f)))
        assertEquals(GridHit.Outside, g.hitTest(at(560f, y(11))))
    }

    @Test
    fun `AN-12 bars and the free strip`() {
        val bar = occurrence(5, allDay(days[1], days[2]), title = "Trip")
        val ro = occurrence(6, allDay(days[3]), title = "Holiday", readOnly = true)
        val g = geometry(listOf(bar, ro))
        // one row: 4 margin, bars from y 60 to 78, 4 gap and 4 margin, strip to 86
        assertEquals(GridHit.AllDayBar(ref(5), true), g.hitTest(at(cx(2), 60f)))
        assertEquals(GridHit.AllDayBar(ref(6), false), g.hitTest(at(cx(3), 60f)))
        assertEquals(GridHit.AllDayFree(days[0]), g.hitTest(at(cx(0), 60f)))
        assertEquals(GridHit.AllDayFree(days[4]), g.hitTest(at(cx(4), 76f)))
    }

    @Test
    fun `AN-12 a second row of bars is found at its own height`() {
        val a = occurrence(5, allDay(days[0], days[1]))
        val b = occurrence(6, allDay(days[1], days[2]))
        val g = geometry(listOf(a, b))
        assertEquals(52f, g.allDayHeight)
        assertEquals(GridHit.AllDayBar(ref(5), true), g.hitTest(at(cx(1), 60f)))
        assertEquals(GridHit.AllDayBar(ref(6), true), g.hitTest(at(cx(1), 56f + 22f + 5f)))
        assertEquals(108f, g.gridTop)
    }

    @Test
    fun `GE-03 the handles of a selected block sit on the top and bottom edge`() {
        val g = geometry(listOf(meeting))
        val selection = GridSelection.Event(ref(1), column = 1, startMinute = 600, endMinute = 720)
        assertEquals(GridHit.Handle(ref(1), HandleEdge.TOP), g.hitTest(at(cx(1), y(10) + 10f), selection))
        assertEquals(GridHit.Handle(ref(1), HandleEdge.TOP), g.hitTest(at(cx(1), y(10) - 20f), selection))
        assertEquals(GridHit.Handle(ref(1), HandleEdge.BOTTOM), g.hitTest(at(cx(1), y(12) - 10f), selection))
        assertEquals(GridHit.Event(ref(1), true), g.hitTest(at(cx(1), y(11)), selection))
        // beside the handle the block body is hit
        assertEquals(GridHit.Event(ref(1), true), g.hitTest(at(cx(1) + 40f, y(10) + 5f), selection))
    }

    @Test
    fun `GE-03 without a selection there are no handles`() {
        val g = geometry(listOf(meeting))
        assertEquals(GridHit.Event(ref(1), true), g.hitTest(at(cx(1), y(10) + 10f)))
    }

    @Test
    fun `DESIGN 7 on a block lower than 44 the handles reach only outward`() {
        val short = onDay(1, days[1], 10 to 0, 10 to 30)
        val g = geometry(listOf(short))
        val selection = GridSelection.Event(ref(1), 1, 600, 630)
        // block is 30 high: inside belongs to the block, above the top edge to the top handle, below the bottom to the bottom one
        assertEquals(GridHit.Event(ref(1), true), g.hitTest(at(cx(1), y(10) + 5f), selection))
        assertEquals(GridHit.Event(ref(1), true), g.hitTest(at(cx(1), y(10, 25)), selection))
        assertEquals(GridHit.Handle(ref(1), HandleEdge.TOP), g.hitTest(at(cx(1), y(10) - 5f), selection))
        assertEquals(GridHit.Handle(ref(1), HandleEdge.TOP), g.hitTest(at(cx(1), y(10) - 40f), selection))
        assertEquals(GridHit.Handle(ref(1), HandleEdge.BOTTOM), g.hitTest(at(cx(1), y(10, 30) + 5f), selection))
        assertEquals(GridHit.Handle(ref(1), HandleEdge.BOTTOM), g.hitTest(at(cx(1), y(10, 30) + 40f), selection))
        assertTrue(g.hitTest(at(cx(1), y(10, 30) + 50f), selection) is GridHit.FreeTime)
    }

    @Test
    fun `GE-02 draft and its handles`() {
        val g = geometry(emptyList())
        val draft = GridSelection.Draft(column = 2, startMinute = 9 * 60, endMinute = 10 * 60)
        assertEquals(GridHit.Draft, g.hitTest(at(cx(2), y(9, 30)), draft))
        assertEquals(GridHit.DraftHandle(HandleEdge.BOTTOM), g.hitTest(at(cx(2), y(10) - 5f), draft))
        assertEquals(GridHit.DraftHandle(HandleEdge.TOP), g.hitTest(at(cx(2), y(9) + 5f), draft))
        assertTrue(g.hitTest(at(cx(3), y(9, 30)), draft) is GridHit.FreeTime)
    }

    @Test
    fun `GE-03 the selection rectangle replaces the block while it is dragged`() {
        val g = geometry(listOf(meeting))
        // dragged to Thursday 14:00 to 16:00, full width of the column
        val selection = GridSelection.Event(ref(1), column = 3, startMinute = 840, endMinute = 960)
        assertEquals(GridHit.Event(ref(1), true), g.hitTest(at(cx(3), y(15)), selection))
        assertTrue(g.hitTest(at(cx(1), y(11)), selection) is GridHit.FreeTime)
    }

    @Test
    fun `GE-09 a selected bar has handles left and right`() {
        val bar = occurrence(5, allDay(days[1], days[3]), title = "Trip")
        val g = geometry(listOf(bar))
        val selection = GridSelection.Bar(ref(5), firstColumn = 1, lastColumn = 3, row = 0)
        // the bar spans x 150 to 450 and y 56 to 74
        assertEquals(GridHit.BarHandle(ref(5), HandleSide.LEFT), g.hitTest(at(155f, 65f), selection))
        assertEquals(GridHit.BarHandle(ref(5), HandleSide.RIGHT), g.hitTest(at(445f, 65f), selection))
        assertEquals(GridHit.AllDayBar(ref(5), true), g.hitTest(at(300f, 65f), selection))
        assertEquals(GridHit.AllDayBar(ref(5), true), g.hitTest(at(300f, 65f)))
    }

    @Test
    fun `GE-09 on a bar narrower than two handle areas the handles reach outward`() {
        // five columns of 80 px: the bar of column 1 spans x 130 to 210
        val bar = occurrence(5, allDay(days[1]), title = "Trip")
        val g = geometry(listOf(bar), width = 450f)
        val selection = GridSelection.Bar(ref(5), 1, 1, 0)
        assertEquals(GridHit.BarHandle(ref(5), HandleSide.LEFT), g.hitTest(at(120f, 65f), selection))
        assertEquals(GridHit.BarHandle(ref(5), HandleSide.RIGHT), g.hitTest(at(220f, 65f), selection))
        assertEquals(GridHit.AllDayBar(ref(5), true), g.hitTest(at(170f, 65f), selection))
    }

    @Test
    fun `GE-12 a narrow bar at the right edge gets its right handle inside`() {
        // the bar of column 4 spans x 370 to 450 and nothing lies to its right
        val bar = occurrence(5, allDay(days[4]), title = "Trip")
        val g = geometry(listOf(bar), width = 450f)
        val selection = GridSelection.Bar(ref(5), 4, 4, 0)
        assertEquals(GridHit.BarHandle(ref(5), HandleSide.RIGHT), g.hitTest(at(440f, 65f), selection))
        assertEquals(GridHit.AllDayBar(ref(5), true), g.hitTest(at(390f, 65f), selection))
    }

    @Test
    fun `a free tap in the all-day strip stays free even with a timed selection`() {
        val g = geometry(listOf(occurrence(5, allDay(days[0]))))
        val selection = GridSelection.Event(ref(1), 1, 600, 720)
        assertEquals(GridHit.AllDayFree(days[2]), g.hitTest(at(cx(2), 60f), selection))
    }

    @Test
    fun `week layout splits bars from blocks and keeps only visible days`() {
        val overMidnight = occurrence(7, timed(instant(2026, 12, 8, 22), instant(2026, 12, 9, 2)), title = "Night")
        val outside = onDay(8, date(2026, 12, 12), 10 to 0, 11 to 0)
        val layout = WeekGridLayout.build(days, listOf(meeting, overMidnight, outside), BERLIN, 20)
        assertEquals(listOf(ref(1)), layout.events.map { it.ref })
        assertEquals(1, layout.events.single().column)
        assertEquals(listOf(ref(7)), layout.bars.map { it.ref })
        assertEquals(1, layout.barRows)
    }

    @Test
    fun `blocks of an event over midnight on a day clip to 24 hours`() {
        val late = onDay(9, days[0], 23 to 0, 23 to 59)
        val layout = WeekGridLayout.build(days, listOf(late), BERLIN, 20)
        assertEquals(1439, layout.events.single().placement.endMinute)
    }


    @Test
    fun `DESIGN 5-2 the time axis has 160 dp of space below the 24 hours`() {
        val g = geometry(emptyList(), viewport = 600f)
        assertEquals(160f, g.metrics.bottomPadding)
        assertEquals(1440f + 160f, g.contentHeight)
        assertEquals(1000f, g.maxScrollY)
        val end = geometry(emptyList(), scrollY = 1000f, viewport = 600f)
        // the last slot of the day lies 160 above the bottom, the padding below it behaves like the last slot
        assertEquals(GridHit.FreeTime(days[0], 1439), end.hitTest(at(cx(0), 56f + 599f)))
        assertEquals(GridHit.FreeTime(days[0], 1439), end.hitTest(at(cx(0), 56f + 450f)))
        assertEquals(GridHit.FreeTime(days[0], 1439), end.hitTest(at(cx(0), 56f + 100f + 440f)))
    }

    @Test
    fun `a selected bar never returns a handle for a tap in the day header`() {
        val bar = occurrence(5, allDay(days[1], days[3]), title = "Trip")
        val g = geometry(listOf(bar))
        val selection = GridSelection.Bar(ref(5), 1, 3, 0)
        // the handle area is 44 high around the bar and reaches up to y 43, the header ends at 56
        assertEquals(GridHit.DayHeader(days[1]), g.hitTest(at(155f, 50f), selection))
        assertEquals(GridHit.DayHeader(days[3]), g.hitTest(at(445f, 45f), selection))
        assertEquals(GridHit.BarHandle(ref(5), HandleSide.LEFT), g.hitTest(at(155f, 60f), selection))
    }

    @Test
    fun `m1 bars that start on the same day are ordered by their start time`() {
        val late = occurrence(1, timed(instant(2026, 12, 8, 22), instant(2026, 12, 9, 2)), title = "Late")
        val early = occurrence(2, timed(instant(2026, 12, 8, 6), instant(2026, 12, 9, 2)), title = "Early")
        val whole = occurrence(3, allDay(date(2026, 12, 8), date(2026, 12, 9)), title = "Whole")
        val layout = WeekGridLayout.build(days, listOf(late, early, whole), BERLIN, 20)
        // all three cover Tuesday and Wednesday: all-day (0) first, then 06:00, then 22:00
        assertEquals(listOf(ref(3), ref(2), ref(1)), layout.bars.map { it.ref })
        assertEquals(listOf(0, 1, 2), layout.bars.map { it.placement.row })
    }

    @Test
    fun `DESIGN 5-3 the strip has 4 dp above the first row and 4 dp below the last, none without bars`() {
        val bar = occurrence(5, allDay(days[1], days[2]), title = "Trip")
        val g = geometry(listOf(bar))
        assertEquals(60f, g.barRect(1, 2, 0).top)
        assertEquals(78f, g.barRect(1, 2, 0).bottom)
        assertEquals(30f, g.allDayHeight)
        assertEquals(GridHit.AllDayFree(days[1]), g.hitTest(at(cx(1), 58f)))
        assertEquals(GridHit.AllDayBar(ref(5), true), g.hitTest(at(cx(1), 60f)))
        assertEquals(GridHit.AllDayFree(days[1]), g.hitTest(at(cx(1), 84f)))
        assertEquals(GridHit.FreeTime(days[1], 0), g.hitTest(at(cx(1), 86f)))
        val none = geometry(emptyList())
        assertEquals(0f, none.allDayHeight)
        assertEquals(56f, none.gridTop)
    }
}
