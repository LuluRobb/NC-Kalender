package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.event.EditorTestSupport.NEW_UID
import de.lulurobb.nckalender.ical.event.EditorTestSupport.assertOnlyTouched
import de.lulurobb.nckalender.ical.event.EditorTestSupport.berlin
import de.lulurobb.nckalender.ical.event.EditorTestSupport.changed
import de.lulurobb.nckalender.ical.event.EditorTestSupport.diff
import de.lulurobb.nckalender.ical.event.EditorTestSupport.editor
import de.lulurobb.nckalender.ical.event.EditorTestSupport.fieldsOf
import de.lulurobb.nckalender.ical.event.EditorTestSupport.keys
import de.lulurobb.nckalender.ical.event.EditorTestSupport.line
import de.lulurobb.nckalender.ical.event.EditorTestSupport.lines
import de.lulurobb.nckalender.ical.event.EditorTestSupport.now
import de.lulurobb.nckalender.ical.event.EditorTestSupport.starts
import de.lulurobb.nckalender.ical.event.EditorTestSupport.timed
import de.lulurobb.nckalender.ical.event.EditorTestSupport.titleOf
import de.lulurobb.nckalender.ical.event.EditorTestSupport.utc
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** WH-05, WH-06, TE-13, 6.7: changing and deleting parts of a series, splitting like the Nextcloud web calendar. */
class SeriesEditingTest {

    /** Weekly on Mondays from Monday 2026-10-12 18:00 Berlin, ten times. Keys 20261012T180000, 20261019T180000, ... */
    private fun weekly(vararg extra: String, rule: String = "RRULE:FREQ=WEEKLY;COUNT=10", start: String = "DTSTART;TZID=Europe/Berlin:20261012T180000", end: String = "DTEND;TZID=Europe/Berlin:20261012T190000") =
        Cal.calendar(Cal.vevent(start, end, rule, "SUMMARY:Course", "SEQUENCE:1", *extra))

    private fun edit(ics: String, key: String, fields: EventFields, scope: SeriesScope) = editor.apply(ics, key, fields, scope, now, berlin, emptyList())

    private fun split(result: EditResult): EditResult.Split {
        assertTrue(result is EditResult.Split, "expected Split but was $result")
        return result
    }

    private val nov2 = "20261102T180000"

    // ---- only this occurrence ----

    @Test
    fun `WH-06 THIS creates an override with the change and leaves every master line alone`() {
        val ics = weekly()
        val result = changed(edit(ics, nov2, fieldsOf(ics, nov2).copy(title = "One-off"), SeriesScope.THIS))
        val (removed, added) = diff(ics, result)
        assertTrue(removed.isEmpty(), "nothing of the master is touched: $removed")
        assertTrue(added.contains("RECURRENCE-ID;TZID=Europe/Berlin:20261102T180000"))
        assertTrue(added.contains("DTSTART;TZID=Europe/Berlin:20261102T180000"))
        assertTrue(added.contains("DTEND;TZID=Europe/Berlin:20261102T190000"))
        assertTrue(added.contains("SUMMARY:One-off"))
        assertTrue(added.none { it.startsWith("RRULE") || it.startsWith("EXDATE") })
        assertTrue(added.contains("SEQUENCE:1"), "no time change: the copied SEQUENCE stays")
        assertEquals("One-off", titleOf(result, nov2))
        assertEquals("Course", titleOf(result, "20261109T180000"))
        assertEquals(10, keys(result).size)
        assertEquals(2, IcsParser.parse(result).events.size)
    }

    @Test
    fun `THIS with a new time moves only this occurrence and raises SEQUENCE of the override`() {
        val ics = weekly()
        val result = changed(edit(ics, nov2, fieldsOf(ics, nov2).copy(time = timed("2026-11-02T18:00:00Z", "2026-11-02T19:30:00Z")), SeriesScope.THIS))
        assertTrue(diff(ics, result).first.isEmpty())
        assertTrue(diff(ics, result).second.contains("DTSTART;TZID=Europe/Berlin:20261102T190000"))
        assertTrue(diff(ics, result).second.contains("DTEND;TZID=Europe/Berlin:20261102T203000"))
        assertTrue(diff(ics, result).second.contains("SEQUENCE:2"))
        assertTrue(utc("2026-11-02T18:00:00Z") in starts(result))
        assertEquals(10, keys(result).size)
    }

    @Test
    fun `an existing override is changed in place`() {
        val withOverride = weekly(
            "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT15M", "END:VALARM",
        ) + ""
        val text = Cal.calendar(
            Cal.vevent("DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261026T180000", "DTSTART;TZID=Europe/Berlin:20261027T190000", "DTEND;TZID=Europe/Berlin:20261027T203000", "SUMMARY:Moved", "SEQUENCE:1"),
        )
        val key = "20261026T180000"
        val result = changed(edit(text, key, fieldsOf(text, key).copy(title = "Moved again"), SeriesScope.THIS))
        assertOnlyTouched(text, result, "SUMMARY", "DTSTAMP", "LAST-MODIFIED")
        assertEquals("Moved again", titleOf(result, key))
        assertEquals(2, IcsParser.parse(result).events.size)
        assertNotNull(withOverride)
    }

    @Test
    fun `THIS without a change gives Unchanged and no override`() {
        val ics = weekly()
        assertEquals(EditResult.Unchanged, edit(ics, nov2, fieldsOf(ics, nov2), SeriesScope.THIS))
    }

    @Test
    fun `THIS in a zone that cannot be resolved keeps the TZID of the series`() {
        val ics = weekly(start = "DTSTART;TZID=Odd Zone:20261012T180000", end = "DTEND;TZID=Odd Zone:20261012T190000")
        val result = changed(edit(ics, nov2, fieldsOf(ics, nov2).copy(title = "Renamed"), SeriesScope.THIS))
        assertTrue(diff(ics, result).second.contains("DTSTART;TZID=Odd Zone:20261102T180000"))
    }

    @Test
    fun `a recurrence choice is ignored for THIS`() {
        val ics = weekly()
        val fields = fieldsOf(ics, nov2).copy(title = "One-off", recurrence = RecurrenceChoice.Set(RecurrenceSpec(Frequency.DAILY)))
        val result = changed(edit(ics, nov2, fields, SeriesScope.THIS))
        assertEquals(1, lines(result, "RRULE").size)
        assertEquals("RRULE:FREQ=WEEKLY;COUNT=10", line(result, "RRULE"))
    }

    // ---- all occurrences ----

    @Test
    fun `ALL changes the master only`() {
        val ics = weekly()
        val result = changed(edit(ics, "20261109T180000", fieldsOf(ics, "20261109T180000").copy(title = "Winter course", location = "Annex"), SeriesScope.ALL))
        assertOnlyTouched(ics, result, "SUMMARY", "LOCATION", "SEQUENCE", "DTSTAMP", "LAST-MODIFIED")
        assertEquals("Winter course", titleOf(result, "20261012T180000"))
    }

