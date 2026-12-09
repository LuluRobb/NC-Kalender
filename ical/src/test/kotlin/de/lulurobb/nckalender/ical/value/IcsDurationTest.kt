package de.lulurobb.nckalender.ical.value

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class IcsDurationTest {

    @Test
    fun `typical alarm and event durations round trip as text`() {
        for (text in listOf("PT15M", "-PT15M", "PT0S", "-P1D", "P1D", "P2W", "-P1W", "PT1H", "PT1H30M", "P1DT2H3M4S", "-PT6H", "PT9H", "P15DT5H20S"))
            assertEquals(text, IcsDuration.parse(text).format(), text)
    }

    @Test
    fun `fields are read`() {
        assertEquals(IcsDuration(negative = true, minutes = 15), IcsDuration.parse("-PT15M"))
        assertEquals(IcsDuration(weeks = 2), IcsDuration.parse("P2W"))
        assertEquals(IcsDuration(days = 1, hours = 2, minutes = 3, seconds = 4), IcsDuration.parse("P1DT2H3M4S"))
        assertEquals(IcsDuration(minutes = 90), IcsDuration.parse("+PT90M"))
        assertEquals(IcsDuration(hours = 1), IcsDuration.parse("pt1h"))
    }

    @Test
    fun `weeks together with days are written as days`() {
        val tolerated = IcsDuration.parse("P1W2D")
        assertEquals(9, tolerated.calendarDays)
        assertEquals("P9D", tolerated.format())
    }

    @Test
    fun `zero is written as PT0S whatever its form`() {
        assertTrue(IcsDuration.parse("P0D").isZero)
        assertEquals("PT0S", IcsDuration.parse("P0D").format())
        assertEquals("PT0S", IcsDuration.parse("-PT0S").format())
    }

    @Test
    fun `invalid durations are rejected`() {
        for (bad in listOf("", "P", "PT", "1D", "PT15", "P1DT", "15M", "PTM", "P-1D", "PT1.5H", "P1Y")) {
            assertFailsWith<IcsValueException>(bad) { IcsDuration.parse(bad) }
        }
    }

    @Test
    fun `builders give canonical forms`() {
        assertEquals("PT1H30M", IcsDuration.ofSeconds(5400).format())
        assertEquals("-PT15M", IcsDuration.ofSeconds(-900).format())
        assertEquals("-P1D", IcsDuration.ofDays(-1).format())
        assertEquals("P2W", IcsDuration.ofWeeks(2).format())
        assertEquals("PT0S", IcsDuration.ofSeconds(0).format())
        assertEquals("PT1H", IcsDuration.ofSeconds(3600).negate().negate().format())
    }

    @Test
    fun `days are calendar days across a DST change but hours are exact time`() {
        val berlin = ZoneId.of("Europe/Berlin")
        // 28 Mar 2026 12:00 CET, DST starts on 29 Mar 2026 at 02:00.
        val start = ZonedDateTime.of(2026, 3, 28, 12, 0, 0, 0, berlin)
        assertEquals(ZonedDateTime.of(2026, 3, 29, 12, 0, 0, 0, berlin), IcsDuration.parse("P1D").addTo(start))
        assertEquals(ZonedDateTime.of(2026, 3, 29, 13, 0, 0, 0, berlin), IcsDuration.parse("PT24H").addTo(start))
        assertEquals(ZonedDateTime.of(2026, 3, 27, 12, 0, 0, 0, berlin), IcsDuration.parse("-P1D").addTo(start))
    }

    @Test
    fun `an all-day trigger is computed on local time`() {
        // Day before at 18:00 relative to 00:00 of the day: -PT6H; the day before at 09:00: -PT15H.
        val midnight = LocalDateTime.of(2026, 3, 30, 0, 0)
        assertEquals(LocalDateTime.of(2026, 3, 29, 18, 0), IcsDuration.parse("-PT6H").addTo(midnight))
        assertEquals(LocalDateTime.of(2026, 3, 29, 9, 0), IcsDuration.parse("-PT15H").addTo(midnight))
        assertEquals(LocalDateTime.of(2026, 3, 29, 0, 0), IcsDuration.parse("-P1D").addTo(midnight))
        assertEquals(LocalDateTime.of(2026, 3, 30, 9, 0), IcsDuration.parse("PT9H").addTo(midnight))
    }

    @Test
    fun `adding to a UTC instant`() {
        val start = Instant.parse("2026-12-09T13:00:00Z")
        assertEquals(Instant.parse("2026-12-09T12:45:00Z"), IcsDuration.parse("-PT15M").addTo(start))
        assertEquals(Instant.parse("2026-12-10T13:00:00Z"), IcsDuration.parse("P1D").addTo(start))
        assertEquals(Instant.parse("2026-12-23T13:00:00Z"), IcsDuration.parse("P2W").addTo(start))
    }

    @Test
    fun `nominal duration counts a day as 24 hours`() {
        assertEquals(Duration.ofHours(25), IcsDuration.parse("P1DT1H").toNominalDuration())
        assertEquals(Duration.ofMinutes(-15), IcsDuration.parse("-PT15M").toNominalDuration())
    }
}
