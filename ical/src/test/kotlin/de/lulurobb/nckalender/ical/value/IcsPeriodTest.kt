package de.lulurobb.nckalender.ical.value

import java.time.Instant
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class IcsPeriodTest {

    @Test
    fun `a period with an end is read and written`() {
        val period = IcsPeriod.parse("20261220T150000Z/20261220T160000Z")
        assertEquals(IcsDateTime.Utc(Instant.parse("2026-12-20T15:00:00Z")), period.start)
        assertEquals(IcsDateTime.Utc(Instant.parse("2026-12-20T16:00:00Z")), period.end)
        assertEquals("20261220T150000Z/20261220T160000Z", period.format())
    }

    @Test
    fun `a period with a duration is read and written`() {
        val period = IcsPeriod.parse("20261221T150000Z/PT1H30M")
        assertEquals(IcsDuration(hours = 1, minutes = 30), period.duration)
        assertEquals("20261221T150000Z/PT1H30M", period.format())
    }

    @Test
    fun `the zone applies to start and end`() {
        val period = IcsPeriod.parse("20261221T150000/20261221T160000", tzid = "Europe/Berlin")
        assertEquals(IcsDateTime.Zoned(LocalDateTime.of(2026, 12, 21, 16, 0), "Europe/Berlin"), period.end)
    }

    @Test
    fun `a list of periods is read`() {
        val list = IcsPeriod.parseList("20261220T150000Z/20261220T160000Z,20261221T150000Z/PT90M")
        assertEquals(2, list.size)
        assertEquals("20261221T150000Z/PT90M", list[1].format())
    }

    @Test
    fun `invalid periods are rejected`() {
        for (bad in listOf("", "20261220T150000Z", "20261220T150000Z/", "a/b", "20261220T150000Z/PT1H/PT2H")) {
            assertFailsWith<IcsValueException>(bad) { IcsPeriod.parse(bad) }
        }
    }
}
