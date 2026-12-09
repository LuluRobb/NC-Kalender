package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.month.MonthGeometry
import de.lulurobb.nckalender.viewlogic.period.MonthGrid
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The geometry providers of the shown page never throw, also not when the page left during a touch (M2). */
class PageHostTest {

    private val week = GridGeometry(WeekGridLayout(listOf(LocalDate.of(2026, 12, 7)), emptyList(), emptyList(), 0), GridMetrics.fromDensity(1f), 100f, 100f, 60f, 0f)
    private val month = MonthGeometry(MonthGrid.of(YearMonth.of(2026, 12), WeekStart.MONDAY), 700f, 528f, 28f, 0f)

    @Test
    fun `without a page there is an empty geometry instead of an exception`() {
        val host = PageHost()
        assertFalse(host.hasWeek())
        assertFalse(host.hasMonth())
        assertEquals(1, host.weekGeometry().columnCount)
        assertTrue(host.monthGeometry().grid.rows in 4..6)
    }

    @Test
    fun `a page that left keeps its last geometry for the rest of the touch`() {
        val host = PageHost()
        host.week = { week }
        host.month = { month }
        assertTrue(host.hasWeek())
        assertSame(week, host.weekGeometry())
        assertSame(month, host.monthGeometry())
        host.week = null
        host.month = null
        assertFalse(host.hasWeek())
        assertSame(week, host.weekGeometry())
        assertSame(month, host.monthGeometry())
    }
}
