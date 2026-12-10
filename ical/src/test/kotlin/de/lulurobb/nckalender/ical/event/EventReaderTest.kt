package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.IcsFixtures
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.ReminderSpec
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TE-01 to TE-03, TE-07, TE-12, TE-13, WH-06, WH-07, ER-01, 6.4: reading calendar objects into app fields. */
class EventReaderTest {

    private val berlin = Cal.berlin
    private val reader = EventReader(Cal.resolver)
    private val nobody = emptyList<String>()

    private fun parse(text: String, uid: String? = null): ParsedEvent? = reader.parse(IcsParser.parse(text), berlin, uid)

    private fun fixture(name: String, uid: String? = null): ParsedEvent =
        reader.parse(IcsParser.parse(IcsFixtures.read(name).toByteArray(Charsets.UTF_8)), berlin, uid)!!

    /** The content of every occurrence of the object, sorted by start. */
    private fun all(parsed: ParsedEvent, users: Collection<String> = nobody): List<EventContent> =
        reader.occurrences(parsed, Cal.wide, berlin).occurrences.map { reader.content(parsed, it.source, it.time, berlin, users) }

    private fun single(parsed: ParsedEvent, users: Collection<String> = nobody): EventContent = all(parsed, users).single()

    private fun utc(text: String) = Instant.parse(text)

    // ---- fields of the fixtures ----

    @Test
    fun `TE-01 a web calendar event gives title, place, text and time in its zone`() {
        val content = single(fixture("01-webcal-simple.ics"))
        assertEquals("Team meeting", content.title)
        assertEquals("Room 4.01, Building A", content.location)
        assertEquals("Agenda:\n1. Status\n2. Planning; next steps", content.description)
        assertEquals(EventTime.Timed(utc("2026-12-09T13:00:00Z"), utc("2026-12-09T14:00:00Z"), "Europe/Berlin"), content.time)
        assertEquals(RecurrenceInfo.None, content.recurrence)
        assertFalse(content.isRecurring)
        assertTrue(content.reminders.isEmpty())
        assertFalse(content.isInvitation)
        assertFalse(content.isCancelled)
        assertEquals("6f1c2d3e-0001-4a5b-8c9d-aaaaaaaaaa01", content.uid)
    }

