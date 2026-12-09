package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.event.EditorTestSupport.assertOnlyTouched
import de.lulurobb.nckalender.ical.event.EditorTestSupport.berlin
import de.lulurobb.nckalender.ical.event.EditorTestSupport.changed
import de.lulurobb.nckalender.ical.event.EditorTestSupport.day
import de.lulurobb.nckalender.ical.event.EditorTestSupport.diff
import de.lulurobb.nckalender.ical.event.EditorTestSupport.editor
import de.lulurobb.nckalender.ical.event.EditorTestSupport.fieldsOf
import de.lulurobb.nckalender.ical.event.EditorTestSupport.line
import de.lulurobb.nckalender.ical.event.EditorTestSupport.lines
import de.lulurobb.nckalender.ical.event.EditorTestSupport.now
import de.lulurobb.nckalender.ical.event.EditorTestSupport.rawLines
import de.lulurobb.nckalender.ical.event.EditorTestSupport.timed
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TE-01 to TE-03, TE-12, TE-13, ER-01, WH-07, 6.3, 6.6: changing single events with the smallest intervention. */
class EventEditorTest {

    private fun fixture(name: String) = IcsFixtures.read(name)

    private fun edit(ics: String, fields: de.lulurobb.nckalender.model.event.EventFields, key: String = "", scope: SeriesScope = SeriesScope.ALL, users: List<String> = emptyList()) =
        editor.apply(ics, key, fields, scope, now, berlin, users)

    // ---- text fields ----

    @Test
    fun `TE-13 changing the title rewrites only the title and the stamps`() {
        val ics = fixture("01-webcal-simple.ics")
        val result = changed(edit(ics, fieldsOf(ics).copy(title = "Team meeting (moved to the annex)")))
        assertOnlyTouched(ics, result, "SUMMARY", "DTSTAMP", "LAST-MODIFIED")
        assertEquals("SUMMARY:Team meeting (moved to the annex)", line(result, "SUMMARY"))
        assertEquals("DTSTAMP:20261209T101530Z", line(result, "DTSTAMP"))
        assertEquals("LAST-MODIFIED:20261209T101530Z", line(result, "LAST-MODIFIED"))
        assertEquals("SEQUENCE:2", line(result, "SEQUENCE"), "no time or recurrence change: SEQUENCE stays")
    }

    @Test
    fun `equal content gives Unchanged and nothing to store`() {
        for (name in listOf("01-webcal-simple.ics", "02-webcal-allday.ics", "06-outlook-windows-zone.ics", "13-folded-utf8.ics", "15-escaped-text.ics", "20-nextcloud-full-event.ics")) {
            val ics = fixture(name)
            assertEquals(EditResult.Unchanged, edit(ics, fieldsOf(ics)), name)
        }
        // Another line break form and an empty description for none are equal content too.
        val ics = fixture("01-webcal-simple.ics")
        val fields = fieldsOf(ics)
        assertEquals(EditResult.Unchanged, edit(ics, fields.copy(description = fields.description!!.replace("\n", "\r\n"))))
        val plain = fixture("02-webcal-allday.ics")
        assertEquals(EditResult.Unchanged, edit(plain, fieldsOf(plain).copy(description = "", location = "")))
    }

    @Test
    fun `TE-13 a changed description removes the HTML version and keeps the parameters`() {
        val ics = fixture("06-outlook-windows-zone.ics")
        val result = changed(edit(ics, fieldsOf(ics).copy(description = "New text\nwith a second line")))
        assertOnlyTouched(ics, result, "DESCRIPTION", "X-ALT-DESC", "DTSTAMP", "LAST-MODIFIED")
        assertEquals("DESCRIPTION;LANGUAGE=de-DE:New text\\nwith a second line", line(result, "DESCRIPTION"))
        assertNull(line(result, "X-ALT-DESC"))
        // The folded lines that are not touched stay byte for byte (the SUMMARY is folded nowhere, the location line is plain).
        assertTrue(diff(ics, result).first.any { it.startsWith("X-ALT-DESC") && it.contains("\u0001") })
    }

