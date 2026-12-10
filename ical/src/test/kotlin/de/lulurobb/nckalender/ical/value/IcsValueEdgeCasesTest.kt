package de.lulurobb.nckalender.ical.value

import de.lulurobb.nckalender.ical.text.IcsParser
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Edge cases found in the review of the value classes (TE-12, TE-13). */
class IcsValueEdgeCasesTest {

    // ---- date-time ----

    @Test
    fun `only second 60 is clamped, 61 to 99 are rejected`() {
        assertEquals(59, (IcsDateTime.parse("20261231T235960") as IcsDateTime.Floating).dateTime.second)
        for (second in listOf("61", "75", "99")) {
            assertFailsWith<IcsValueException>(second) { IcsDateTime.parse("20261231T2359$second") }
        }
    }

    @Test
    fun `with VALUE=DATE the text must be exactly 8 digits`() {
        for (bad in listOf("20261209T000000", "2026120", "202612091", "", "2026-12-9")) {
            assertFailsWith<IcsValueException>(bad) { IcsDateTime.parse(bad, isDate = true) }
        }
        assertEquals("20261209", IcsDateTime.parse("20261209", isDate = true).format())
    }

    @Test
    fun `an empty TZID is rejected for a zoned value`() {
        assertFailsWith<IcsValueException> { IcsDateTime.parse("20261209T140000", tzid = "") }
        assertFailsWith<IcsValueException> { IcsDateTime.parse("20261209T140000", tzid = "  ") }
        assertFailsWith<IllegalArgumentException> { IcsDateTime.Zoned(java.time.LocalDateTime.of(2026, 12, 9, 14, 0), "") }
        // A UTC value or a date does not use the TZID.
        assertEquals(IcsDateTime.Utc(Instant.parse("2026-12-09T14:00:00Z")), IcsDateTime.parse("20261209T140000Z", tzid = ""))
        val property = IcsParser.parse("BEGIN:VCALENDAR${CRLF}DTSTART;TZID=:20261209T140000${CRLF}END:VCALENDAR$CRLF").root.property("DTSTART")!!
        assertNull(IcsDateTime.parseOrNull(property.value, property.paramValue("TZID")))
    }

    @Test
    fun `sub-second precision is not part of the format`() {
        assertFailsWith<IcsValueException> { IcsDateTime.parse("20261209T140000.5Z") }
        assertEquals("20261209T140000Z", IcsDateTime.Utc(Instant.parse("2026-12-09T14:00:00.987Z")).format())
    }

    // ---- duration ----

    @Test
    fun `huge duration fields are rejected at parse time`() {
        for (bad in listOf("P99999999999999999999D", "P2000000000D", "PT9999999999999H", "P1000000001W", "PT1000000001S")) {
            assertFailsWith<IcsValueException>(bad) { IcsDuration.parse(bad) }
            assertNull(IcsDuration.parseOrNull(bad))
        }
        assertEquals("P1000000000D", IcsDuration.parse("P1000000000D").format())
    }

    @Test
    fun `canonical output of a parsed duration`() {
        assertEquals("PT0S", IcsDuration.parse("-P0D").format())
        assertEquals("P9D", IcsDuration.parse("+P1W2D").format())
        assertEquals("PT15M", IcsDuration.parse("PT015M").format())
        assertEquals("PT90M", IcsDuration.parse("pt90m").format())
    }

    // ---- period ----

    @Test
    fun `a period needs date-times and a sensible order`() {
        for (bad in listOf("20261220/20261221", "20261220T150000Z/20261221", "20261220T160000Z/20261220T150000Z", "20261220T150000Z/-PT1H", "20261220T150000/20261219T150000")) {
            assertFailsWith<IcsValueException>(bad) { IcsPeriod.parse(bad) }
        }
    }

    @Test
    fun `a period with a plus sign duration is accepted as in the RFC`() {
        assertEquals(IcsDuration(hours = 1), IcsPeriod.parse("20261220T150000Z/+PT1H").duration)
        assertEquals("20261220T150000Z/PT1H", IcsPeriod.parse("20261220T150000Z/+PT1H").format())
    }

    @Test
    fun `an end equal to the start and ends of different forms are accepted`() {
        IcsPeriod.parse("20261220T150000Z/20261220T150000Z")
        IcsPeriod.parse("20261220T150000/20261220T150000Z")
    }

    private companion object {
        const val CRLF = "\r\n"
    }
}