    @Test
    fun `TE-01 an all-day event shows its last day inclusive`() {
        val content = single(fixture("02-webcal-allday.ics"))
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 27)), content.time)
        assertNull(content.description)
        assertNull(content.location)
    }

    @Test
    fun `6_4 without an end an all-day event lasts one day and a timed event has no length`() {
        val days = all(fixture("14-floating-utc-duration.ics", "6f1c2d3e-0014-4a5b-8c9d-aaaaaaaaaa19"))
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12)), days.single().time)
        val noEnd = single(fixture("14-floating-utc-duration.ics", "6f1c2d3e-0014-4a5b-8c9d-aaaaaaaaaa18")).time as EventTime.Timed
        assertEquals(noEnd.start, noEnd.end)
        assertEquals("UTC", noEnd.zoneId)
        val floating = single(fixture("14-floating-utc-duration.ics", "6f1c2d3e-0014-4a5b-8c9d-aaaaaaaaaa17")).time as EventTime.Timed
        assertNull(floating.zoneId)
        assertEquals(utc("2026-12-10T17:30:00Z"), floating.start)
        assertEquals(utc("2026-12-10T19:00:00Z"), floating.end)
    }

    @Test
    fun `TE-12 an Outlook event with a Windows zone name is placed in the mapped zone`() {
        val content = single(fixture("06-outlook-windows-zone.ics"))
        assertEquals("Quarterly planning", content.title)
        assertEquals("Conference room 2", content.location)
        assertEquals("Quarterly planning\n\nPlease read the attached paper beforehand.\n", content.description)
        assertEquals(EventTime.Timed(utc("2026-11-18T09:00:00Z"), utc("2026-11-18T10:30:00Z"), "Europe/Berlin"), content.time)
        assertEquals(listOf(ReminderSpec.BeforeStart(15)), content.reminders)
    }

    @Test
    fun `TE-12 an unknown zone without a VTIMEZONE falls back to the device zone`() {
        val content = single(fixture("16-multiple-events-timezones.ics", "6f1c2d3e-0016-4a5b-8c9d-aaaaaaaaaa22"))
        assertEquals(EventTime.Timed(utc("2026-12-16T08:00:00Z"), utc("2026-12-16T08:30:00Z"), "Europe/Berlin"), content.time)
        val newYork = single(fixture("16-multiple-events-timezones.ics", "6f1c2d3e-0016-4a5b-8c9d-aaaaaaaaaa21"))
        assertEquals(EventTime.Timed(utc("2026-12-16T14:00:00Z"), utc("2026-12-16T14:30:00Z"), "America/New_York"), newYork.time)
    }

    @Test
    fun `an Apple event with a travel alarm`() {
        val content = single(fixture("08-apple-style.ics"))
        assertEquals("Concert", content.title)
        assertEquals("Sample Hall\nExample Street 1\n12345 Sample City", content.location)
        assertEquals(listOf(ReminderSpec.BeforeStart(60)), content.reminders)
    }

    @Test
    fun `TE-13 attachments, colour and categories are not read but the event is`() {
        val content = single(fixture("11-attachments.ics"))
        assertEquals("Review with documents", content.title)
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 30)), content.time)
        val withExtras = single(fixture("12-unknown-components-and-x-props.ics"))
        assertEquals("Event with extras", withExtras.title)
        // Floating time is placed in the device zone.
        assertEquals(EventTime.Timed(utc("2026-12-03T09:00:00Z"), utc("2026-12-03T10:00:00Z"), null), withExtras.time)
    }

    @Test
    fun `TE-01 TE-02 escapes, umlauts, folded UTF-8 and lower case names`() {
        val folded = single(fixture("13-folded-utf8.ics"))
        assertEquals("Grünkohlessen mit Familie Müller-Lüdenscheidt \u2013 Fußball & Glühwein", folded.title)
        assertTrue(folded.description!!.startsWith("Bitte mitbringen: Äpfel, Öl, Süßigkeiten"))
        assertEquals("Straße der Gemütlichkeit 7, 12345 Beispielstadt", folded.location)
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 12)), folded.time)

        val escaped = single(fixture("15-escaped-text.ics"))
        assertEquals("Commas, semicolons; backslash \\ and a \"quote\"", escaped.title)
        assertTrue(escaped.description!!.startsWith("Line one\nLine two\nLine three\n\nC:\\temp\\file"))

        val odd = single(fixture("17-odd-formatting.ics"))
        assertEquals("Lower case names and a tab fold", odd.title)
        assertNull(odd.location, "an empty LOCATION is no location")
        assertEquals(EventTime.Timed(utc("2026-12-07T07:00:00Z"), utc("2026-12-07T08:00:00Z"), "Europe/Berlin"), odd.time)
    }

    @Test
    fun `every fixture reads, every event of it gives occurrences without an exception`() {
        for (name in IcsFixtures.names()) {
            for (document in IcsParser.parseAll(IcsFixtures.read(name).toByteArray(Charsets.UTF_8))) {
                for (uid in reader.uids(document)) {
                    val parsed = reader.parse(document, berlin, uid)
                    assertNotNull(parsed, "$name $uid")
                    val contents = all(parsed)
                    assertTrue(contents.isNotEmpty(), "$name $uid has occurrences")
                    contents.forEach { assertEquals(uid, it.uid) }
                }
            }
        }
    }

    @Test
    fun `a file with several UIDs is read one object at a time`() {
        val document = IcsParser.parse(IcsFixtures.read("14-floating-utc-duration.ics"))
        assertEquals(3, reader.uids(document).size)
        val first = reader.parse(document, berlin)!!
        assertEquals("6f1c2d3e-0014-4a5b-8c9d-aaaaaaaaaa17", first.uid)
        assertEquals(2, first.otherEvents.size)
        assertNull(reader.parse(document, berlin, "no-such-uid"))
        assertNull(reader.parse(IcsParser.parse("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nEND:VCALENDAR\r\n"), berlin))
    }

    // ---- series and overrides ----

    @Test
    fun `WH-06 a series with a moved and a cancelled occurrence`() {
        val parsed = fixture("04-series-with-override.ics")
        assertEquals(setOf("20261026T180000", "20261102T180000"), parsed.overrides.keys)
        assertTrue(parsed.rangeOverrides.isEmpty())

        val moved = reader.readOccurrence(parsed, "20261026T180000", berlin, nobody)!!
        assertEquals("Language course (moved)", moved.title)
        assertEquals(EventTime.Timed(utc("2026-10-27T18:00:00Z"), utc("2026-10-27T19:30:00Z"), "Europe/Berlin"), moved.time)
        assertTrue(moved.isRecurring)

        assertNull(reader.occurrence(parsed, "20261102T180000", berlin), "a cancelled occurrence does not exist")
        assertTrue(reader.isCancelled(parsed.overrides.getValue("20261102T180000")))

        val regular = reader.readOccurrence(parsed, "20261109T180000", berlin, nobody)!!
        assertEquals("Language course", regular.title)
        assertEquals(EventTime.Timed(utc("2026-11-09T17:00:00Z"), utc("2026-11-09T18:30:00Z"), "Europe/Berlin"), regular.time)
        assertEquals(RecurrenceInfo.Representable(RecurrenceSpec(Frequency.WEEKLY, end = RecurrenceEnd.Count(10))), regular.recurrence)
        assertNull(reader.occurrence(parsed, "20261109T180001", berlin))
        assertNull(reader.occurrence(parsed, "", berlin), "a series has no occurrence with an empty key")

        assertEquals(9, all(parsed).size, "ten weekly occurrences, one of them cancelled")
    }

    @Test
    fun `WH-01 WH-02 WH-04 a weekly rule with weekdays and an end date is shown by the form`() {
        val content = all(fixture("03-weekly-exdate.ics")).first()
        assertEquals(
            RecurrenceInfo.Representable(
                RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), end = RecurrenceEnd.Until(LocalDate.of(2027, 3, 31))),
            ),
            content.recurrence,
        )
    }

    @Test
    fun `WH-07 a rule with BYSETPOS and RDATE is shown correctly and counted as custom`() {
        val parsed = fixture("09-rdate-bysetpos.ics")
        val first = all(parsed).first()
        assertEquals(RecurrenceInfo.Custom("FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1"), first.recurrence)
        assertTrue(first.isRecurring)
        assertTrue(reader.occurrences(parsed, Cal.wide, berlin).occurrences.size > 3)
    }

    @Test
    fun `6_5 step 6 a THISANDFUTURE override applies to the following occurrences`() {
        val parsed = fixture("10-range-thisandfuture.ics")
        assertEquals(1, parsed.rangeOverrides.size)
        assertEquals(setOf("20261101T080000Z"), parsed.overrides.keys)
        val later = reader.readOccurrence(parsed, "20261115T080000Z", berlin, nobody)!!
        assertEquals("Standup (new time)", later.title)
        assertEquals(EventTime.Timed(utc("2026-11-15T08:30:00Z"), utc("2026-11-15T08:45:00Z"), "UTC"), later.time)
        val before = reader.readOccurrence(parsed, "20261015T080000Z", berlin, nobody)!!
        assertEquals("Standup", before.title)
        assertEquals(utc("2026-10-15T08:00:00Z"), (before.time as EventTime.Timed).start)
        val atRid = reader.readOccurrence(parsed, "20261101T080000Z", berlin, nobody)!!
        assertEquals(utc("2026-11-01T08:30:00Z"), (atRid.time as EventTime.Timed).start)
    }

    @Test
    fun `the keys of the overrides are the keys of the expander for every form of the RECURRENCE-ID`() {
        val text = Cal.calendar(
            Cal.vevent(
                "DTSTART;TZID=Europe/Berlin:20261012T180000", "DTEND;TZID=Europe/Berlin:20261012T190000",
                "RRULE:FREQ=WEEKLY;COUNT=10", "SUMMARY:Series",
            ),
            overrideEvent("RECURRENCE-ID:20261026T170000Z", "20261026T180000", "UTC form"),
            overrideEvent("RECURRENCE-ID:20261102T180000", "20261102T180000", "floating form"),
            overrideEvent("RECURRENCE-ID;TZID=Europe/Berlin:20261109T180000", "20261109T180000", "zoned form"),
            overrideEvent("RECURRENCE-ID;TZID=America/New_York:20261116T120000", "20261116T180000", "other zone"),
        )
        assertKeysAgree(text)

        val allDay = Cal.calendar(
            Cal.vevent("DTSTART;VALUE=DATE:20261012", "RRULE:FREQ=DAILY;COUNT=10"),
            Cal.vevent("RECURRENCE-ID;VALUE=DATE:20261014", "DTSTART;VALUE=DATE:20261014"),
            Cal.vevent("RECURRENCE-ID:20261015T120000", "DTSTART;VALUE=DATE:20261016"),
        )
        assertKeysAgree(allDay)

        val utcMaster = Cal.calendar(
            Cal.vevent("DTSTART:20261012T180000Z", "DTEND:20261012T190000Z", "RRULE:FREQ=DAILY;COUNT=10"),
            Cal.vevent("RECURRENCE-ID;TZID=Europe/Berlin:20261014T200000", "DTSTART:20261014T190000Z"),
            Cal.vevent("RECURRENCE-ID:20261016T180000Z", "DTSTART:20261016T180000Z", "SUMMARY:x"),
        )
        assertKeysAgree(utcMaster)
    }

    /** An override that starts at 20:00 of the given day, whatever its RECURRENCE-ID says. */
    private fun overrideEvent(recurrenceId: String, keyOfTheDay: String, title: String): String =
        Cal.vevent(recurrenceId, "SUMMARY:$title", "DTSTART;TZID=Europe/Berlin:${keyOfTheDay.substring(0, 8)}T200000")

    private fun assertKeysAgree(text: String) {
        val parsed = parse(text)!!
        val expanded = Cal.expand(text).occurrences.filter { it.isOverride }.map { it.recurrenceKey }.toSet()
        assertTrue(expanded.isNotEmpty())
        assertEquals(expanded, parsed.overrides.keys)
        for (key in expanded) assertNotNull(reader.occurrence(parsed, key, berlin), key)
    }

    // ---- tolerance ----

    @Test
    fun `a missing title is an empty title and a broken end falls back to the default`() {
        val noTitle = single(parse(Cal.calendar(Cal.vevent("DTSTART;VALUE=DATE:20261209")))!!)
        assertEquals("", noTitle.title)
        val brokenEnd = single(parse(Cal.calendar(Cal.vevent("DTSTART:20261209T100000Z", "DTEND:soon", "DURATION:PT1H")))!!)
        assertEquals(EventTime.Timed(utc("2026-12-09T10:00:00Z"), utc("2026-12-09T11:00:00Z"), "UTC"), brokenEnd.time)
        val brokenBoth = single(parse(Cal.calendar(Cal.vevent("DTSTART:20261209T100000Z", "DTEND:soon", "DURATION:later")))!!)
        assertEquals(EventTime.Timed(utc("2026-12-09T10:00:00Z"), utc("2026-12-09T10:00:00Z"), "UTC"), brokenBoth.time)
    }

    @Test
    fun `an event without a readable start yields no occurrence but does not fail`() {
        for (start in listOf("SUMMARY:No start", "DTSTART:garbage", "DTSTART;TZID=:20261209T100000")) {
            val parsed = parse(Cal.calendar(Cal.vevent(start)))!!
            assertNull(parsed.masterStart, start)
            assertTrue(reader.occurrences(parsed, Cal.wide, berlin).occurrences.isEmpty(), start)
            assertNull(reader.readOccurrence(parsed, "", berlin, nobody), start)
        }
    }

    @Test
    fun `a broken rule or a broken alarm does not hide the event`() {
        val content = single(
            parse(
                Cal.calendar(
                    Cal.vevent(
                        "DTSTART:20261209T100000Z", "DTEND:20261209T110000Z", "RRULE:FREQ=SOMETIMES;COUNT=x", "SUMMARY:Odd",
                        "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:???", "END:VALARM",
                    ),
                ),
            )!!,
        )
        assertEquals("Odd", content.title)
        assertEquals(RecurrenceInfo.Custom("FREQ=SOMETIMES;COUNT=x"), content.recurrence)
        assertEquals(1, content.reminders.size)
        assertTrue(content.reminders.single() is ReminderSpec.Kept)
    }

    @Test
    fun `an override with an unreadable RECURRENCE-ID or a second master is not used but stays`() {
        val text = Cal.calendar(
            Cal.vevent("DTSTART:20261012T180000Z", "RRULE:FREQ=DAILY;COUNT=3", "SUMMARY:Master"),
            Cal.vevent("RECURRENCE-ID:garbage", "DTSTART:20261013T180000Z", "SUMMARY:Broken id"),
            Cal.vevent("DTSTART:20270101T180000Z", "SUMMARY:Second master"),
            Cal.vevent("RECURRENCE-ID:20261013T180000Z", "DTSTART:20261013T190000Z", "SUMMARY:Good"),
            Cal.vevent("RECURRENCE-ID:20261013T180000Z", "DTSTART:20261013T200000Z", "SUMMARY:Duplicate"),
        )
        val parsed = parse(text)!!
        assertEquals("Master", parsed.master.property("SUMMARY")!!.text())
        assertEquals(listOf("20261013T180000Z"), parsed.overrides.keys.toList())
        assertEquals("Good", parsed.overrides.getValue("20261013T180000Z").property("SUMMARY")!!.text())
        assertEquals(3, parsed.otherEvents.size)
    }

    @Test
    fun `an invitation to one instance of a series has no master and is shown as a single event`() {
        val text = Cal.calendar(
            Cal.vevent(
                "RECURRENCE-ID:20261013T180000Z", "DTSTART:20261013T190000Z", "DTEND:20261013T200000Z", "SUMMARY:One instance",
                "ORGANIZER:mailto:boss@example.org", "ATTENDEE:mailto:me@example.org",
            ),
        )
        val parsed = parse(text)!!
        assertTrue(parsed.isStandaloneOverride)
        val content = reader.readOccurrence(parsed, "", berlin, listOf("me@example.org"))!!
        assertEquals("One instance", content.title)
        assertEquals(utc("2026-10-13T19:00:00Z"), (content.time as EventTime.Timed).start)
        assertTrue(content.isInvitation)
        assertFalse(content.isRecurring)
    }

    @Test
    fun `a cancelled single event is reported as cancelled`() {
        val parsed = parse(Cal.calendar(Cal.vevent("DTSTART:20261209T100000Z", "STATUS:CANCELLED")))!!
        val time = EventTime.Timed(utc("2026-12-09T10:00:00Z"), utc("2026-12-09T10:00:00Z"), "UTC")
        assertTrue(reader.content(parsed, parsed.master, time, berlin, nobody).isCancelled)
        // A cancelled event is not shown and gets no reminders: it is not among the occurrences (6.4).
        assertTrue(reader.occurrences(parsed, Cal.wide, berlin).occurrences.isEmpty())
        assertNull(reader.occurrence(parsed, "", berlin))
        assertNull(reader.readOccurrence(parsed, "", berlin, nobody))
    }

    @Test
    fun `an override without own alarms has none, the master keeps its own`() {
        val text = Cal.calendar(
            Cal.vevent("DTSTART:20261012T180000Z", "RRULE:FREQ=DAILY;COUNT=3", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT10M", "END:VALARM"),
            Cal.vevent("RECURRENCE-ID:20261013T180000Z", "DTSTART:20261013T190000Z", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT30M", "END:VALARM"),
            Cal.vevent("RECURRENCE-ID:20261014T180000Z", "DTSTART:20261014T190000Z"),
        )
        val parsed = parse(text)!!
        assertEquals(listOf(ReminderSpec.BeforeStart(10)), reader.readOccurrence(parsed, "20261012T180000Z", berlin, nobody)!!.reminders)
        assertEquals(listOf(ReminderSpec.BeforeStart(30)), reader.readOccurrence(parsed, "20261013T180000Z", berlin, nobody)!!.reminders)
        assertEquals(emptyList(), reader.readOccurrence(parsed, "20261014T180000Z", berlin, nobody)!!.reminders)
        assertEquals(listOf(ReminderSpec.BeforeStart(10)), parsed.alarms.map { it.spec })
    }

    // ---- invitations (14.1 Nr. 7) ----

    private val invitation = Cal.calendar(
        Cal.vevent(
            "DTSTART:20261120T090000Z", "DTEND:20261120T100000Z", "SUMMARY:Kickoff",
            "ORGANIZER;CN=\"Doe, Jane\":MAILTO:Jane.Doe@Example.org",
            "ATTENDEE;ROLE=CHAIR:mailto:jane.doe@example.org",
            "ATTENDEE;RSVP=TRUE:mailto:Sam.Sample@example.org",
        ),
    )

    private fun isInvitation(vararg users: String, text: String = invitation): Boolean = single(parse(text)!!, users.toList()).isInvitation

    @Test
    fun `an event with a foreign organizer and the user as attendee is an invitation, in any spelling of the address`() {
        assertTrue(isInvitation("sam.sample@example.org"))
        assertTrue(isInvitation("SAM.SAMPLE@EXAMPLE.ORG"))
        assertTrue(isInvitation("mailto:sam.sample@example.org"))
        assertTrue(isInvitation("MailTo:Sam.Sample@Example.org"))
        assertTrue(isInvitation("  sam.sample@example.org "))
        assertTrue(isInvitation("other@example.org", "sam.sample@example.org"))
    }

    @Test
    fun `an event is no invitation if the user organizes it, is not invited or has no address`() {
        assertFalse(isInvitation("jane.doe@example.org"))
        assertFalse(isInvitation("jane.doe@example.org", "sam.sample@example.org"))
        assertFalse(isInvitation("stranger@example.org"))
        assertFalse(isInvitation())
        assertFalse(isInvitation("", " "))
        val noOrganizer = Cal.calendar(Cal.vevent("DTSTART:20261120T090000Z", "ATTENDEE:mailto:sam.sample@example.org"))
        assertFalse(isInvitation("sam.sample@example.org", text = noOrganizer))
        val noAttendee = Cal.calendar(Cal.vevent("DTSTART:20261120T090000Z", "ORGANIZER:mailto:jane.doe@example.org"))
        assertFalse(isInvitation("sam.sample@example.org", text = noAttendee))
    }

    @Test
    fun `fixtures 06 07 and 20 are invitations for the invited user only`() {
        assertTrue(single(fixture("06-outlook-windows-zone.ics"), listOf("sam.sample@example.org")).isInvitation)
        assertFalse(single(fixture("06-outlook-windows-zone.ics"), listOf("jane.doe@example.org")).isInvitation)
        assertTrue(single(fixture("07-invitation-attendees.ics"), listOf("user@example.org")).isInvitation)
        assertFalse(single(fixture("07-invitation-attendees.ics"), listOf("jane.doe@example.org")).isInvitation)
        assertTrue(single(fixture("20-nextcloud-full-event.ics"), listOf("mailto:USER@example.org")).isInvitation)
        assertFalse(single(fixture("20-nextcloud-full-event.ics"), listOf("nobody@example.org")).isInvitation)
        // 11 has an organizer and an attendee line for the user, but the organizer is someone else.
        assertTrue(single(fixture("11-attachments.ics"), listOf("user@example.org")).isInvitation)
    }

    @Test
    fun `an EMAIL parameter counts as an address of the line`() {
        val text = Cal.calendar(
            Cal.vevent(
                "DTSTART:20261120T090000Z", "ORGANIZER;EMAIL=boss@example.org:urn:uuid:1234",
                "ATTENDEE;EMAIL=me@example.org:urn:uuid:5678",
            ),
        )
        assertTrue(isInvitation("me@example.org", text = text))
        assertFalse(isInvitation("me@example.org", "boss@example.org", text = text))
    }

    @Test
    fun `an override without organizer lines uses the master for the invitation check`() {
        val text = Cal.calendar(
            Cal.vevent(
                "DTSTART:20261012T180000Z", "RRULE:FREQ=DAILY;COUNT=3", "ORGANIZER:mailto:boss@example.org", "ATTENDEE:mailto:me@example.org",
            ),
            Cal.vevent("RECURRENCE-ID:20261013T180000Z", "DTSTART:20261013T190000Z"),
        )
        val parsed = parse(text)!!
        assertTrue(reader.readOccurrence(parsed, "20261013T180000Z", berlin, listOf("me@example.org"))!!.isInvitation)
    }

    // ---- detail ----

    @Test
    fun `the detail takes the edit and delete rights from the calendar and removes them for invitations`() {
        val ref = OccurrenceRef(ObjectId(7), "")
        val plain = single(fixture("01-webcal-simple.ics"))
        val rights = plain.toDetail(ref, CalendarId(3), calendarCanModify = true, calendarCanDelete = false, hasConflict = true)
        assertTrue(rights.canEdit)
        assertFalse(rights.canDelete)
        assertTrue(rights.hasConflict)
        assertFalse(rights.uploadRejected)
        assertEquals(plain.title, rights.title)
        assertEquals(CalendarId(3), rights.calendarId)

        val invited = single(fixture("07-invitation-attendees.ics"), listOf("user@example.org"))
        val detail = invited.toDetail(ref, CalendarId(3), calendarCanModify = true, calendarCanDelete = true)
        assertTrue(detail.isInvitation)
        assertFalse(detail.canEdit)
        assertFalse(detail.canDelete)
        assertFalse(plain.toDetail(ref, CalendarId(3), calendarCanModify = false, calendarCanDelete = false).canEdit)
    }
}
