package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.state.MutableClock
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.TimeSource
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DayTimeAndAboutTest {

    private val berlin = ZoneId.of("Europe/Berlin")
    private val time = TimeSource(MutableClock(TEST_NOW)) { berlin }

    @Test
    fun `today and yesterday are told in the zone of the device`() {
        // 10:00 UTC is 11:00 in Berlin.
        assertEquals(DayTime.Today(LocalTime.of(11, 0)), dayTimeOf(TEST_NOW, time))
        assertEquals(DayTime.Today(LocalTime.of(0, 30)), dayTimeOf(Instant.parse("2026-12-08T23:30:00Z"), time))
        assertEquals(DayTime.Yesterday(LocalTime.of(23, 59)), dayTimeOf(Instant.parse("2026-12-08T22:59:00Z"), time))
        assertEquals(DayTime.Earlier(LocalDate.of(2026, 12, 7), LocalTime.of(9, 15)), dayTimeOf(Instant.parse("2026-12-07T08:15:00Z"), time))
    }

    @Test
    fun `the date and clock are formatted in German`() {
        assertEquals("09:05", formatClock(LocalTime.of(9, 5)))
        assertEquals("Mi., 9. Dez.", formatShortDate(LocalDate.of(2026, 12, 9)))
        assertEquals("9. Dez. 2026", formatLongDate(LocalDate.of(2026, 12, 9)))
    }

    @Test
    fun `about info reads version, build day and short commit`() {
        val info = aboutInfo("0.1.0", "2026-12-09T23:30:00Z", "3F9C2A1D8E7B6A5948372615049382716AABBCCD", time)
        assertEquals("0.1.0", info.version)
        assertEquals(LocalDate.of(2026, 12, 10), info.buildDate)
        assertEquals("3F9C2A1", info.commit)
    }

    @Test
    fun `a local build has no build day and no commit`() {
        val info = aboutInfo("0.1.0-dev", "", "", time)
        assertNull(info.buildDate)
        assertNull(info.commit)
        assertEquals("0.1.0-dev", info.version)
    }

    @Test
    fun `an unreadable build time counts as unknown`() {
        assertNull(aboutInfo("1", "yesterday", "abc1234", time).buildDate)
        assertEquals("abc1234", aboutInfo("1", "", " abc1234 ", time).commit)
    }
}
