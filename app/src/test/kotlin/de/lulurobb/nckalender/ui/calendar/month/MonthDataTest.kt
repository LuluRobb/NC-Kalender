package de.lulurobb.nckalender.ui.calendar.month

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.settings.WeekStart
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MonthDataTest {

    private val zone = ZoneOffset.UTC
    private val december = YearMonth.of(2026, 12)

    private fun occ(id: Long, time: EventTime, title: String = "Event $id") = Occurrence(
        ref = OccurrenceRef(ObjectId(id), ""),
        calendarId = CalendarId(1),
        title = title,
        location = null,
        time = time,
        color = 0xFF2D6FD6.toInt(),
        isRecurring = false,
        readOnly = false,
        hasConflict = false,
    )

    private fun timed(id: Long, start: String, end: String) = occ(id, EventTime.Timed(Instant.parse(start), Instant.parse(end), "UTC"))

    private fun allDay(id: Long, from: Int, to: Int) = occ(id, EventTime.AllDay(LocalDate.of(2026, 12, from), LocalDate.of(2026, 12, to)))

    private fun build(list: List<Occurrence>, weekStart: WeekStart = WeekStart.MONDAY) = MonthData.build(december, weekStart, list, zone)

    @Test
    fun `the grid has the weeks of the month and one bar list per row`() {
        val data = build(emptyList())
        assertEquals(5, data.grid.rows)
        assertEquals(LocalDate.of(2026, 11, 30), data.grid.firstDay)
        assertEquals(5, data.weekBars.size)
        assertTrue(data.eventCounts.isEmpty())
    }

    @Test
    fun `a multi day event is a bar in every row it touches and counts on each of its days`() {
        val data = build(listOf(allDay(1, 10, 15)))
        // 7 December is a Monday: the 10th to 13th lie in the second row, the 14th and 15th in the third.
        assertEquals(listOf(0, 1, 1, 0, 0), data.weekBars.map { it.size })
        assertEquals(6, data.eventCounts.size)
        assertEquals(1, data.eventCounts[LocalDate.of(2026, 12, 12)])
        assertFalse(LocalDate.of(2026, 12, 16) in data.daysWithEvents)
    }

    @Test
    fun `timed events are bars of the days they touch and are not marked as all day bars`() {
        val data = build(listOf(timed(1, "2026-12-09T10:00:00Z", "2026-12-09T11:00:00Z"), allDay(2, 9, 9)))
        val inputs = data.weekBars[1]
        assertEquals(2, inputs.size)
        assertEquals(false, inputs.first { it.ref.objectId.value == 1L }.isBar)
        assertEquals(10 * 60, inputs.first { it.ref.objectId.value == 1L }.startMinute)
        assertEquals(true, inputs.first { it.ref.objectId.value == 2L }.isBar)
        assertEquals(2, data.eventCounts[LocalDate.of(2026, 12, 9)])
    }

    @Test
    fun `a timed event over midnight covers both days and one that ends at midnight only its own day`() {
        val data = build(
            listOf(
                timed(1, "2026-12-11T22:00:00Z", "2026-12-12T02:00:00Z"),
                timed(2, "2026-12-16T22:00:00Z", "2026-12-17T00:00:00Z"),
            ),
        )
        assertEquals(setOf(LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 16)), data.daysWithEvents)
    }

    @Test
    fun `the days of the neighbouring months in the grid count and events outside the grid are dropped`() {
        val data = build(
            listOf(
                allDay(1, 1, 1).copy(time = EventTime.AllDay(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 30))),
                occ(2, EventTime.AllDay(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 20))),
                occ(3, EventTime.AllDay(LocalDate.of(2027, 1, 3), LocalDate.of(2027, 1, 3))),
                occ(4, EventTime.AllDay(LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 4))),
            ),
        )
        assertEquals(setOf(LocalDate.of(2026, 11, 30), LocalDate.of(2027, 1, 3)), data.daysWithEvents)
        assertEquals(setOf(1L, 3L), data.weekBars.flatten().map { it.ref.objectId.value }.toSet())
    }

    @Test
    fun `an event of many years does not loop over its whole length`() {
        val data = build(listOf(occ(1, EventTime.AllDay(LocalDate.of(2000, 1, 1), LocalDate.of(2100, 1, 1)))))
        assertEquals(35, data.eventCounts.size)
    }

    @Test
    fun `the week start changes the rows`() {
        val sunday = build(listOf(allDay(1, 6, 6)), WeekStart.SUNDAY)
        assertEquals(LocalDate.of(2026, 11, 29), sunday.grid.firstDay)
        // Sunday 6 December starts the second row.
        assertEquals(listOf(0, 1, 0, 0, 0), sunday.weekBars.map { it.size })
    }

    @Test
    fun `the row layouts fit as many bars as the cell height allows and count the rest`() {
        val list = (1L..6L).map { allDay(it, 9, 9) }
        val data = build(list)
        // 90 dp: 3 rows fit, so 2 bars are shown and "+4" appears on the 9th (a Wednesday, column 2).
        val rows = data.rowLayouts(90f)
        assertEquals(2, rows[1].bars.size)
        assertEquals(4, rows[1].overflow[2])
        // 200 dp: everything fits.
        assertEquals(6, data.rowLayouts(200f)[1].bars.size)
    }
}