    @Test
    fun `an ALTREP parameter goes with a changed description`() {
        val ics = Cal.calendar(Cal.vevent("DTSTART:20261209T100000Z", "DESCRIPTION;ALTREP=\"cid:part1\":Old"))
        val result = changed(edit(ics, fieldsOf(ics).copy(description = "New")))
        assertEquals("DESCRIPTION:New", line(result, "DESCRIPTION"))
    }

    @Test
    fun `TE-02 TE-03 an empty value removes the property and a new value adds it`() {
        val ics = fixture("01-webcal-simple.ics")
        val removed = changed(edit(ics, fieldsOf(ics).copy(location = null, description = "")))
        assertOnlyTouched(ics, removed, "LOCATION", "DESCRIPTION", "SEQUENCE", "DTSTAMP", "LAST-MODIFIED")
        assertNull(line(removed, "LOCATION"))
        assertNull(line(removed, "DESCRIPTION"))
        val added = changed(edit(removed, fieldsOf(removed).copy(location = "Annex, room 2")))
        assertEquals("LOCATION:Annex\\, room 2", line(added, "LOCATION"))
    }

    @Test
    fun `TE-13 everything the app does not show stays, in order, byte for byte`() {
        val ics = fixture("20-nextcloud-full-event.ics")
        val result = changed(edit(ics, fieldsOf(ics).copy(title = "Dinner")))
        assertOnlyTouched(ics, result, "SUMMARY", "DTSTAMP", "LAST-MODIFIED")
        for (name in listOf("ORGANIZER", "ATTENDEE", "COLOR", "CLASS", "CATEGORIES", "RELATED-TO", "TRANSP")) {
            assertEquals(lines(ics, name), lines(result, name), name)
        }
        assertEquals(rawLines(ics, "BEGIN:VTIMEZONE"), rawLines(result, "BEGIN:VTIMEZONE"))
    }

    @Test
    fun `a folded UTF-8 event keeps its folded lines when another field changes`() {
        val ics = fixture("13-folded-utf8.ics")
        val result = changed(edit(ics, fieldsOf(ics).copy(location = "Neuer Ort")))
        assertOnlyTouched(ics, result, "LOCATION", "SEQUENCE", "DTSTAMP", "LAST-MODIFIED")
    }

    // ---- times and zones (TE-12, 6.3) ----

    @Test
    fun `TE-12 moving a zoned event keeps its TZID and VTIMEZONE and raises SEQUENCE`() {
        val ics = fixture("01-webcal-simple.ics")
        // The form value names another zone: it is ignored, the stored zone counts.
        val moved = timed("2026-12-09T14:00:00Z", "2026-12-09T15:30:00Z", zone = "America/New_York")
        val result = changed(edit(ics, fieldsOf(ics).copy(time = moved)))
        assertOnlyTouched(ics, result, "DTSTART", "DTEND", "SEQUENCE", "DTSTAMP", "LAST-MODIFIED")
        assertEquals("DTSTART;TZID=Europe/Berlin:20261209T150000", line(result, "DTSTART"))
        assertEquals("DTEND;TZID=Europe/Berlin:20261209T163000", line(result, "DTEND"))
        assertEquals("SEQUENCE:3", line(result, "SEQUENCE"))
    }

    @Test
    fun `TE-12 an event in another zone stays in that zone`() {
        val ics = Cal.calendar(Cal.vevent("DTSTART;TZID=America/New_York:20261216T090000", "DTEND;TZID=America/New_York:20261216T093000", "SUMMARY:Call"))
        // 15:30Z is 10:30 in New York.
        val result = changed(edit(ics, fieldsOf(ics).copy(time = timed("2026-12-16T15:30:00Z", "2026-12-16T16:00:00Z", zone = "Europe/Berlin"))))
        assertEquals("DTSTART;TZID=America/New_York:20261216T103000", line(result, "DTSTART"))
        assertEquals("DTEND;TZID=America/New_York:20261216T110000", line(result, "DTEND"))
    }

