package de.lulurobb.nckalender.ical.recur

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.Cal.keys
import de.lulurobb.nckalender.ical.Cal.starts
import de.lulurobb.nckalender.model.EventTime
import java.time.Duration
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Zones, DST, UNTIL and EXDATE forms, RDATE, all-day and durations (WH-01 to WH-04, TE-12). */
class RecurrenceExpanderTest {

    private fun timed(spec: OccurrenceSpec): EventTime.Timed = spec.time as EventTime.Timed

    // ---- single events and durations ----

    @Test
    fun `a single event gives one occurrence with an empty key`() {
        val result = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261209T140000", "DTEND;TZID=Europe/Berlin:20261209T150000")
        val only = result.occurrences.single()
        assertEquals("", only.recurrenceKey)
        assertFalse(only.isOverride)
        assertEquals(EventTime.Timed(java.time.Instant.parse("2026-12-09T13:00:00Z"), java.time.Instant.parse("2026-12-09T14:00:00Z"), "Europe/Berlin"), only.time)
    }

    @Test
    fun `without an end a timed event has no length and an all-day event one day`() {
        val timed = Cal.expandEvent("DTSTART:20261209T140000Z").occurrences.single().time as EventTime.Timed
        assertEquals(timed.start, timed.end)
        assertEquals("UTC", timed.zoneId)
        assertEquals(
            EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9)),
            Cal.expandEvent("DTSTART;VALUE=DATE:20261209").occurrences.single().time,
        )
    }

    @Test
    fun `an all-day end is exclusive and a bad end counts as one day`() {
        assertEquals(
            EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 27)),
            Cal.expandEvent("DTSTART;VALUE=DATE:20261224", "DTEND;VALUE=DATE:20261228").occurrences.single().time,
        )
        assertEquals(
            EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9)),
            Cal.expandEvent("DTSTART;VALUE=DATE:20261209", "DTEND;VALUE=DATE:20261209").occurrences.single().time,
        )
        assertEquals(
            EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)),
            Cal.expandEvent("DTSTART;VALUE=DATE:20261209", "DURATION:P3D").occurrences.single().time,
        )
    }

    @Test
    fun `a day in a duration is a calendar day and hours are exact time`() {
        val day = timed(Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261024T120000", "DURATION:P1D").occurrences.single())
        assertEquals(Duration.ofHours(25), Duration.between(day.start, day.end))
        val hours = timed(Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261024T120000", "DURATION:PT24H").occurrences.single())
        assertEquals(Duration.ofHours(24), Duration.between(hours.start, hours.end))
        val minutes = timed(Cal.expandEvent("DTSTART:20261209T140000Z", "DURATION:PT1H30M").occurrences.single())
        assertEquals(Duration.ofMinutes(90), Duration.between(minutes.start, minutes.end))
    }

    @Test
    fun `a series keeps the length of the master`() {
        val result = Cal.expandEvent(
            "DTSTART;TZID=Europe/Berlin:20261019T090000", "DTEND;TZID=Europe/Berlin:20261019T103000", "RRULE:FREQ=WEEKLY;COUNT=3",
        )
        assertTrue(result.occurrences.all { Duration.between(timed(it).start, timed(it).end) == Duration.ofMinutes(90) })
    }

    @Test
    fun `an event without DTSTART gives nothing`() {
        assertEquals(emptyList(), Cal.expandEvent("SUMMARY:x").occurrences)
    }

    // ---- DST and zones ----

    @Test
    fun `a weekly series in a zone keeps the wall clock time over the end of DST`() {
        val result = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261019T090000", "RRULE:FREQ=WEEKLY;COUNT=3")
        assertEquals(listOf("2026-10-19T07:00:00Z", "2026-10-26T08:00:00Z", "2026-11-02T08:00:00Z"), result.starts())
        assertEquals("Europe/Berlin", timed(result.occurrences[0]).zoneId)
    }

    @Test
    fun `a weekly series in a zone keeps the wall clock time over the start of DST`() {
        val result = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20260322T090000", "RRULE:FREQ=WEEKLY;COUNT=3")
        assertEquals(listOf("2026-03-22T08:00:00Z", "2026-03-29T07:00:00Z", "2026-04-05T07:00:00Z"), result.starts())
    }

    @Test
    fun `a time in the DST gap moves forward`() {
        val result = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20260327T023000", "RRULE:FREQ=DAILY;COUNT=3")
        assertEquals(listOf("20260327T023000", "20260328T023000", "20260329T023000"), result.keys())
        // 02:30 on 29 March 2026 does not exist: 02:30 with the offset before the gap is 01:30 UTC.
        assertEquals(listOf("2026-03-27T01:30:00Z", "2026-03-28T01:30:00Z", "2026-03-29T01:30:00Z"), result.starts())
    }

    @Test
    fun `a time in the DST overlap uses the first occurrence`() {
        val result = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261024T023000", "RRULE:FREQ=DAILY;COUNT=3")
        assertEquals(listOf("2026-10-24T00:30:00Z", "2026-10-25T00:30:00Z", "2026-10-26T01:30:00Z"), result.starts())
    }

    @Test
    fun `a UTC series keeps the UTC time and writes keys with Z`() {
        val result = Cal.expandEvent("DTSTART:20261024T090000Z", "RRULE:FREQ=DAILY;COUNT=3")
        assertEquals(listOf("2026-10-24T09:00:00Z", "2026-10-25T09:00:00Z", "2026-10-26T09:00:00Z"), result.starts())
        assertEquals(listOf("20261024T090000Z", "20261025T090000Z", "20261026T090000Z"), result.keys())
    }

    @Test
    fun `a floating series keeps the local time in the device zone`() {
        val berlin = Cal.expandEvent("DTSTART:20261024T090000", "RRULE:FREQ=DAILY;COUNT=3", deviceZone = Cal.berlin)
        assertEquals(listOf("2026-10-24T07:00:00Z", "2026-10-25T08:00:00Z", "2026-10-26T08:00:00Z"), berlin.starts())
        assertNull(timed(berlin.occurrences[0]).zoneId)
        val newYork = Cal.expandEvent("DTSTART:20261024T090000", "RRULE:FREQ=DAILY;COUNT=3", deviceZone = Cal.newYork)
        assertEquals(listOf("2026-10-24T13:00:00Z", "2026-10-25T13:00:00Z", "2026-10-26T13:00:00Z"), newYork.starts())
    }

    @Test
    fun `an unknown TZID without VTIMEZONE falls back to the device zone`() {
        assertEquals(listOf("2026-11-18T09:00:00Z"), Cal.expandEvent("DTSTART;TZID=Nowhere/Land:20261118T100000", deviceZone = Cal.berlin).starts())
        assertEquals(listOf("2026-11-18T15:00:00Z"), Cal.expandEvent("DTSTART;TZID=Nowhere/Land:20261118T100000", deviceZone = Cal.newYork).starts())
    }

    @Test
    fun `an Outlook event with a Windows zone name is placed in the right zone`() {
        val text = Cal.calendar(
            "BEGIN:VTIMEZONE", "TZID:W. Europe Standard Time",
            "BEGIN:STANDARD", "DTSTART:16010101T030000", "TZOFFSETFROM:+0200", "TZOFFSETTO:+0100", "RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=-1SU;BYMONTH=10", "END:STANDARD",
            "BEGIN:DAYLIGHT", "DTSTART:16010101T020000", "TZOFFSETFROM:+0100", "TZOFFSETTO:+0200", "RRULE:FREQ=YEARLY;INTERVAL=1;BYDAY=-1SU;BYMONTH=3", "END:DAYLIGHT",
            "END:VTIMEZONE",
            Cal.vevent("DTSTART;TZID=W. Europe Standard Time:20261118T100000", "DTEND;TZID=W. Europe Standard Time:20261118T113000"),
        )
        val time = timed(Cal.expand(text, deviceZone = Cal.newYork).occurrences.single())
        assertEquals("2026-11-18T09:00:00Z", time.start.toString())
        assertEquals("2026-11-18T10:30:00Z", time.end.toString())
        assertEquals("Europe/Berlin", time.zoneId)
    }

    // ---- UNTIL and EXDATE ----

    @Test
    fun `UNTIL as UTC time cuts a zoned series exactly`() {
        val inclusive = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261229T090000", "RRULE:FREQ=DAILY;UNTIL=20261231T080000Z")
        assertEquals(listOf("20261229T090000", "20261230T090000", "20261231T090000"), inclusive.keys())
        val exclusive = Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261229T090000", "RRULE:FREQ=DAILY;UNTIL=20261231T075959Z")
        assertEquals(listOf("20261229T090000", "20261230T090000"), exclusive.keys())
    }

    @Test
    fun `UNTIL as date works for all-day and for timed series`() {
        assertEquals(
            listOf("20261229", "20261230", "20261231"),
            Cal.expandEvent("DTSTART;VALUE=DATE:20261229", "RRULE:FREQ=DAILY;UNTIL=20261231").keys(),
        )
        assertEquals(
            listOf("20261229T090000", "20261230T090000", "20261231T090000"),
            Cal.expandEvent("DTSTART;TZID=Europe/Berlin:20261229T090000", "RRULE:FREQ=DAILY;UNTIL=20261231").keys(),
        )
    }

    @Test
    fun `UNTIL as UTC time cuts an all-day series like the web calendar writes it`() {
        // 31 December 00:00 in Berlin is 30 December 23:00 UTC, 1 January 00:00 is 31 December 23:00 UTC.
        val result = Cal.expandEvent("DTSTART;VALUE=DATE:20261229", "RRULE:FREQ=DAILY;UNTIL=20261231T225959Z")
        assertEquals(listOf("20261229", "20261230", "20261231"), result.keys())
    }

    @Test
    fun `EXDATE in another form than DTSTART removes the right instance`() {
        val result = Cal.expandEvent(
            "DTSTART;TZID=Europe/Berlin:20261005T093000", "RRULE:FREQ=WEEKLY;COUNT=5",
            "EXDATE:20261012T073000Z", // 09:30 in Berlin (CEST)
            "EXDATE;TZID=Europe/Berlin:20261026T093000",
            "EXDATE;VALUE=DATE:20261102",
        )
        assertEquals(listOf("20261005T093000", "20261019T093000"), result.keys())
    }

    @Test
    fun `EXDATE does not reduce COUNT`() {
        val result = Cal.expandEvent("DTSTART:20261005T093000", "RRULE:FREQ=DAILY;COUNT=4", "EXDATE:20261006T093000")
        assertEquals(listOf("20261005T093000", "20261007T093000", "20261008T093000"), result.keys())
    }

    @Test
    fun `EXDATE can remove the first instance`() {
        val result = Cal.expandEvent("DTSTART:20261005T093000", "RRULE:FREQ=DAILY;COUNT=3", "EXDATE:20261005T093000")
        assertEquals(listOf("20261006T093000", "20261007T093000"), result.keys())
    }

    @Test
    fun `all-day EXDATE removes the all-day instance`() {
        val result = Cal.expandEvent("DTSTART;VALUE=DATE:20261201", "RRULE:FREQ=DAILY;COUNT=4", "EXDATE;VALUE=DATE:20261202,20261203")
        assertEquals(listOf("20261201", "20261204"), result.keys())
    }

    // ---- RDATE and several rules ----

    @Test
    fun `RDATE adds instances in any form`() {
        val result = Cal.expandEvent(
            "DTSTART;TZID=Europe/Berlin:20261005T093000", "RRULE:FREQ=WEEKLY;COUNT=2",
            "RDATE;TZID=Europe/Berlin:20261007T150000",
            "RDATE:20261014T120000Z",
            "RDATE;TZID=Europe/Berlin:20261005T093000", // same as DTSTART, no duplicate
        )
        assertEquals(listOf("20261005T093000", "20261007T150000", "20261012T093000", "20261014T140000"), result.keys())
    }

    @Test
    fun `RDATE as period brings its own length`() {
        val result = Cal.expandEvent(
            "DTSTART;TZID=Europe/Berlin:20261005T093000", "DTEND;TZID=Europe/Berlin:20261005T100000",
            "RDATE;VALUE=PERIOD:20261020T080000Z/PT2H,20261021T080000Z/20261021T083000Z",
        )
        assertEquals(listOf("20261005T093000", "20261020T100000", "20261021T100000"), result.keys())
        val lengths = result.occurrences.map { Duration.between(timed(it).start, timed(it).end).toMinutes() }
        assertEquals(listOf(30L, 120L, 30L), lengths)
    }

    @Test
    fun `an event with only RDATE is a series`() {
        val result = Cal.expandEvent("DTSTART:20261005T093000Z", "RDATE:20261012T093000Z")
        assertEquals(listOf("20261005T093000Z", "20261012T093000Z"), result.keys())
    }

    @Test
    fun `several RRULE lines are united and reported`() {
        val result = Cal.expandEvent(
            "DTSTART:20261005T093000", "RRULE:FREQ=WEEKLY;COUNT=2", "RRULE:FREQ=MONTHLY;COUNT=2",
        )
        assertTrue(result.multipleRules)
        assertEquals(listOf("20261005T093000", "20261012T093000", "20261105T093000"), result.keys())
    }

    @Test
    fun `an unreadable rule is reported and the start stays`() {
        val result = Cal.expandEvent("DTSTART:20261005T093000", "RRULE:FREQ=BOGUS")
        assertTrue(result.invalidRule)
        assertEquals(listOf("20261005T093000"), result.keys())
        val noFreq = Cal.expandEvent("DTSTART:20261005T093000", "RRULE:COUNT=3")
        assertTrue(noFreq.invalidRule)
    }

    // ---- safety limit ----

    @Test
    fun `an endless series is cut at 5000 instances`() {
        val result = Cal.expandEvent("DTSTART:20261001T090000Z", "RRULE:FREQ=DAILY")
        assertTrue(result.truncated)
        assertEquals(5000, result.occurrences.size)
    }

    @Test
    fun `an endless series inside a normal window is complete`() {
        val window = Cal.window("2026-12-01T00:00:00Z", "2027-01-01T00:00:00Z")
        val result = Cal.expandEvent("DTSTART:20200101T090000Z", "RRULE:FREQ=DAILY", window = window)
        assertFalse(result.truncated)
        assertEquals(31, result.occurrences.size)
    }

    @Test
    fun `an instance that overlaps the window start is included`() {
        val window = Cal.window("2026-12-09T14:30:00Z", "2026-12-09T16:00:00Z")
        val result = Cal.expandEvent("DTSTART:20261209T140000Z", "DTEND:20261209T150000Z", window = window)
        assertEquals(1, result.occurrences.size)
        val after = Cal.expandEvent("DTSTART:20261209T140000Z", "DTEND:20261209T150000Z", window = Cal.window("2026-12-09T15:00:00Z", "2026-12-09T16:00:00Z"))
        assertEquals(0, after.occurrences.size)
    }
}
