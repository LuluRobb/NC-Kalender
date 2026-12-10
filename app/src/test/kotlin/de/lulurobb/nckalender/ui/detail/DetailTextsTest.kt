package de.lulurobb.nckalender.ui.detail

import de.lulurobb.nckalender.ui.form.DateTexts
import de.lulurobb.nckalender.ui.form.XmlTextSource
import de.lulurobb.nckalender.ui.form.date
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals

class DetailTextsTest {

    private val source = XmlTextSource()
    private val texts = DetailTexts(source, DateTexts(source))

    @Test
    fun `an all-day event of one day`() {
        val lines = texts.timeLines(TimeView.AllDay(date(2026, 12, 11), date(2026, 12, 11)))
        assertEquals(TimeLines("Freitag, 11. Dezember 2026", "Ganztägig"), lines)
    }

    @Test
    fun `an all-day event of several days counts the days`() {
        assertEquals(
            TimeLines("Fr., 11. Dez. bis Sonntag, 13. Dezember 2026", "Ganztägig, 3 Tage"),
            texts.timeLines(TimeView.AllDay(date(2026, 12, 11), date(2026, 12, 13))),
        )
        assertEquals(
            "Ganztägig, 2 Tage",
            texts.timeLines(TimeView.AllDay(date(2026, 12, 11), date(2026, 12, 12))).secondary,
        )
    }

    @Test
    fun `a timed event of one day`() {
        val lines = texts.timeLines(TimeView.Timed(LocalDateTime.of(2026, 12, 10, 14, 0), LocalDateTime.of(2026, 12, 10, 15, 30)))
        assertEquals(TimeLines("Donnerstag, 10. Dezember 2026", "14:00 - 15:30"), lines)
    }

    @Test
    fun `a timed event that ends at midnight belongs to its day and reads 24 00`() {
        val lines = texts.timeLines(TimeView.Timed(LocalDateTime.of(2026, 12, 10, 20, 0), LocalDateTime.of(2026, 12, 11, 0, 0)))
        assertEquals(TimeLines("Donnerstag, 10. Dezember 2026", "20:00 - 24:00"), lines)
    }

    @Test
    fun `a timed event over several days`() {
        val lines = texts.timeLines(TimeView.Timed(LocalDateTime.of(2026, 12, 11, 22, 0), LocalDateTime.of(2026, 12, 12, 2, 0)))
        assertEquals(TimeLines("Fr., 11. Dez., 22:00", "bis Sa., 12. Dez., 02:00"), lines)
    }

    @Test
    fun `an event without duration shows one clock time range`() {
        val at = LocalDateTime.of(2026, 12, 10, 8, 0)
        assertEquals("08:00 - 08:00", texts.timeLines(TimeView.Timed(at, at)).secondary)
    }

    @Test
    fun `the calendar note tells how the calendar reached the user`() {
        assertEquals("Eigener Kalender", texts.calendarNote(CalendarLine("A", null, CalendarRelation.OWN, false)))
        assertEquals("Mit dir geteilt - nur lesen", texts.calendarNote(CalendarLine("A", null, CalendarRelation.SHARED, true)))
        assertEquals("Gruppenkalender", texts.calendarNote(CalendarLine("A", null, CalendarRelation.GROUP, false)))
        assertEquals("Abonnement - nur lesen", texts.calendarNote(CalendarLine("A", null, CalendarRelation.SUBSCRIPTION, true)))
    }
}