    @Test
    fun `TE-12 a Windows zone name stays as written`() {
        val ics = fixture("06-outlook-windows-zone.ics")
        val result = changed(edit(ics, fieldsOf(ics).copy(time = timed("2026-11-18T09:30:00Z", "2026-11-18T10:30:00Z"))))
        assertEquals("DTSTART;TZID=W. Europe Standard Time:20261118T103000", line(result, "DTSTART"))
        assertEquals("DTEND;TZID=W. Europe Standard Time:20261118T113000", line(result, "DTEND"))
        assertEquals(rawLines(ics, "BEGIN:VTIMEZONE"), rawLines(result, "BEGIN:VTIMEZONE"))
    }

    @Test
    fun `TE-12 a floating event stays floating and a UTC event stays UTC`() {
        val floating = fixture("12-unknown-components-and-x-props.ics")
        val moved = changed(edit(floating, fieldsOf(floating).copy(time = timed("2026-12-03T10:00:00Z", "2026-12-03T11:00:00Z", zone = null))))
        assertEquals("DTSTART:20261203T110000", line(moved, "DTSTART"))
        assertEquals("DTEND:20261203T120000", line(moved, "DTEND"))
        assertOnlyTouched(floating, moved, "DTSTART", "DTEND", "SEQUENCE", "DTSTAMP", "LAST-MODIFIED")

        val utc = fixture("15-escaped-text.ics")
        val movedUtc = changed(edit(utc, fieldsOf(utc).copy(time = timed("2026-12-11T13:00:00Z", "2026-12-11T14:00:00Z", zone = "Europe/Berlin"))))
        assertEquals("DTSTART:20261211T130000Z", line(movedUtc, "DTSTART"))
        assertEquals("DTEND:20261211T140000Z", line(movedUtc, "DTEND"))
    }

    @Test
    fun `an event with DURATION keeps DURATION`() {
        val ics = fixture("14-floating-utc-duration.ics")
        val uid = "6f1c2d3e-0014-4a5b-8c9d-aaaaaaaaaa17"
        val parsed = EditorTestSupport.reader.parse(de.lulurobb.nckalender.ical.text.IcsParser.parse(ics), berlin, uid)!!
        val spec = EditorTestSupport.reader.occurrence(parsed, "", berlin)!!
        val content = EditorTestSupport.reader.content(parsed, spec.source, spec.time, berlin, emptyList())
        val fields = de.lulurobb.nckalender.model.event.EventFields(content.title, content.time, de.lulurobb.nckalender.model.CalendarId(1), null, null, emptyList(), RecurrenceChoice.Unchanged)
        val time = content.time as de.lulurobb.nckalender.model.EventTime.Timed
        // Only the start moves by one hour: DURATION is untouched.
        val shifted = timed(time.start.plusSeconds(3600).toString(), time.end.plusSeconds(3600).toString(), zone = null)
        val oneDoc = Cal.calendar(Cal.vevent("DTSTART:20261210T183000", "DURATION:PT1H30M", "SUMMARY:Floating"))
        val result = changed(edit(oneDoc, fields.copy(time = shifted, title = "Floating")))
        assertEquals("DTSTART:20261210T193000", line(result, "DTSTART"))
        assertEquals("DURATION:PT1H30M", line(result, "DURATION"))
        assertNull(line(result, "DTEND"))
        // A longer event changes DURATION.
        val longer = changed(edit(oneDoc, fields.copy(time = timed(time.start.toString(), time.end.plusSeconds(1800).toString(), zone = null), title = "Floating")))
        assertEquals("DURATION:PT2H", line(longer, "DURATION"))
        assertNull(line(longer, "DTEND"))
        assertEquals(uid, parsed.uid)
    }

