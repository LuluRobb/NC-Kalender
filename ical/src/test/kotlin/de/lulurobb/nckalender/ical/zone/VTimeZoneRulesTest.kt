package de.lulurobb.nckalender.ical.zone

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.EventTime
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** AP-07 review: a VTIMEZONE that matches no platform zone converts with its own observances; zone names. */
class VTimeZoneRulesTest {

    private val berlin = Cal.berlin
    private val newYork = Cal.newYork

    /** An odd zone: +05:30 standard, +06:30 from the second Sunday of April to the first Sunday of October. */
    private val oddZone = arrayOf(
        "BEGIN:VTIMEZONE", "TZID:Cust3",
        "BEGIN:DAYLIGHT", "DTSTART:19700412T020000", "TZOFFSETFROM:+0530", "TZOFFSETTO:+0630", "RRULE:FREQ=YEARLY;BYMONTH=4;BYDAY=2SU", "END:DAYLIGHT",
        "BEGIN:STANDARD", "DTSTART:19701004T030000", "TZOFFSETFROM:+0630", "TZOFFSETTO:+0530", "RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=1SU", "END:STANDARD",
        "END:VTIMEZONE",
    )

    private fun document(vararg lines: String): IcsDocument = IcsParser.parse(Cal.calendar(*lines))

    @Test
    fun `an unmatched VTIMEZONE converts summer and winter with its own observances`() {
        val summer = Cal.expand(Cal.calendar(*oddZone, Cal.vevent("DTSTART;TZID=Cust3:20260715T100000", "DTEND;TZID=Cust3:20260715T110000")))
        val time = summer.occurrences.single().time as EventTime.Timed
        assertEquals(Instant.parse("2026-07-15T03:30:00Z"), time.start)
        assertFalse(summer.zoneExact)
        assertEquals("Cust3", summer.tzid)
        val winter = Cal.expand(Cal.calendar(*oddZone, Cal.vevent("DTSTART;TZID=Cust3:20260115T100000")))
        assertEquals(Instant.parse("2026-01-15T04:30:00Z"), (winter.occurrences.single().time as EventTime.Timed).start)
    }

    @Test
    fun `every occurrence of a series in an unmatched zone keeps its wall clock over the changes`() {
        val result = Cal.expand(
            Cal.calendar(*oddZone, Cal.vevent("DTSTART;TZID=Cust3:20260401T100000", "RRULE:FREQ=WEEKLY;COUNT=40")),
        )
        val starts = result.occurrences.map { (it.time as EventTime.Timed).start }
        assertTrue(Instant.parse("2026-04-01T04:30:00Z") in starts)   // standard time
        assertTrue(Instant.parse("2026-04-15T03:30:00Z") in starts)   // after the change in April
        assertTrue(Instant.parse("2026-10-14T04:30:00Z") in starts)   // after the change back in October
    }

    @Test
    fun `the resolver reports the zone as not exact and carries the rules`() {
        val resolved = Cal.resolver.resolve("Cust3", document(*oddZone), 2026, berlin)
        assertFalse(resolved.exact)
        assertNotNull(resolved.rules)
        assertEquals(ZoneOffset.ofHoursMinutes(5, 30), resolved.zoneId)
    }

