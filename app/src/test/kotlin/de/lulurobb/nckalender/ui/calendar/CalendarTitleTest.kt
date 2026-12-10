package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.viewlogic.period.Period
import de.lulurobb.nckalender.viewlogic.period.PeriodTitle
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalendarTitleTest {

    private val long = listOf("Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober", "November", "Dezember")
    private val short = listOf("Jan.", "Feb.", "März", "Apr.", "Mai", "Juni", "Juli", "Aug.", "Sep.", "Okt.", "Nov.", "Dez.")

    private fun format(period: Period, weekNumbers: Boolean = true) =
        formatCalendarTitle(PeriodTitle.of(period, weekNumbers), long, short, "%1\$s %2\$d", "%1\$s / %2\$s %3\$d", "KW %1\$d")

    @Test
    fun `a week inside a month shows month year and the week number`() {
        val title = format(Period.WorkWeek(LocalDate.of(2026, 12, 7)))
        assertEquals("Dezember 2026", title.main)
        assertEquals("KW 50", title.secondary)
    }

    @Test
    fun `a week across the turn of the year shows two short months and the later year`() {
        val title = format(Period.Week(LocalDate.of(2026, 12, 28)))
        assertEquals("Dez. / Jan. 2027", title.main)
        assertEquals("KW 53", title.secondary)
    }

    @Test
    fun `the week number is left out when the setting is off`() {
        assertNull(format(Period.WorkWeek(LocalDate.of(2026, 12, 7)), weekNumbers = false).secondary)
    }
}