    @Test
    fun `6_8 an all-day event moves by dates and grows by days`() {
        val ics = fixture("02-webcal-allday.ics")
        val moved = changed(edit(ics, fieldsOf(ics).copy(time = day("2026-12-25", "2026-12-28"))))
        assertEquals("DTSTART;VALUE=DATE:20261225", line(moved, "DTSTART"))
        assertEquals("DTEND;VALUE=DATE:20261229", line(moved, "DTEND"))
        assertOnlyTouched(ics, moved, "DTSTART", "DTEND", "SEQUENCE", "DTSTAMP", "LAST-MODIFIED")
        val shorter = changed(edit(ics, fieldsOf(ics).copy(time = day("2026-12-24", "2026-12-24"))))
        assertEquals("DTEND;VALUE=DATE:20261225", line(shorter, "DTEND"))
    }

    @Test
    fun `an all-day event without end gets one when it grows`() {
        val ics = Cal.calendar(Cal.vevent("DTSTART;VALUE=DATE:20261209", "SUMMARY:One day"))
        val grown = changed(edit(ics, fieldsOf(ics).copy(time = day("2026-12-09", "2026-12-10"))))
        assertEquals("DTEND;VALUE=DATE:20261211", line(grown, "DTEND"))
        val sameLength = changed(edit(ics, fieldsOf(ics).copy(time = day("2026-12-12", "2026-12-12"))))
        assertEquals("DTSTART;VALUE=DATE:20261212", line(sameLength, "DTSTART"))
        assertNull(line(sameLength, "DTEND"))
    }

    @Test
    fun `switching from timed to all-day and back changes the form`() {
        val ics = fixture("01-webcal-simple.ics")
        val allDay = changed(edit(ics, fieldsOf(ics).copy(time = day("2026-12-09"))))
        assertEquals("DTSTART;VALUE=DATE:20261209", line(allDay, "DTSTART"))
        assertEquals("DTEND;VALUE=DATE:20261210", line(allDay, "DTEND"))
        assertTrue(rawLines(allDay, "BEGIN:VTIMEZONE").isNotEmpty(), "the old VTIMEZONE is not removed")

        val ics2 = fixture("02-webcal-allday.ics")
        val timed = changed(edit(ics2, fieldsOf(ics2).copy(time = timed("2026-12-24T09:00:00Z", "2026-12-24T10:00:00Z"))))
        assertEquals("DTSTART;TZID=Europe/Berlin:20261224T100000", line(timed, "DTSTART"))
        assertEquals("DTEND;TZID=Europe/Berlin:20261224T110000", line(timed, "DTEND"))
        assertEquals(1, rawLines(timed, "BEGIN:VTIMEZONE").size, "a VTIMEZONE for the device zone is added")
        assertEquals("TZID:Europe/Berlin", rawLines(timed, "TZID:").single())
    }

    @Test
    fun `6_3 a zone that cannot be resolved exactly is rewritten in the device zone only when the time changes`() {
        val single = Cal.calendar(
            Cal.vevent("DTSTART;TZID=\"Custom Zone: Test\":20261216T090000", "DTEND;TZID=\"Custom Zone: Test\":20261216T093000", "SUMMARY:Odd zone"),
        )
        val f = fieldsOf(single)
        val renamed = changed(edit(single, f.copy(title = "Renamed")))
        assertOnlyTouched(single, renamed, "SUMMARY", "DTSTAMP", "LAST-MODIFIED")
        val moved = changed(edit(single, f.copy(time = timed("2026-12-16T09:00:00Z", "2026-12-16T09:30:00Z"))))
        assertEquals("DTSTART;TZID=Europe/Berlin:20261216T100000", line(moved, "DTSTART"))
        assertEquals("DTEND;TZID=Europe/Berlin:20261216T103000", line(moved, "DTEND"))
        assertEquals(1, rawLines(moved, "BEGIN:VTIMEZONE").size)
    }