    @Test
    fun `the standard offset is the one in effect in the year of the event`() {
        val doc = document(
            "BEGIN:VTIMEZONE", "TZID:Later",
            "BEGIN:STANDARD", "DTSTART:20000101T000000", "TZOFFSETFROM:+0617", "TZOFFSETTO:+0617", "END:STANDARD",
            "BEGIN:STANDARD", "DTSTART:20300101T000000", "TZOFFSETFROM:+0617", "TZOFFSETTO:+0917", "END:STANDARD",
            "END:VTIMEZONE",
        )
        assertEquals(ZoneOffset.ofHoursMinutes(6, 17), Cal.resolver.resolve("Later", doc, 2026, berlin).zoneId)
        assertEquals(ZoneOffset.ofHoursMinutes(9, 17), Cal.resolver.resolve("Later", doc, 2031, berlin).zoneId)
        val result = Cal.expand(
            Cal.calendar(
                "BEGIN:VTIMEZONE", "TZID:Later",
                "BEGIN:STANDARD", "DTSTART:20000101T000000", "TZOFFSETFROM:+0617", "TZOFFSETTO:+0617", "END:STANDARD",
                "BEGIN:STANDARD", "DTSTART:20300101T000000", "TZOFFSETFROM:+0617", "TZOFFSETTO:+0917", "END:STANDARD",
                "END:VTIMEZONE",
                Cal.vevent("DTSTART;TZID=Later:20260615T120000", "RRULE:FREQ=YEARLY;COUNT=6"),
            ),
        )
        val starts = result.occurrences.map { (it.time as EventTime.Timed).start }
        assertEquals(Instant.parse("2026-06-15T05:43:00Z"), starts.first())
        assertEquals(Instant.parse("2031-06-15T02:43:00Z"), starts.last())
    }

    @Test
    fun `Windows names are matched without regard to case and old abbreviations resolve`() {
        for (name in listOf("W. Europe Standard Time", "w. europe standard time", "W. EUROPE STANDARD TIME")) {
            assertEquals(berlin, Cal.resolver.resolve(name, null, 2026, newYork).zoneId, name)
        }
        assertEquals(ZoneId.of("Europe/London"), Cal.resolver.resolve("gmt standard time", null, 2026, newYork).zoneId)
        assertEquals(ZoneId.of("America/Los_Angeles"), Cal.resolver.resolve("PST", null, 2026, berlin).zoneId)
        assertTrue(Cal.resolver.resolve("PST", null, 2026, berlin).exact)
    }

    @Test
    fun `among equally matching zones a common one is preferred over the alphabetical first`() {
        val doc = document(
            "BEGIN:VTIMEZONE", "TZID:Custom Central",
            "BEGIN:DAYLIGHT", "DTSTART:19700329T020000", "TZOFFSETFROM:+0100", "TZOFFSETTO:+0200", "RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU", "END:DAYLIGHT",
            "BEGIN:STANDARD", "DTSTART:19701025T030000", "TZOFFSETFROM:+0200", "TZOFFSETTO:+0100", "RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU", "END:STANDARD",
            "END:VTIMEZONE",
        )
        val resolved = Cal.resolver.resolve("Custom Central", doc, 2026, newYork)
        assertTrue(resolved.exact)
        assertEquals(berlin, resolved.zoneId)
    }

    @Test
    fun `the year decides which transitions are compared - both sides`() {
        val doc = document(
            "BEGIN:VTIMEZONE", "TZID:Late DST",
            "BEGIN:STANDARD", "DTSTART:20301027T030000", "TZOFFSETFROM:+0200", "TZOFFSETTO:+0100", "RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU", "END:STANDARD",
            "BEGIN:DAYLIGHT", "DTSTART:20310330T020000", "TZOFFSETFROM:+0100", "TZOFFSETTO:+0200", "RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU", "END:DAYLIGHT",
            "END:VTIMEZONE",
        )
        val summer2031 = Cal.resolver.resolve("Late DST", doc, 2031, newYork)
        assertTrue(summer2031.exact)
        assertEquals(berlin.rules.getOffset(Instant.parse("2031-07-01T00:00:00Z")), summer2031.zoneId.rules.getOffset(Instant.parse("2031-07-01T00:00:00Z")))
        // 2026 sees no change before the rules start: a fixed offset of +02:00 (the TZOFFSETFROM of the first change), no match for Berlin.
        val in2026 = Cal.resolver.resolve("Late DST", doc, 2026, newYork)
        assertFalse(in2026.zoneId == berlin)
    }

    @Test
    fun `a fixed offset gets no VTIMEZONE`() {
        assertFailsWith<IllegalArgumentException> { VTimeZoneBuilder.build(ZoneOffset.ofHours(2), 2026) }
    }
}
