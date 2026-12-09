package de.lulurobb.nckalender.ui.calendar.day

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.ui.calendar.month.monthCellDescription
import de.lulurobb.nckalender.viewlogic.agenda.AgendaItem
import de.lulurobb.nckalender.viewlogic.agenda.AgendaRow
import de.lulurobb.nckalender.viewlogic.agenda.AgendaSpanText
import de.lulurobb.nckalender.viewlogic.agenda.AgendaTime
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgendaTextsTest {

    private val texts = AgendaTexts(
        allDay = "Ganztägig",
        begin = "Beginn",
        end = "Ende",
        shortDate = "%1\$s., %2\$d. %3\$s",
        periodDays = "%1\$s - %2\$s",
        periodTimes = "%1\$s, %2\$s - %3\$s, %4\$s",
        withLocation = "%1\$s · %2\$s",
        weekdaysShort = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"),
        monthsShort = listOf("Jan.", "Feb.", "März", "Apr.", "Mai", "Juni", "Juli", "Aug.", "Sep.", "Okt.", "Nov.", "Dez."),
    )

    @Test
    fun `the time column of each kind of time`() {
        assertEquals(TimeColumn("Ganztägig", null, allDay = true), texts.timeColumn(AgendaTime.AllDay))
        assertEquals(TimeColumn("09:30", "10:15", false), texts.timeColumn(AgendaTime.Range(LocalTime.of(9, 30), LocalTime.of(10, 15))))
        assertEquals(TimeColumn("22:00", "Beginn", false), texts.timeColumn(AgendaTime.StartOnly(LocalTime.of(22, 0))))
        assertEquals(TimeColumn("02:00", "Ende", false), texts.timeColumn(AgendaTime.EndOnly(LocalTime.of(2, 0))))
    }

    @Test
    fun `an end at midnight reads 24 00`() {
        assertEquals("24:00", texts.timeColumn(AgendaTime.Range(LocalTime.of(20, 0), LocalTime.MIDNIGHT, endsAtMidnight = true)).second)
        assertEquals("24:00", texts.timeColumn(AgendaTime.EndOnly(LocalTime.MIDNIGHT, endsAtMidnight = true)).first)
        assertEquals("00:00", texts.timeColumn(AgendaTime.Range(LocalTime.MIDNIGHT, LocalTime.of(1, 0))).first)
    }

    @Test
    fun `the sub line joins the period and the location`() {
        val days = AgendaSpanText.Days(LocalDate.of(2026, 12, 11), LocalDate.of(2026, 12, 13))
        assertEquals("Fr., 11. Dez. - So., 13. Dez. · Harzer Hexenstieg", texts.subLine(days, "Harzer Hexenstieg"))
        assertEquals("Fr., 11. Dez. - So., 13. Dez.", texts.subLine(days, null))
        assertEquals("Büro", texts.subLine(null, "Büro"))
        assertNull(texts.subLine(null, null))
    }

    @Test
    fun `the period of a multi day event with times shows date and time at both ends`() {
        val span = AgendaSpanText.DateTimes(LocalDateTime.of(2026, 3, 27, 22, 0), LocalDateTime.of(2026, 3, 28, 2, 0))
        assertEquals("Fr., 27. März, 22:00 - Sa., 28. März, 02:00", texts.subLine(span, null))
    }

    @Test
    fun `the keys of the list are unique even for a repeated occurrence`() {
        val row = AgendaRow(
            ref = OccurrenceRef(ObjectId(1), ""),
            calendarId = CalendarId(1), title = "A", color = 0, time = AgendaTime.AllDay, spanText = null,
            location = null, isPast = false, hasConflict = false, readOnly = false,
        )
        val items = listOf(
            AgendaItem.Row(row),
            AgendaItem.Row(row),
            AgendaItem.Separator,
            AgendaItem.NowMarker(LocalTime.NOON),
        )
        val keys = agendaKeys(items)
        assertEquals(4, keys.toSet().size)
        assertTrue(keys[0] != keys[1])
    }

    @Test
    fun `the description of a month cell lists the parts that exist`() {
        assertEquals("Mittwoch, 9. Dezember", monthCellDescription("Mittwoch, 9. Dezember", null, null))
        assertEquals("Heute, Mittwoch, 9. Dezember, ausgewählt, 3 Termine", monthCellDescription("Heute, Mittwoch, 9. Dezember", "ausgewählt", "3 Termine"))
    }
}