    @Test
    fun `an end that is not after the start is rejected, not thrown`() {
        val ics = fixture("01-webcal-simple.ics")
        val fields = fieldsOf(ics)
        assertEquals(EditResult.Rejected(ChangeRejection.END_BEFORE_START), edit(ics, fields.copy(time = timed("2026-12-09T14:00:00Z", "2026-12-09T13:00:00Z"))))
        assertEquals(EditResult.Rejected(ChangeRejection.END_BEFORE_START), edit(ics, fields.copy(time = timed("2026-12-09T14:00:00Z", "2026-12-09T14:00:00Z"))))
        val allDay = fixture("02-webcal-allday.ics")
        assertEquals(EditResult.Rejected(ChangeRejection.END_BEFORE_START), edit(allDay, fieldsOf(allDay).copy(time = day("2026-12-24", "2026-12-23"))))
        // An event that already has no length can still be renamed: the time is unchanged.
        val zero = Cal.calendar(Cal.vevent("DTSTART:20261209T100000Z", "SUMMARY:No length"))
        assertTrue(edit(zero, fieldsOf(zero).copy(title = "Renamed")) is EditResult.Changed)
    }

    @Test
    fun `14_1 Nr 7 an invitation cannot be edited`() {
        val ics = fixture("07-invitation-attendees.ics")
        val fields = fieldsOf(ics)
        assertEquals(EditResult.Rejected(ChangeRejection.READ_ONLY), edit(ics, fields.copy(title = "X"), users = listOf("user@example.org")))
        assertTrue(edit(ics, fields.copy(title = "X"), users = listOf("jane.doe@example.org")) is EditResult.Changed)
    }

    @Test
    fun `an unknown occurrence or unreadable text is NOT_FOUND`() {
        val ics = fixture("01-webcal-simple.ics")
        assertEquals(EditResult.Rejected(ChangeRejection.NOT_FOUND), edit(ics, fieldsOf(ics), key = "20261209T140000"))
        assertEquals(EditResult.Rejected(ChangeRejection.NOT_FOUND), edit("not a calendar", fieldsOf(ics)))
        assertEquals(EditResult.Rejected(ChangeRejection.NOT_FOUND), edit("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n", fieldsOf(ics)))
    }

    // ---- reminders (ER-01, 6.9) ----

    @Test
    fun `ER-01 a removed reminder is deleted, a new one is appended, the others stay`() {
        val ics = fixture("05-alarms.ics")
        val fields = fieldsOf(ics)
        val first = fields.reminders.first()
        assertEquals(ReminderSpec.BeforeStart(15), first)
        val reminders = fields.reminders.drop(1) + ReminderSpec.BeforeStart(30)
        val result = changed(edit(ics, fields.copy(reminders = reminders)))
        val (removed, added) = diff(ics, result)
        assertEquals(listOf("TRIGGER:-PT15M"), removed.filter { it.startsWith("TRIGGER") })
        assertEquals(listOf("TRIGGER:-PT30M"), added.filter { it.startsWith("TRIGGER") })
        assertEquals(1, lines(result, "TRIGGER:-PT15M").size)
        assertNull(line(result, "SEQUENCE"), "reminders do not raise SEQUENCE (the fixture has none)")
    }