    @Test
    fun `6_7 ALL with a moved start moves EXDATE and the overrides with it`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course",
                "EXDATE;TZID=Europe/Berlin:20261026T180000",
            ),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261102T180000", "DTSTART;TZID=Europe/Berlin:20261103T180000", "DTEND;TZID=Europe/Berlin:20261103T190000", "SUMMARY:Moved"),
        )
        // Nov 9, 18:00 CET becomes 19:00: the whole series moves one hour.
        val fields = fieldsOf(ics, "20261109T180000").copy(time = timed("2026-11-09T18:00:00Z", "2026-11-09T19:00:00Z"))
        val result = changed(edit(ics, "20261109T180000", fields, SeriesScope.ALL))
        assertEquals("DTSTART;TZID=Europe/Berlin:20261012T190000", line(result, "DTSTART;TZID=Europe/Berlin:20261012"))
        assertEquals("EXDATE;TZID=Europe/Berlin:20261026T190000", line(result, "EXDATE"))
        assertEquals("RECURRENCE-ID;TZID=Europe/Berlin:20261102T190000", line(result, "RECURRENCE-ID"))
        assertTrue(lines(result, "DTSTART").contains("DTSTART;TZID=Europe/Berlin:20261103T190000"), "the override moves with its identity")
        val keys = keys(result)
        assertEquals(9, keys.size, "ten minus the excluded one")
        assertTrue("20261026T190000" !in keys)
        assertEquals("Moved", titleOf(result, "20261102T190000"))
        assertEquals("SEQUENCE:1", line(result, "SEQUENCE"), "a missing SEQUENCE becomes 1")
    }

    @Test
    fun `WH-05 ALL with a shift by a day moves the weekdays of the rule`() {
        val ics = weekly(rule = "RRULE:FREQ=WEEKLY;BYDAY=MO,WE;COUNT=10")
        // Monday Oct 19 18:00 moved to Tuesday Oct 20: Monday and Wednesday become Tuesday and Thursday.
        val key = "20261019T180000"
        val fields = fieldsOf(ics, key).copy(time = timed("2026-10-20T16:00:00Z", "2026-10-20T17:00:00Z"))
        val result = changed(edit(ics, key, fields, SeriesScope.ALL))
        assertEquals("RRULE:FREQ=WEEKLY;BYDAY=TU,TH;COUNT=10", line(result, "RRULE"))
        assertEquals("DTSTART;TZID=Europe/Berlin:20261013T180000", line(result, "DTSTART"))
        assertEquals("20261013T180000", keys(result).first())
        assertEquals(10, keys(result).size)
    }

    @Test
    fun `WH-05 ALL with a day of the month or an n-th weekday follows the new start`() {
        val monthly = weekly(rule = "RRULE:FREQ=MONTHLY;BYMONTHDAY=12;COUNT=6")
        val key = "20261112T180000"
        val moved = changed(edit(monthly, key, fieldsOf(monthly, key).copy(time = timed("2026-11-13T17:00:00Z", "2026-11-13T18:00:00Z")), SeriesScope.ALL))
        assertEquals("RRULE:FREQ=MONTHLY;BYMONTHDAY=13;COUNT=6", line(moved, "RRULE"))
        val nth = weekly(rule = "RRULE:FREQ=MONTHLY;BYDAY=2MO;COUNT=6", start = "DTSTART;TZID=Europe/Berlin:20261012T180000")
        val nthKey = "20261109T180000"
        val movedNth = changed(edit(nth, nthKey, fieldsOf(nth, nthKey).copy(time = timed("2026-11-10T17:00:00Z", "2026-11-10T18:00:00Z")), SeriesScope.ALL))
        assertEquals("RRULE:FREQ=MONTHLY;BYDAY=2TU;COUNT=6", line(movedNth, "RRULE"))
    }

    @Test
    fun `14_1 Nr 13 ALL with a day shift of a rule the form cannot show is rejected, a time shift is not`() {
        val ics = IcsFixtures.read("09-rdate-bysetpos.ics")
        val key = keys(ics).first()
        val fields = fieldsOf(ics, key)
        val time = fields.time as de.lulurobb.nckalender.model.EventTime.Timed
        val dayShift = fields.copy(time = timed(time.start.plusSeconds(86_400).toString(), time.end.plusSeconds(86_400).toString()))
        assertEquals(EditResult.Rejected(ChangeRejection.SCOPE_NOT_ALLOWED), edit(ics, key, dayShift, SeriesScope.ALL))
        val timeShift = fields.copy(time = timed(time.start.plusSeconds(3600).toString(), time.end.plusSeconds(3600).toString()))
        assertTrue(edit(ics, key, timeShift, SeriesScope.ALL) is EditResult.Changed)
        assertEquals(setOf(SeriesScope.THIS), EditorTestSupport.series.allowedScopes(ics, keys(ics)[2], dayShift = true, deviceZone = berlin))
    }

    // ---- this and all following: the split (6.7) ----

    @Test
    fun `6_7 splitting writes UNTIL on the old series and a new object for the rest`() {
        val ics = weekly()
        val result = split(edit(ics, nov2, fieldsOf(ics, nov2).copy(title = "Winter course"), SeriesScope.THIS_AND_FOLLOWING))

        // Old series: UNTIL = start of the chosen occurrence in UTC minus one second, COUNT gone, sibling link, SEQUENCE + 1.
        val old = result.oldText
        assertEquals("RRULE:FREQ=WEEKLY;UNTIL=20261102T165959Z", line(old, "RRULE"))
        assertEquals("RELATED-TO;RELTYPE=SIBLING:$NEW_UID", line(old, "RELATED-TO"))
        assertEquals("SEQUENCE:2", line(old, "SEQUENCE"))
        assertEquals("SUMMARY:Course", line(old, "SUMMARY"))
        assertOnlyTouched(ics, old, "RRULE", "RELATED-TO", "SEQUENCE", "DTSTAMP", "LAST-MODIFIED")
        assertEquals(listOf("20261012T180000", "20261019T180000", "20261026T180000"), keys(old))

        // New series: new UID, start of the chosen occurrence, COUNT reduced by the three before, SEQUENCE 0, the change.
        val fresh = result.newObject
        assertEquals(NEW_UID, fresh.uid)
        assertEquals("$NEW_UID.ics", fresh.fileName)
        assertEquals("UID:$NEW_UID", line(fresh.text, "UID"))
        assertEquals("DTSTART;TZID=Europe/Berlin:20261102T180000", line(fresh.text, "DTSTART"))
        assertEquals("DTEND;TZID=Europe/Berlin:20261102T190000", line(fresh.text, "DTEND"))
        assertEquals("RRULE:FREQ=WEEKLY;COUNT=7", line(fresh.text, "RRULE"))
        assertEquals("SEQUENCE:0", line(fresh.text, "SEQUENCE"))
        assertEquals("SUMMARY:Winter course", line(fresh.text, "SUMMARY"))
        assertEquals("CREATED:20261209T101530Z", line(fresh.text, "CREATED"))
        assertEquals("DTSTAMP:20261209T101530Z", line(fresh.text, "DTSTAMP"))
        assertEquals("RELATED-TO;RELTYPE=SIBLING:test-uid", line(fresh.text, "RELATED-TO"))
        assertNull(line(fresh.text, "RECURRENCE-ID"))
        assertEquals(7, keys(fresh.text).size)
        assertEquals("20261102T180000", keys(fresh.text).first())
        assertEquals(fresh.text, de.lulurobb.nckalender.ical.text.IcsWriter.write(IcsParser.parse(fresh.text)), "the new object is what the writer produces")
    }

    @Test
    fun `M1 a split carries the exceptions from the chosen occurrence on into the new series and prunes them from the old one`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course",
                "EXDATE;TZID=Europe/Berlin:20261019T180000,20261116T180000", "RDATE;TZID=Europe/Berlin:20261201T180000",
            ),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261026T180000", "DTSTART;TZID=Europe/Berlin:20261026T200000", "SUMMARY:Early moved"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261109T180000", "DTSTART;TZID=Europe/Berlin:20261109T200000", "SUMMARY:Late moved"),
        )
        val result = split(edit(ics, nov2, fieldsOf(ics, nov2).copy(title = "Changed"), SeriesScope.THIS_AND_FOLLOWING))
        // Old series: only what lies before the chosen occurrence.
        assertEquals("EXDATE;TZID=Europe/Berlin:20261019T180000", line(result.oldText, "EXDATE"))
        assertNull(line(result.oldText, "RDATE"))
        assertEquals(2, IcsParser.parse(result.oldText).events.size, "master and the early override")
        // New series: the later exception, the extra date and the later override, the override under the new UID.
        val fresh = result.newObject.text
        assertEquals("EXDATE;TZID=Europe/Berlin:20261116T180000", line(fresh, "EXDATE"))
        assertEquals("RDATE;TZID=Europe/Berlin:20261201T180000", line(fresh, "RDATE"))
        assertEquals(2, IcsParser.parse(fresh).events.size)
        assertTrue(IcsParser.parse(fresh).events.all { it.property("UID")!!.value == NEW_UID })
        assertEquals("RECURRENCE-ID;TZID=Europe/Berlin:20261109T180000", line(fresh, "RECURRENCE-ID"))
        assertEquals("Late moved", titleOf(fresh, "20261109T180000"))
        assertTrue("20261116T180000" !in keys(fresh), "the exception is still an exception")
        assertTrue("20261201T180000" in keys(fresh), "the extra date is still there")
        assertEquals(listOf("20261102T180000", "20261109T180000", "20261123T180000", "20261130T180000", "20261201T180000", "20261207T180000"), keys(fresh).take(6))
    }

    @Test
    fun `M1 the carried exceptions move with the new series`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course",
                "EXDATE;TZID=Europe/Berlin:20261116T180000",
            ),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261109T180000", "DTSTART;TZID=Europe/Berlin:20261109T200000", "DTEND;TZID=Europe/Berlin:20261109T210000", "SUMMARY:Late moved", "SEQUENCE:1"),
        )
        val fields = fieldsOf(ics, nov2).copy(time = timed("2026-11-02T18:00:00Z", "2026-11-02T19:00:00Z"))
        val fresh = split(edit(ics, nov2, fields, SeriesScope.THIS_AND_FOLLOWING)).newObject.text
        assertEquals("EXDATE;TZID=Europe/Berlin:20261116T190000", line(fresh, "EXDATE"))
        assertEquals("RECURRENCE-ID;TZID=Europe/Berlin:20261109T190000", line(fresh, "RECURRENCE-ID"))
        assertTrue("DTSTART;TZID=Europe/Berlin:20261109T210000" in lines(fresh, "DTSTART"))
        assertEquals("Late moved", titleOf(fresh, "20261109T190000"))
        assertTrue("20261116T190000" !in keys(fresh))
    }

    @Test
    fun `M1 a series made of RDATEs only keeps its later dates in the new series`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261201T180000", "DTEND;TZID=Europe/Berlin:20261201T190000", "SUMMARY:Dates",
                "RDATE;TZID=Europe/Berlin:20261208T180000,20261215T180000,20261222T180000",
            ),
        )
        val key = "20261215T180000"
        val result = split(edit(ics, key, fieldsOf(ics, key).copy(title = "Dates 2"), SeriesScope.THIS_AND_FOLLOWING))
        assertEquals(listOf("20261201T180000", "20261208T180000"), keys(result.oldText))
        assertEquals(listOf("20261215T180000", "20261222T180000"), keys(result.newObject.text))
    }

    @Test
    fun `M2 a split at an overridden occurrence keeps what the user saw`() {
        val ics = Cal.calendar(
            Cal.vevent("DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261102T180000", "DTSTART;TZID=Europe/Berlin:20261102T200000", "DTEND;TZID=Europe/Berlin:20261102T210000", "SUMMARY:Moved"),
        )
        // The form shows "Moved" at 20:00; the user only adds a location.
        val fields = fieldsOf(ics, nov2).copy(location = "Room 2")
        assertEquals("Moved", fields.title)
        val result = split(edit(ics, nov2, fields, SeriesScope.THIS_AND_FOLLOWING))
        val fresh = result.newObject.text
        assertEquals("SUMMARY:Moved", line(fresh, "SUMMARY"))
        assertEquals("LOCATION:Room 2", line(fresh, "LOCATION"))
        assertEquals("DTSTART;TZID=Europe/Berlin:20261102T200000", line(fresh, "DTSTART"))
        assertEquals("DTEND;TZID=Europe/Berlin:20261102T210000", line(fresh, "DTEND"))
        assertEquals(Instant.parse("2026-11-02T19:00:00Z"), starts(fresh).first())
        assertEquals(Instant.parse("2026-11-09T19:00:00Z"), starts(fresh)[1], "the series continues at the new time")
        assertEquals("RRULE:FREQ=WEEKLY;UNTIL=20261102T165959Z", line(result.oldText, "RRULE"), "the old series ends before the original slot")
    }

    @Test
    fun `M2 a split at an occurrence shifted by a THISANDFUTURE override keeps its content`() {
        val ics = Cal.calendar(
            Cal.vevent("DTSTART:20261201T080000Z", "DTEND:20261201T090000Z", "RRULE:FREQ=DAILY;COUNT=10", "SUMMARY:Standup"),
            Cal.vevent("RECURRENCE-ID;RANGE=THISANDFUTURE:20261203T080000Z", "DTSTART:20261203T083000Z", "DTEND:20261203T093000Z", "SUMMARY:Standup (new time)"),
        )
        val key = "20261205T080000Z"
        val fields = fieldsOf(ics, key).copy(location = "Online")
        assertEquals("Standup (new time)", fields.title)
        val result = split(edit(ics, key, fields, SeriesScope.THIS_AND_FOLLOWING))
        val fresh = result.newObject.text
        assertEquals("SUMMARY:Standup (new time)", line(fresh, "SUMMARY"))
        assertEquals("DTSTART:20261205T083000Z", line(fresh, "DTSTART"))
        assertEquals("LOCATION:Online", line(fresh, "LOCATION"))
    }

    @Test
    fun `M3 all-day to timed moves exceptions and overrides into the new form, both directions`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;VALUE=DATE:20261201", "DTEND;VALUE=DATE:20261202", "RRULE:FREQ=DAILY;COUNT=10", "SUMMARY:Camp", "EXDATE;VALUE=DATE:20261204",
            ),
            Cal.vevent("RECURRENCE-ID;VALUE=DATE:20261206", "DTSTART;VALUE=DATE:20261206", "DTEND;VALUE=DATE:20261208", "SUMMARY:Special"),
        )
        val key = "20261205"
        val timedResult = changed(edit(ics, key, fieldsOf(ics, key).copy(time = timed("2026-12-05T09:00:00Z", "2026-12-05T10:00:00Z")), SeriesScope.ALL))
        assertEquals("EXDATE;TZID=Europe/Berlin:20261204T100000", line(timedResult, "EXDATE"))
        assertEquals("RECURRENCE-ID;TZID=Europe/Berlin:20261206T100000", line(timedResult, "RECURRENCE-ID"))
        assertTrue("DTSTART;TZID=Europe/Berlin:20261206T100000" in lines(timedResult, "DTSTART"))
        assertTrue("DTEND;TZID=Europe/Berlin:20261206T110000" in lines(timedResult, "DTEND"), "the new length is that of the series")
        assertEquals(9, keys(timedResult).size)
        assertEquals("Special", titleOf(timedResult, "20261206T100000"))
        assertTrue(EditorTestSupport.rawLines(timedResult, "BEGIN:VTIMEZONE").isNotEmpty())
        assertTrue(timedResult.indexOf("BEGIN:VTIMEZONE") < timedResult.indexOf("BEGIN:VEVENT"), "a generated VTIMEZONE comes before the events")

        // And back to all-day: values become dates, the override end is after its start.
        val key2 = "20261205T100000"
        val back = changed(edit(timedResult, key2, fieldsOf(timedResult, key2).copy(time = EventTimeAllDay("2026-12-05")), SeriesScope.ALL))
        assertEquals("EXDATE;VALUE=DATE:20261204", line(back, "EXDATE"))
        assertEquals("RECURRENCE-ID;VALUE=DATE:20261206", line(back, "RECURRENCE-ID"))
        assertTrue("DTSTART;VALUE=DATE:20261206" in lines(back, "DTSTART"))
        assertTrue("DTEND;VALUE=DATE:20261207" in lines(back, "DTEND"), "at least one day, not equal to the start")
        assertEquals(9, keys(back).size)
    }

    private fun EventTimeAllDay(day: String) = EditorTestSupport.day(day)

    @Test
    fun `M4 a moved start moves UNTIL with it so the last occurrences stay`() {
        val utcUntil = weekly(rule = "RRULE:FREQ=WEEKLY;UNTIL=20261123T170000Z")
        assertEquals(7, keys(utcUntil).size)
        val key = "20261109T180000"
        val moved = changed(edit(utcUntil, key, fieldsOf(utcUntil, key).copy(time = timed("2026-11-09T18:00:00Z", "2026-11-09T19:00:00Z")), SeriesScope.ALL))
        assertEquals("RRULE:FREQ=WEEKLY;UNTIL=20261123T180000Z", line(moved, "RRULE"))
        assertEquals(7, keys(moved).size)

        val dateUntil = Cal.calendar(Cal.vevent("DTSTART;VALUE=DATE:20261201", "DTEND;VALUE=DATE:20261202", "RRULE:FREQ=DAILY;UNTIL=20261210"))
        assertEquals(10, keys(dateUntil).size)
        val dayKey = "20261205"
        val shifted = changed(edit(dateUntil, dayKey, fieldsOf(dateUntil, dayKey).copy(time = EditorTestSupport.day("2026-12-06")), SeriesScope.ALL))
        assertEquals("RRULE:FREQ=DAILY;UNTIL=20261211", line(shifted, "RRULE"))
        assertEquals(10, keys(shifted).size)

        val floating = Cal.calendar(Cal.vevent("DTSTART:20261201T100000", "DTEND:20261201T110000", "RRULE:FREQ=DAILY;UNTIL=20261205T100000"))
        assertEquals(5, keys(floating).size)
        val fk = "20261203T100000"
        val floatMoved = changed(edit(floating, fk, fieldsOf(floating, fk).copy(time = timed("2026-12-03T10:00:00Z", "2026-12-03T11:00:00Z", zone = null)), SeriesScope.ALL))
        assertEquals("RRULE:FREQ=DAILY;UNTIL=20261205T110000", line(floatMoved, "RRULE"))
        assertEquals(5, keys(floatMoved).size)
    }

    @Test
    fun `M4 the new series of a split with a moved start keeps its end`() {
        val ics = weekly(rule = "RRULE:FREQ=WEEKLY;UNTIL=20261123T170000Z")
        val fields = fieldsOf(ics, nov2).copy(time = timed("2026-11-02T18:00:00Z", "2026-11-02T19:00:00Z"))
        val fresh = split(edit(ics, nov2, fields, SeriesScope.THIS_AND_FOLLOWING)).newObject.text
        assertEquals("RRULE:FREQ=WEEKLY;UNTIL=20261123T180000Z", line(fresh, "RRULE"))
        assertEquals(listOf("20261102T190000", "20261109T190000", "20261116T190000", "20261123T190000"), keys(fresh))
    }

    @Test
    fun `minor 1 a custom rule with a day shift is rejected unless the recurrence is set anew, in ALL and in a split`() {
        val ics = IcsFixtures.read("09-rdate-bysetpos.ics")
        val all = keys(ics)
        val key = all[2]
        val fields = fieldsOf(ics, key)
        val time = fields.time as de.lulurobb.nckalender.model.EventTime.Timed
        val shifted = fields.copy(time = timed(time.start.plusSeconds(86_400).toString(), time.end.plusSeconds(86_400).toString()))
        assertEquals(EditResult.Rejected(ChangeRejection.SCOPE_NOT_ALLOWED), edit(ics, key, shifted, SeriesScope.ALL))
        assertEquals(EditResult.Rejected(ChangeRejection.SCOPE_NOT_ALLOWED), edit(ics, key, shifted, SeriesScope.THIS_AND_FOLLOWING))
        val anew = shifted.copy(recurrence = RecurrenceChoice.Set(RecurrenceSpec(Frequency.DAILY)))
        assertTrue(edit(ics, key, anew, SeriesScope.ALL) is EditResult.Changed)
        assertTrue(edit(ics, key, anew, SeriesScope.THIS_AND_FOLLOWING) is EditResult.Split)
        val scopes = { unchanged: Boolean -> EditorTestSupport.series.allowedScopes(ics, key, dayShift = true, deviceZone = berlin, recurrenceUnchanged = unchanged) }
        assertEquals(setOf(SeriesScope.THIS), scopes(true))
        assertEquals(SeriesScope.entries.toSet(), scopes(false))
    }

    @Test
    fun `minor 2 a split with the same recurrence set again still rebases COUNT`() {
        val ics = weekly()
        val same = RecurrenceChoice.Set(RecurrenceSpec(Frequency.WEEKLY, end = de.lulurobb.nckalender.model.event.RecurrenceEnd.Count(10)))
        val fresh = split(edit(ics, nov2, fieldsOf(ics, nov2).copy(title = "T", recurrence = same), SeriesScope.THIS_AND_FOLLOWING)).newObject.text
        assertEquals("RRULE:FREQ=WEEKLY;COUNT=7", line(fresh, "RRULE"))
    }

    @Test
    fun `minor 3 an n-th weekday follows the edited occurrence and never becomes the fifth`() {
        // The start is the first Monday, the rule is the second: the occurrence on Nov 9 (second Monday) moves one day.
        val ics = weekly(rule = "RRULE:FREQ=MONTHLY;BYDAY=2MO;COUNT=6", start = "DTSTART;TZID=Europe/Berlin:20261005T180000", end = "DTEND;TZID=Europe/Berlin:20261005T190000")
        val key = "20261109T180000"
        val moved = changed(edit(ics, key, fieldsOf(ics, key).copy(time = timed("2026-11-10T17:00:00Z", "2026-11-10T18:00:00Z")), SeriesScope.ALL))
        assertEquals("RRULE:FREQ=MONTHLY;BYDAY=2TU;COUNT=6", line(moved, "RRULE"))
        // Twenty days later is the 29th: that would be the fifth weekday.
        val far = fieldsOf(ics, key).copy(time = timed("2026-11-29T17:00:00Z", "2026-11-29T18:00:00Z"))
        assertEquals(EditResult.Rejected(ChangeRejection.SCOPE_NOT_ALLOWED), edit(ics, key, far, SeriesScope.ALL))
    }

    @Test
    fun `minor 4 a weekly rule with an interval above one is not shifted across the week start`() {
        val ics = weekly(rule = "RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,FR;COUNT=6")
        val key = "20261012T180000"
        val three = fieldsOf(ics, key).copy(time = timed("2026-10-15T16:00:00Z", "2026-10-15T17:00:00Z"))
        assertEquals(EditResult.Rejected(ChangeRejection.SCOPE_NOT_ALLOWED), edit(ics, key, three, SeriesScope.ALL), "Friday plus three days leaves the week")
        val withinWeek = weekly(rule = "RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;COUNT=6")
        val one = fieldsOf(withinWeek, key).copy(time = timed("2026-10-13T16:00:00Z", "2026-10-13T17:00:00Z"))
        assertEquals("RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=TU,TH;COUNT=6", line(changed(edit(withinWeek, key, one, SeriesScope.ALL)), "RRULE"))
    }

    @Test
    fun `minor 4 the weekdays follow when an inexact zone moves the start across midnight`() {
        // "Odd Zone" counts as the device zone, so a plain time shift has no day shift; a shift by a day follows the rule.
        val ics = weekly(rule = "RRULE:FREQ=WEEKLY;BYDAY=MO,WE;COUNT=6", start = "DTSTART;TZID=Odd Zone:20261012T180000", end = "DTEND;TZID=Odd Zone:20261012T190000")
        val key = "20261012T180000"
        val moved = changed(edit(ics, key, fieldsOf(ics, key).copy(time = timed("2026-10-13T16:00:00Z", "2026-10-13T17:00:00Z")), SeriesScope.ALL))
        assertEquals("RRULE:FREQ=WEEKLY;BYDAY=TU,TH;COUNT=6", line(moved, "RRULE"))
        assertEquals("DTSTART;TZID=Europe/Berlin:20261013T180000", line(moved, "DTSTART;TZID=Europe/Berlin"))
    }

    @Test
    fun `minor 5 timed to all-day counts the day the user sees in the device zone`() {
        // Monday 20:00 in New York is Tuesday 02:00 in Berlin.
        val ics = Cal.calendar(Cal.vevent("DTSTART;TZID=America/New_York:20261207T200000", "DTEND;TZID=America/New_York:20261207T210000", "SUMMARY:Late call"))
        val result = changed(edit(ics, "", fieldsOf(ics).copy(time = EditorTestSupport.day("2026-12-08")), SeriesScope.ALL))
        assertEquals("DTSTART;VALUE=DATE:20261208", line(result, "DTSTART"))
        assertEquals("DTEND;VALUE=DATE:20261209", line(result, "DTEND"))
    }

    @Test
    fun `minor 6 overrides that move with the series get a SEQUENCE bump`() {
        val ics = Cal.calendar(
            Cal.vevent("DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261102T180000", "DTSTART;TZID=Europe/Berlin:20261103T180000", "SUMMARY:Moved", "SEQUENCE:4"),
        )
        val key = "20261109T180000"
        val result = changed(edit(ics, key, fieldsOf(ics, key).copy(time = timed("2026-11-09T18:00:00Z", "2026-11-09T19:00:00Z")), SeriesScope.ALL))
        assertEquals(listOf("SEQUENCE:1", "SEQUENCE:5"), lines(result, "SEQUENCE"))
    }

    @Test
    fun `minor 15 a split asks only real attendees for a reply, an absolute alarm is not copied, None drops orphan overrides`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course",
                "ORGANIZER:mailto:me@example.org", "ATTENDEE;PARTSTAT=ACCEPTED:mailto:me@example.org",
                "ATTENDEE;CUTYPE=ROOM:mailto:room@example.org", "ATTENDEE;CN=Sam:mailto:sam@example.org",
                "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER;VALUE=DATE-TIME:20261011T170000Z", "END:VALARM",
                "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT15M", "END:VALARM",
            ),
        )
        val result = split(edit(ics, nov2, fieldsOf(ics, nov2).copy(title = "T"), SeriesScope.THIS_AND_FOLLOWING))
        val attendees = lines(result.newObject.text, "ATTENDEE")
        assertEquals(listOf(false, false, true), attendees.map { it.contains("RSVP=TRUE") })
        val alarms = IcsParser.parse(result.newObject.text).events.single().components("VALARM")
        assertEquals(listOf("-PT15M"), alarms.map { it.property("TRIGGER")!!.value }, "the absolute alarm stays with the old series")
        assertEquals(2, IcsParser.parse(result.oldText).events.single().components("VALARM").size)

        val orphan = Cal.calendar(
            Cal.vevent("DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261102T170000", "DTSTART;TZID=Europe/Berlin:20261102T200000", "SUMMARY:Orphan"),
        )
        val key = "20261012T180000"
        val single = changed(edit(orphan, key, fieldsOf(orphan, key).copy(recurrence = RecurrenceChoice.None), SeriesScope.ALL))
        assertEquals(1, IcsParser.parse(single).events.size)
    }

    @Test
    fun `minor 15 other parameters of EXDATE stay and RDATE periods move with the series`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=4", "SUMMARY:Course",
                "EXDATE;X-NOTE=skip;TZID=Europe/Berlin:20261026T180000", "RDATE;VALUE=PERIOD:20261201T170000Z/20261201T180000Z",
            ),
        )
        val key = "20261019T180000"
        val result = changed(edit(ics, key, fieldsOf(ics, key).copy(time = timed("2026-10-19T17:00:00Z", "2026-10-19T18:00:00Z")), SeriesScope.ALL))
        val exdate = line(result, "EXDATE")!!
        assertTrue(exdate.contains("X-NOTE=skip") && exdate.endsWith("20261026T190000"), exdate)
        assertEquals("RDATE;VALUE=PERIOD:20261201T180000Z/20261201T190000Z", line(result, "RDATE"))
    }

    @Test
    fun `minor 15 deleting this on the last remaining occurrence deletes the object`() {
        val ics = Cal.calendar(Cal.vevent("DTSTART:20261201T100000Z", "RRULE:FREQ=DAILY;COUNT=2", "EXDATE:20261201T100000Z"))
        assertEquals(EditResult.DeleteObject, EditorTestSupport.series.delete(ics, "20261202T100000Z", SeriesScope.THIS, now, berlin))
    }

    @Test
    fun `minor 13 a stored zero-length event keeps a zero length without a rejection`() {
        val ics = Cal.calendar(Cal.vevent("DTSTART:20261209T100000Z", "SUMMARY:No length"))
        val fields = fieldsOf(ics)
        val moved = edit(ics, "", fields.copy(time = timed("2026-12-09T11:00:00Z", "2026-12-09T11:00:00Z", zone = "UTC")), SeriesScope.ALL)
        assertTrue(moved is EditResult.Changed, moved.toString())
        assertEquals(EditResult.Rejected(ChangeRejection.END_BEFORE_START), edit(ics, "", fields.copy(time = timed("2026-12-09T11:00:00Z", "2026-12-09T10:00:00Z", zone = "UTC")), SeriesScope.ALL))
        // An event that had a length cannot lose it by a move to a zero length.
        val long = Cal.calendar(Cal.vevent("DTSTART:20261209T100000Z", "DTEND:20261209T110000Z", "SUMMARY:Long"))
        assertEquals(EditResult.Rejected(ChangeRejection.END_BEFORE_START), edit(long, "", fieldsOf(long).copy(time = timed("2026-12-09T11:00:00Z", "2026-12-09T11:00:00Z", zone = "UTC")), SeriesScope.ALL))
    }

    @Test
    fun `minor 16 a changed location raises SEQUENCE`() {
        val ics = IcsFixtures.read("01-webcal-simple.ics")
        val result = changed(editor.apply(ics, "", fieldsOf(ics).copy(location = "Annex"), SeriesScope.ALL, now, berlin, emptyList()))
        assertEquals("SEQUENCE:3", line(result, "SEQUENCE"))
        val title = changed(editor.apply(ics, "", fieldsOf(ics).copy(title = "X"), SeriesScope.ALL, now, berlin, emptyList()))
        assertEquals("SEQUENCE:2", line(title, "SEQUENCE"))
    }

    @Test
    fun `minor 17 the full text equals the expected text for a title and a time change`() {
        val ics = IcsFixtures.read("01-webcal-simple.ics")
        val title = changed(editor.apply(ics, "", fieldsOf(ics).copy(title = "Renamed"), SeriesScope.ALL, now, berlin, emptyList()))
        val expected = EditorTestSupport.groups(ics).joinToString("\r\n") { group ->
            when {
                group.startsWith("SUMMARY:") -> "SUMMARY:Renamed"
                group.startsWith("DTSTAMP:") -> "DTSTAMP:20261209T101530Z"
                group.startsWith("LAST-MODIFIED:") -> "LAST-MODIFIED:20261209T101530Z"
                else -> group.replace("\u0001", "\r\n")
            }
        } + "\r\n"
        assertEquals(expected, title)
        val moved = changed(editor.apply(ics, "", fieldsOf(ics).copy(time = timed("2026-12-09T15:00:00Z", "2026-12-09T16:00:00Z")), SeriesScope.ALL, now, berlin, emptyList()))
        val expectedMoved = EditorTestSupport.groups(ics).joinToString("\r\n") { group ->
            when {
                group.startsWith("DTSTART;") -> "DTSTART;TZID=Europe/Berlin:20261209T160000"
                group.startsWith("DTEND;") -> "DTEND;TZID=Europe/Berlin:20261209T170000"
                group.startsWith("SEQUENCE:") -> "SEQUENCE:3"
                group.startsWith("DTSTAMP:") -> "DTSTAMP:20261209T101530Z"
                group.startsWith("LAST-MODIFIED:") -> "LAST-MODIFIED:20261209T101530Z"
                else -> group
            }
        } + "\r\n"
        assertEquals(expectedMoved, moved)
    }

    @Test
    fun `hostile rules in a stored object cannot stall an edit`() {
        var now = 0L
        val editor = EventEditor(Cal.resolver, newUid = { NEW_UID }, nanoClock = { now += 1_000_000_000L; now })
        val ics = weekly(rule = "RRULE:FREQ=WEEKLY;COUNT=2000000000;BYDAY=WE")
        val first = "20261012T180000"
        val result = editor.apply(ics, first, fieldsOf(ics, first).copy(title = "X"), SeriesScope.THIS_AND_FOLLOWING, Instant.parse("2026-12-09T10:15:30Z"), berlin, emptyList())
        assertTrue(result is EditResult.Split || result is EditResult.Rejected || result is EditResult.Unchanged || result is EditResult.Changed)
    }

    @Test
    fun `UNTIL follows the form of DTSTART - UTC, floating, all-day`() {
        fun untilOf(start: String, end: String, key: String, rule: String = "RRULE:FREQ=DAILY;COUNT=10"): String {
            val ics = Cal.calendar(Cal.vevent(start, end, rule, "SUMMARY:S"))
            val fields = fieldsOf(ics, key).copy(title = "T")
            return line(split(edit(ics, key, fields, SeriesScope.THIS_AND_FOLLOWING)).oldText, "RRULE")!!
        }
        assertEquals("RRULE:FREQ=DAILY;UNTIL=20261205T095959Z", untilOf("DTSTART:20261201T100000Z", "DTEND:20261201T110000Z", "20261205T100000Z"))
        assertEquals("RRULE:FREQ=DAILY;UNTIL=20261205T095959", untilOf("DTSTART:20261201T100000", "DTEND:20261201T110000", "20261205T100000"))
        assertEquals("RRULE:FREQ=DAILY;UNTIL=20261204", untilOf("DTSTART;VALUE=DATE:20261201", "DTEND;VALUE=DATE:20261202", "20261205"))
    }

    @Test
    fun `COUNT of the new series is reduced by the occurrences before and never below one`() {
        fun countOfNew(rule: String, key: String, start: String = "DTSTART;TZID=Europe/Berlin:20261012T180000"): String {
            val ics = Cal.calendar(Cal.vevent(start, "RRULE:$rule", "SUMMARY:S"))
            return line(split(edit(ics, key, fieldsOf(ics, key).copy(title = "T"), SeriesScope.THIS_AND_FOLLOWING)).newObject.text, "RRULE")!!
        }
        assertEquals("RRULE:FREQ=DAILY;COUNT=7", countOfNew("FREQ=DAILY;COUNT=10", "20261015T180000"))
        assertEquals("RRULE:FREQ=DAILY;COUNT=1", countOfNew("FREQ=DAILY;COUNT=4", "20261015T180000"))
        // The start does not match the rule (Monday, rule on Wednesdays): the start counts as the first occurrence.
        assertEquals("RRULE:FREQ=WEEKLY;BYDAY=WE;COUNT=3", countOfNew("FREQ=WEEKLY;BYDAY=WE;COUNT=5", "20261021T180000"))
        assertEquals("RRULE:FREQ=WEEKLY;UNTIL=20270101T000000Z", countOfNew("FREQ=WEEKLY;UNTIL=20270101T000000Z", "20261019T180000"))
    }

    @Test
    fun `a split keeps attendees and asks them for a reply, other lines stay byte for byte`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course",
                "ORGANIZER:mailto:me@example.org", "ATTENDEE;PARTSTAT=ACCEPTED:mailto:me@example.org", "ATTENDEE;PARTSTAT=NEEDS-ACTION;CN=Sam:mailto:sam@example.org",
                "X-CUSTOM:keep", "ATTACH:https://example.org/a.pdf",
            ),
        )
        val result = split(edit(ics, nov2, fieldsOf(ics, nov2).copy(title = "T"), SeriesScope.THIS_AND_FOLLOWING))
        val attendees = lines(result.newObject.text, "ATTENDEE")
        assertEquals(listOf(false, true), attendees.map { it.contains("RSVP=TRUE") }, "not the organizer's own line, only the other attendee")
        assertEquals(lines(ics, "ATTENDEE"), lines(result.oldText, "ATTENDEE"), "the old series keeps its attendee lines")
        assertEquals("X-CUSTOM:keep", line(result.newObject.text, "X-CUSTOM"))
        assertEquals("ATTACH:https://example.org/a.pdf", line(result.newObject.text, "ATTACH"))
        assertEquals("ORGANIZER:mailto:me@example.org", line(result.newObject.text, "ORGANIZER"))
    }

    @Test
    fun `a split with a moved time moves the new series, the old one ends at the original time`() {
        val ics = weekly()
        val fields = fieldsOf(ics, nov2).copy(time = timed("2026-11-02T18:00:00Z", "2026-11-02T19:30:00Z"))
        val result = split(edit(ics, nov2, fields, SeriesScope.THIS_AND_FOLLOWING))
        assertEquals("RRULE:FREQ=WEEKLY;UNTIL=20261102T165959Z", line(result.oldText, "RRULE"))
        assertEquals("DTSTART;TZID=Europe/Berlin:20261102T190000", line(result.newObject.text, "DTSTART"))
        assertEquals("DTEND;TZID=Europe/Berlin:20261102T203000", line(result.newObject.text, "DTEND"))
        assertEquals("RRULE:FREQ=WEEKLY;COUNT=7", line(result.newObject.text, "RRULE"))
    }

    @Test
    fun `a split with a new recurrence or none writes it for the new series only`() {
        val ics = weekly()
        val daily = split(edit(ics, nov2, fieldsOf(ics, nov2).copy(recurrence = RecurrenceChoice.Set(RecurrenceSpec(Frequency.DAILY, end = de.lulurobb.nckalender.model.event.RecurrenceEnd.Count(3)))), SeriesScope.THIS_AND_FOLLOWING))
        assertEquals("RRULE:FREQ=DAILY;COUNT=3", line(daily.newObject.text, "RRULE"))
        assertEquals("RRULE:FREQ=WEEKLY;UNTIL=20261102T165959Z", line(daily.oldText, "RRULE"))
        val single = split(edit(ics, nov2, fieldsOf(ics, nov2).copy(recurrence = RecurrenceChoice.None), SeriesScope.THIS_AND_FOLLOWING))
        assertNull(line(single.newObject.text, "RRULE"))
        assertEquals(listOf(""), keys(single.newObject.text))
    }

    @Test
    fun `this and following on the first occurrence acts on the whole object`() {
        val ics = weekly()
        val first = "20261012T180000"
        val result = changed(edit(ics, first, fieldsOf(ics, first).copy(title = "Everything"), SeriesScope.THIS_AND_FOLLOWING))
        assertOnlyTouched(ics, result, "SUMMARY", "DTSTAMP", "LAST-MODIFIED")
        assertEquals("RRULE:FREQ=WEEKLY;COUNT=10", line(result, "RRULE"), "no UNTIL, no split")
    }

    @Test
    fun `this and following on the first remaining occurrence is the first too`() {
        // The start itself is excluded: the Oct 19 occurrence is the first one that exists.
        val ics = weekly("EXDATE;TZID=Europe/Berlin:20261012T180000")
        val key = "20261019T180000"
        assertTrue(edit(ics, key, fieldsOf(ics, key).copy(title = "X"), SeriesScope.THIS_AND_FOLLOWING) is EditResult.Changed)
    }

    @Test
    fun `a split without any change gives Unchanged`() {
        val ics = weekly()
        assertEquals(EditResult.Unchanged, edit(ics, nov2, fieldsOf(ics, nov2), SeriesScope.THIS_AND_FOLLOWING))
    }

    // ---- delete (6.7) ----

    @Test
    fun `WH-06 deleting this occurrence adds an EXDATE and removes its override`() {
        val ics = Cal.calendar(
            Cal.vevent("DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261102T180000", "DTSTART;TZID=Europe/Berlin:20261102T200000", "SUMMARY:Moved"),
        )
        val result = changed(EditorTestSupport.series.delete(ics, nov2, SeriesScope.THIS, now, berlin))
        assertEquals("EXDATE;TZID=Europe/Berlin:20261102T180000", line(result, "EXDATE"))
        assertEquals(1, IcsParser.parse(result).events.size)
        assertEquals(9, keys(result).size)
        assertTrue(nov2 !in keys(result))
        val plain = changed(EditorTestSupport.series.delete(weekly(), "20261019T180000", SeriesScope.THIS, now, berlin))
        assertOnlyTouched(weekly(), plain, "EXDATE", "DTSTAMP", "LAST-MODIFIED", "SEQUENCE")
    }

    @Test
    fun `deleting this and following shortens the old series, on the first occurrence it deletes the object`() {
        val ics = weekly("EXDATE;TZID=Europe/Berlin:20261116T180000")
        val result = changed(EditorTestSupport.series.delete(ics, nov2, SeriesScope.THIS_AND_FOLLOWING, now, berlin))
        assertEquals("RRULE:FREQ=WEEKLY;UNTIL=20261102T165959Z", line(result, "RRULE"))
        assertNull(line(result, "EXDATE"))
        assertEquals(3, keys(result).size)
        assertEquals(EditResult.DeleteObject, EditorTestSupport.series.delete(ics, "20261012T180000", SeriesScope.THIS_AND_FOLLOWING, now, berlin))
    }

    @Test
    fun `deleting all or a single event deletes the object, an unknown occurrence is NOT_FOUND`() {
        val ics = weekly()
        assertEquals(EditResult.DeleteObject, EditorTestSupport.series.delete(ics, nov2, SeriesScope.ALL, now, berlin))
        val single = IcsFixtures.read("01-webcal-simple.ics")
        for (scope in SeriesScope.entries) assertEquals(EditResult.DeleteObject, EditorTestSupport.series.delete(single, "", scope, now, berlin))
        assertEquals(EditResult.Rejected(ChangeRejection.NOT_FOUND), EditorTestSupport.series.delete(ics, "20261013T180000", SeriesScope.THIS, now, berlin))
        assertEquals(EditResult.Rejected(ChangeRejection.NOT_FOUND), EditorTestSupport.series.delete("junk", "", SeriesScope.ALL, now, berlin))
    }

    @Test
    fun `an all-day series is shortened by the day before`() {
        val ics = Cal.calendar(Cal.vevent("DTSTART;VALUE=DATE:20261201", "DTEND;VALUE=DATE:20261202", "RRULE:FREQ=DAILY;COUNT=10"))
        val result = changed(EditorTestSupport.series.delete(ics, "20261205", SeriesScope.THIS_AND_FOLLOWING, now, berlin))
        assertEquals("RRULE:FREQ=DAILY;UNTIL=20261204", line(result, "RRULE"))
    }

    @Test
    fun `allowed scopes - single event, series, custom rule with a day shift`() {
        val single = IcsFixtures.read("01-webcal-simple.ics")
        assertEquals(setOf(SeriesScope.ALL), EditorTestSupport.series.allowedScopes(single, "", dayShift = false, deviceZone = berlin))
        val ics = weekly()
        assertEquals(SeriesScope.entries.toSet(), EditorTestSupport.series.allowedScopes(ics, nov2, dayShift = true, deviceZone = berlin))
        assertEquals(emptySet(), EditorTestSupport.series.allowedScopes(ics, "20261013T180000", dayShift = false, deviceZone = berlin))
        val custom = IcsFixtures.read("09-rdate-bysetpos.ics")
        val keys = keys(custom)
        assertEquals(SeriesScope.entries.toSet(), EditorTestSupport.series.allowedScopes(custom, keys[2], dayShift = false, deviceZone = berlin))
        assertEquals(setOf(SeriesScope.THIS), EditorTestSupport.series.allowedScopes(custom, keys.first(), dayShift = true, deviceZone = berlin))
        assertEquals(setOf(SeriesScope.THIS), EditorTestSupport.series.allowedScopes(custom, keys[2], dayShift = true, deviceZone = berlin))
    }

    @Test
    fun `6_3 ALL in a zone that cannot be resolved rewrites start, exceptions and overrides in the device zone`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Odd Zone:20261012T180000", "DTEND;TZID=Odd Zone:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course",
                "EXDATE;TZID=Odd Zone:20261026T180000",
            ),
            Cal.vevent("RECURRENCE-ID;TZID=Odd Zone:20261102T180000", "DTSTART;TZID=Odd Zone:20261103T180000", "SUMMARY:Moved"),
        )
        val key = "20261109T180000"
        val result = changed(edit(ics, key, fieldsOf(ics, key).copy(time = timed("2026-11-09T18:00:00Z", "2026-11-09T19:00:00Z")), SeriesScope.ALL))
        assertTrue("DTSTART;TZID=Europe/Berlin:20261012T190000" in lines(result, "DTSTART"))
        assertEquals("EXDATE;TZID=Europe/Berlin:20261026T190000", line(result, "EXDATE"))
        assertEquals("RECURRENCE-ID;TZID=Europe/Berlin:20261102T190000", line(result, "RECURRENCE-ID"))
        assertTrue("DTSTART;TZID=Europe/Berlin:20261103T190000" in lines(result, "DTSTART"))
        assertEquals(1, EditorTestSupport.rawLines(result, "TZID:Europe/Berlin").size, "one generated VTIMEZONE")
        assertEquals(9, keys(result).size)
        assertEquals("Moved", titleOf(result, "20261102T190000"))
    }

    @Test
    fun `an all-day series is split with DATE values`() {
        val ics = Cal.calendar(Cal.vevent("DTSTART;VALUE=DATE:20261201", "DTEND;VALUE=DATE:20261203", "RRULE:FREQ=DAILY;COUNT=10", "SUMMARY:Camp"))
        val key = "20261205"
        val result = split(edit(ics, key, fieldsOf(ics, key).copy(title = "Camp 2"), SeriesScope.THIS_AND_FOLLOWING))
        assertEquals("DTSTART;VALUE=DATE:20261205", line(result.newObject.text, "DTSTART"))
        assertEquals("DTEND;VALUE=DATE:20261207", line(result.newObject.text, "DTEND"))
        assertEquals("RRULE:FREQ=DAILY;COUNT=6", line(result.newObject.text, "RRULE"))
        assertEquals("RRULE:FREQ=DAILY;UNTIL=20261204", line(result.oldText, "RRULE"))
        assertTrue(EditorTestSupport.rawLines(result.newObject.text, "BEGIN:VTIMEZONE").isEmpty())
    }
}
