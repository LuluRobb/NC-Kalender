package de.lulurobb.nckalender.platform.notify

import de.lulurobb.nckalender.model.EventTime
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.test.assertEquals

/** The English reminder line (DA-04): English date pattern, 12 h clock when the device uses one. */
class ReminderTextFormatterEnglishTest {

    private fun formatter(timePattern: String) = ReminderTextFormatter(
        today = "Today",
        tomorrow = "Tomorrow",
        datePattern = "EEE, MMM d",
        timePattern = timePattern,
        allDaySingle = "%1\$s, all day",
        allDayRange = "%1\$s - %2\$s, all day",
        locale = Locale.ENGLISH,
    )

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 9)

    @Test
    fun `English time line on a 12 hour clock`() {
        val time = EventTime.Timed(Instant.parse("2026-12-11T08:30:00Z"), Instant.parse("2026-12-11T14:00:00Z"), "Europe/Berlin")
        // A no-break space before AM/PM, so the line never wraps between the time and AM/PM.
        assertEquals("Fri, Dec 11, 9:30\u00A0AM - 3:00\u00A0PM", formatter(TWELVE_HOUR_PATTERN).timeLine(time, today, zone))
        assertEquals("Fri, Dec 11, 09:30 - 15:00", formatter("HH:mm").timeLine(time, today, zone))
    }

    @Test
    fun `English all-day lines`() {
        val single = EventTime.AllDay(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 10))
        val range = EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11))
        assertEquals("Tomorrow, all day", formatter("HH:mm").timeLine(single, today, zone))
        assertEquals("Today - Fri, Dec 11, all day", formatter("HH:mm").timeLine(range, today, zone))
    }
}