    @Test
    fun `kept reminders of every kind survive an edit that passes them back`() {
        val ics = fixture("05-alarms.ics")
        val result = changed(edit(ics, fieldsOf(ics).copy(title = "Renamed")))
        assertEquals(5, de.lulurobb.nckalender.ical.text.IcsParser.parse(result).events.single().components("VALARM").size)
        assertOnlyTouched(ics, result, "SUMMARY", "DTSTAMP", "LAST-MODIFIED")
        // The user removes the visible custom chip but the silent email alarm stays.
        val fields = fieldsOf(ics)
        val withoutCustom = fields.copy(reminders = fields.reminders.filterNot { it is ReminderSpec.Kept && it.visible })
        val removed = changed(edit(ics, withoutCustom))
        val remaining = de.lulurobb.nckalender.ical.text.IcsParser.parse(removed).events.single().components("VALARM").map { it.property("ACTION")!!.value }
        assertEquals(listOf("DISPLAY", "DISPLAY", "DISPLAY", "EMAIL"), remaining)
    }

    @Test
    fun `the new reminder is a display alarm`() {
        val ics = fixture("01-webcal-simple.ics")
        val result = changed(edit(ics, fieldsOf(ics).copy(reminders = listOf(ReminderSpec.BeforeStart(10)))))
        val alarm = de.lulurobb.nckalender.ical.text.IcsParser.parse(result).events.single().components("VALARM").single()
        assertEquals("DISPLAY", alarm.property("ACTION")!!.value)
        assertEquals("-PT10M", alarm.property("TRIGGER")!!.value)
    }

    // ---- recurrence of a single event or the master (WH-01 to WH-07) ----

    @Test
    fun `WH-01 a single event becomes a series and back`() {
        val ics = fixture("01-webcal-simple.ics")
        val spec = RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(java.time.DayOfWeek.WEDNESDAY), end = de.lulurobb.nckalender.model.event.RecurrenceEnd.Count(4))
        val series = changed(edit(ics, fieldsOf(ics).copy(recurrence = RecurrenceChoice.Set(spec))))
        assertEquals("RRULE:FREQ=WEEKLY;BYDAY=WE;COUNT=4", line(series, "RRULE"))
        assertEquals("SEQUENCE:3", line(series, "SEQUENCE"))
        assertEquals(4, EditorTestSupport.keys(series).size)
        // The same choice again: nothing to do.
        val first = EditorTestSupport.keys(series).first()
        assertEquals(EditResult.Unchanged, edit(series, fieldsOf(series, first).copy(recurrence = RecurrenceChoice.Set(spec)), key = first))
        val single = changed(edit(series, fieldsOf(series, first).copy(recurrence = RecurrenceChoice.None), key = first))
        assertNull(line(single, "RRULE"))
        assertEquals(listOf(""), EditorTestSupport.keys(single))
    }

    @Test
    fun `WH-07 a custom rule is untouched by other edits and replaced when the user sets a new one`() {
        val ics = fixture("09-rdate-bysetpos.ics")
        val key = EditorTestSupport.keys(ics).first()
        val renamed = changed(edit(ics, fieldsOf(ics, key).copy(title = "Renamed"), key = key))
        assertOnlyTouched(ics, renamed, "SUMMARY", "DTSTAMP", "LAST-MODIFIED")
        val replaced = changed(edit(ics, fieldsOf(ics, key).copy(recurrence = RecurrenceChoice.Set(RecurrenceSpec(Frequency.DAILY))), key = key))
        assertEquals("RRULE:FREQ=DAILY", line(replaced, "RRULE"))
        assertNull(line(replaced, "RDATE"), "the RDATE belonged to the old recurrence")
        assertEquals(lines(ics, "EXDATE"), lines(replaced, "EXDATE"), "exceptions stay")
    }

    @Test
    fun `a recurrence end before the start is rejected`() {
        val ics = fixture("01-webcal-simple.ics")
        val spec = RecurrenceSpec(Frequency.DAILY, end = de.lulurobb.nckalender.model.event.RecurrenceEnd.Until(java.time.LocalDate.of(2026, 12, 1)))
        assertEquals(EditResult.Rejected(ChangeRejection.END_BEFORE_START), edit(ics, fieldsOf(ics).copy(recurrence = RecurrenceChoice.Set(spec))))
    }
}
