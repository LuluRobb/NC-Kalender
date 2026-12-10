package de.lulurobb.nckalender.ui.calendar.month

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The pixel geometry of the month page and the rectangles of its bars (DESIGN 6.5), on the JVM. */
class MonthGeometryTest {

    private val grid = MonthGrid.of(YearMonth.of(2026, 12), WeekStart.MONDAY)

    /** 5 rows at density 2: page 800 x 1400 px, 144 px of bottom padding, week numbers on. */
    private fun geometry(density: Float = 2f, kw: Boolean = true) = MonthMetrics.geometry(grid, 800f, 1400f, 144f, density, kw)

    @Test
    fun `the page is the weekday row plus rows of equal height above the bottom padding`() {
        val g = geometry()
        assertEquals(56f, g.headerHeight)
        assertEquals(56f, g.weekNumberWidth)
        assertEquals(1256f, g.height)
        assertEquals((1256f - 56f) / 5f, g.rowHeight)
        assertEquals((800f - 56f) / 7f, g.cellWidth)
    }

    @Test
    fun `without week numbers the column has no width`() {
        val g = geometry(kw = false)
        assertEquals(0f, g.weekNumberWidth)
        assertEquals(800f / 7f, g.cellWidth)
    }

    @Test
    fun `a bar starts 30 dp below the top of its row, is 16 dp high and 1 dp inside its cells`() {
        val g = geometry()
        val rect = MonthMetrics.barRect(g, 2f, row = 1, firstColumn = 2, lastColumn = 4, barRow = 0)
        val rowTop = 56f + g.rowHeight
        assertEquals(56f + 2 * g.cellWidth + 2f, rect.left, 0.01f)
        assertEquals(56f + 5 * g.cellWidth - 2f, rect.right, 0.01f)
        assertEquals(rowTop + 60f, rect.top, 0.01f)
        assertEquals(32f, rect.height, 0.01f)
    }

    @Test
    fun `the next bar row is 18 dp lower`() {
        val g = geometry()
        val first = MonthMetrics.barRect(g, 2f, 0, 0, 0, barRow = 0)
        val second = MonthMetrics.barRect(g, 2f, 0, 0, 0, barRow = 1)
        assertEquals(36f, second.top - first.top, 0.01f)
    }

    @Test
    fun `a bar over one cell is as wide as the cell minus the two insets`() {
        val g = geometry(density = 1f)
        val rect = MonthMetrics.barRect(g, 1f, 0, 6, 6, 0)
        assertEquals(g.cellWidth - 2f, rect.width, 0.01f)
    }

    @Test
    fun `the parts of a bar over days of other months are found`() {
        val g = geometry(density = 1f, kw = false)
        // The first row is 30 November to 6 December: Monday 30 November is the only other month day.
        val rect = MonthMetrics.barRect(g, 1f, 0, 0, 2, 0)
        val dimmed = MonthMetrics.dimmedSegments(g, 0, 0, 2, rect)
        assertEquals(1, dimmed.size)
        assertEquals(rect.left, dimmed[0].first, 0.01f)
        assertEquals(g.cellWidth, dimmed[0].second, 0.01f)
        // A bar in the middle of the month has none.
        assertTrue(MonthMetrics.dimmedSegments(g, 1, 0, 6, MonthMetrics.barRect(g, 1f, 1, 0, 6, 0)).isEmpty())
    }

    @Test
    fun `a row lower than 46 dp is compact`() {
        // 5 rows in 1256 px at density 2: 240 px = 120 dp per row.
        assertFalse(MonthMetrics.isCompact(geometry(), 2f))
        // A landscape phone: about 200 dp for the five rows and the weekday row of 28 dp.
        val low = MonthMetrics.geometry(grid, 800f, 200f, 0f, 1f, true)
        assertTrue(low.rowHeight < 46f)
        assertTrue(MonthMetrics.isCompact(low, 1f))
        assertFalse(MonthMetrics.isCompact(MonthMetrics.geometry(grid, 800f, 28f + 5 * 46f, 0f, 1f, true), 1f))
    }

    private fun event(id: Long, day: Int) = Occurrence(
        ref = OccurrenceRef(ObjectId(id), ""),
        calendarId = CalendarId(1),
        title = "Event $id",
        location = null,
        time = EventTime.AllDay(LocalDate.of(2026, 12, day), LocalDate.of(2026, 12, day)),
        color = 0xFF2D6FD6.toInt(),
        isRecurring = false,
        readOnly = false,
        hasConflict = false,
    )

    @Test
    fun `compact rows have no bars and count all events of each day`() {
        val data = MonthData.build(YearMonth.of(2026, 12), WeekStart.MONDAY, listOf(event(1, 9), event(2, 9), event(3, 9), event(4, 10)), ZoneOffset.UTC)
        val compact = data.rowLayouts(MonthData.COMPACT_ROW_DP - 1f)
        assertTrue(compact.all { it.bars.isEmpty() })
        // 9 December is a Wednesday (column 2) of the second row, 10 December the Thursday.
        assertEquals(listOf(0, 0, 3, 1, 0, 0, 0), compact[1].overflow)
        // A cell of 80 dp has room for one bar row and the "+N" row: the first bar row (two bars) is shown.
        assertEquals(2, data.rowLayouts(80f)[1].bars.size)
    }
}
