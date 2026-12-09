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

    private fun edit(ics: String, key: String, fields: EventFields, scope: SeriesScope) = editor.apply(ics, key, fields, scope, now, berlin)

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
        assertOnlyTouched(ics, result, "SUMMARY", "LOCATION", "DTSTAMP", "LAST-MODIFIED")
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
        assertEquals(setOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING), EditorTestSupport.series.allowedScopes(ics, keys(ics)[2], dayShift = true, deviceZone = berlin))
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
    fun `a split removes the exceptions from the chosen occurrence on and the new series has none`() {
        val ics = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000", "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Course",
                "EXDATE;TZID=Europe/Berlin:20261019T180000,20261116T180000", "RDATE;TZID=Europe/Berlin:20261201T180000",
            ),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261026T180000", "DTSTART;TZID=Europe/Berlin:20261026T200000", "SUMMARY:Early moved"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261109T180000", "DTSTART;TZID=Europe/Berlin:20261109T200000", "SUMMARY:Late moved"),
        )
        val result = split(edit(ics, nov2, fieldsOf(ics, nov2).copy(title = "Changed"), SeriesScope.THIS_AND_FOLLOWING))
        assertEquals("EXDATE;TZID=Europe/Berlin:20261019T180000", line(result.oldText, "EXDATE"), "the later exception is cut from the line")
        assertNull(line(result.oldText, "RDATE"))
        assertEquals(2, IcsParser.parse(result.oldText).events.size, "master and the early override")
        assertEquals(1, IcsParser.parse(result.newObject.text).events.size)
        for (name in listOf("EXDATE", "RDATE", "RECURRENCE-ID")) assertNull(line(result.newObject.text, name), name)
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
        assertTrue(attendees.all { it.contains("RSVP=TRUE") }, attendees.toString())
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
