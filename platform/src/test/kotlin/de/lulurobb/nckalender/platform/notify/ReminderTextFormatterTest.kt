package de.lulurobb.nckalender.platform.notify

import de.lulurobb.nckalender.model.EventTime
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.test.assertEquals

class ReminderTextFormatterTest {

    private val formatter = ReminderTextFormatter(
        today = "Heute",
        tomorrow = "Morgen",
        datePattern = "EEE, d. MMM",
        timePattern = "HH:mm",
        allDaySingle = "%1\$s, ganzt\u00e4gig",
        allDayRange = "%1\$s - %2\$s, ganzt\u00e4gig",
        locale = Locale.GERMAN,
    )
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 9)

    private fun timed(start: String, end: String) = EventTime.Timed(Instant.parse(start), Instant.parse(end), "Europe/Berlin")

    @Test
    fun `8-4 a timed event today shows Heute with start and end`() {
        assertEquals("Heute, 14:00 - 15:00", formatter.timeLine(timed("2026-12-09T13:00:00Z", "2026-12-09T14:00:00Z"), today, zone))
    }

    @Test
    fun `tomorrow is named and other days use the date pattern`() {
        assertEquals("Morgen, 09:30 - 10:00", formatter.timeLine(timed("2026-12-10T08:30:00Z", "2026-12-10T09:00:00Z"), today, zone))
        assertEquals("Fr., 11. Dez., 09:30 - 10:00", formatter.timeLine(timed("2026-12-11T08:30:00Z", "2026-12-11T09:00:00Z"), today, zone))
    }

    @Test
    fun `an event without duration shows only the start`() {
        assertEquals("Heute, 14:00", formatter.timeLine(timed("2026-12-09T13:00:00Z", "2026-12-09T13:00:00Z"), today, zone))
    }

    @Test
    fun `an event over midnight names the end day`() {
        assertEquals(
            "Heute, 23:00 - Morgen, 01:00",
            formatter.timeLine(timed("2026-12-09T22:00:00Z", "2026-12-10T00:00:00Z"), today, zone),
        )
    }

    @Test
    fun `times are shown in the zone of the device`() {
        assertEquals("Heute, 07:00 - 08:00", formatter.timeLine(timed("2026-12-09T12:00:00Z", "2026-12-09T13:00:00Z"), today, ZoneId.of("America/New_York")))
    }

    @Test
    fun `an all-day event shows the day and ganztaegig`() {
        assertEquals("Heute, ganzt\u00e4gig", formatter.timeLine(EventTime.AllDay(today, today), today, zone))
        assertEquals("Morgen, ganzt\u00e4gig", formatter.timeLine(EventTime.AllDay(today.plusDays(1), today.plusDays(1)), today, zone))
    }

    @Test
    fun `a multi-day all-day event shows first and last day`() {
        assertEquals(
            "Heute - Fr., 11. Dez., ganzt\u00e4gig",
            formatter.timeLine(EventTime.AllDay(today, today.plusDays(2)), today, zone),
        )
    }
}
