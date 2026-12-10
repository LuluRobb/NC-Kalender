package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.event.EditorTestSupport.assertOnlyTouched
import de.lulurobb.nckalender.ical.event.EditorTestSupport.berlin
import de.lulurobb.nckalender.ical.event.EditorTestSupport.changed
import de.lulurobb.nckalender.ical.event.EditorTestSupport.editor
import de.lulurobb.nckalender.ical.event.EditorTestSupport.fieldsOf
import de.lulurobb.nckalender.ical.event.EditorTestSupport.now
import de.lulurobb.nckalender.ical.event.EditorTestSupport.reader
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeStatus
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.SeriesScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Attendees and invitations in `:ical` (TN-01 to TN-04, TE-13): reading the lines, lossless adding and removing, the organizer of the
 * first attendee, series deltas, and the answer to an invitation. Synthetic data, example.org addresses only.
 */
class AttendeeEditingTest {

    private val me = listOf("mailto:anna@example.org")
    private val organizer = Attendee(address = "anna@example.org", name = "Anna Muster")

    private fun cal(vararg events: String) =
        (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Test//EN") + events.toList() + "END:VCALENDAR").joinToString("\r\n") + "\r\n"

    private val plain = cal(
        "BEGIN:VEVENT", "UID:plain-1", "DTSTAMP:20261201T080000Z", "DTSTART:20261210T130000Z", "DTEND:20261210T140000Z",
        "SUMMARY:Projektrunde", "SEQUENCE:2", "X-CUSTOM;X-P=1:bleibt", "END:VEVENT",
    )

    private val withAttendees = cal(
        "BEGIN:VEVENT", "UID:own-1", "DTSTAMP:20261201T080000Z", "DTSTART:20261210T130000Z", "DTEND:20261210T140000Z",
        "SUMMARY:Projektrunde", "SEQUENCE:2",
        "ORGANIZER;CN=Anna Muster:mailto:anna@example.org",
        "ATTENDEE;CN=Jan Beispiel;PARTSTAT=ACCEPTED;SCHEDULE-STATUS=1.2:mailto:jan@example.org",
        "ATTENDEE;CN=\"Probe, Hannah\";PARTSTAT=DECLINED;X-NUM-GUESTS=0:mailto:HANNAH@example.org",
        "ATTENDEE;PARTSTAT=TENTATIVE:mailto:gast@example.org",
        "ATTENDEE;RSVP=TRUE:mailto:offen@example.org",
        "END:VEVENT",
    )

    private val invitation = cal(
        "BEGIN:VEVENT", "UID:inv-1", "DTSTAMP:20261201T080000Z", "DTSTART;TZID=Europe/Berlin:20261211T140000", "DTEND;TZID=Europe/Berlin:20261211T150000",
        "RRULE:FREQ=WEEKLY;COUNT=4", "SUMMARY:Abstimmung", "SEQUENCE:3", "LAST-MODIFIED:20261201T080000Z",
        "ORGANIZER;CN=Jan Beispiel:mailto:jan@example.org",
        "ATTENDEE;CN=Anna Muster;PARTSTAT=NEEDS-ACTION;RSVP=TRUE;X-FOO=bar:mailto:Anna@Example.org",
        "ATTENDEE;CN=Hannah;PARTSTAT=ACCEPTED:mailto:hannah@example.org",
        "END:VEVENT",
        "BEGIN:VEVENT", "UID:inv-1", "DTSTAMP:20261201T080000Z", "RECURRENCE-ID;TZID=Europe/Berlin:20261218T140000",
        "DTSTART;TZID=Europe/Berlin:20261218T160000", "DTEND;TZID=Europe/Berlin:20261218T170000", "SUMMARY:Abstimmung (später)", "SEQUENCE:3",
        "ORGANIZER;CN=Jan Beispiel:mailto:jan@example.org",
        "ATTENDEE;CN=Anna Muster;PARTSTAT=NEEDS-ACTION;RSVP=TRUE:mailto:anna@example.org",
        "END:VEVENT",
    )

    private fun content(ics: String, key: String = if ("RRULE" in ics) "20261211T140000" else "") = reader.parse(IcsParser.parse(ics), berlin)!!.let { parsed ->
        val spec = reader.occurrence(parsed, key, berlin)!!
        reader.content(parsed, spec.source, spec.time, berlin, me)
    }

    private fun lines(text: String) = text.replace("\r\n ", "").split("\r\n")

    // ---- reading (TN-02) ----

    @Test
    fun `TN-02 the reader lists attendees with their answers, the organizer and the user`() {
        val read = content(withAttendees)
        assertEquals(
            listOf(
                AttendeeStatus.ACCEPTED to "Jan Beispiel", AttendeeStatus.DECLINED to "Probe, Hannah",
                AttendeeStatus.TENTATIVE to null, AttendeeStatus.NEEDS_ACTION to null,
            ),
            read.attendees.map { it.status to it.name },
        )
        assertEquals("HANNAH@example.org", read.attendees[1].address)
        assertEquals("hannah@example.org", read.attendees[1].key)
        val owner = read.organizer!!
        assertTrue(owner.isOrganizer && owner.isUser)
        assertEquals(AttendeeStatus.ACCEPTED, owner.status)
        assertFalse(read.isInvitation)
    }

    @Test
    fun `TN-02 the detail puts the organizer first and the own answer of an invitation`() {
        val read = content(invitation)
        assertTrue(read.isInvitation)
        val detail = read.toDetail(de.lulurobb.nckalender.model.OccurrenceRef(de.lulurobb.nckalender.model.ObjectId(1), ""), de.lulurobb.nckalender.model.CalendarId(1), true, true)
        assertEquals(listOf("jan@example.org", "Anna@Example.org", "hannah@example.org"), detail.attendees.map { it.address })
        assertTrue(detail.attendees.first().isOrganizer)
        assertTrue(detail.attendees[1].isUser)
        assertEquals(AttendeeStatus.NEEDS_ACTION, detail.ownAnswer)
        assertFalse(detail.canEdit)
        assertFalse(detail.canDelete)
    }

    @Test
    fun `an unknown PARTSTAT counts as no answer`() {
        assertEquals(AttendeeStatus.NEEDS_ACTION, AttendeeStatus.fromIcs("DELEGATED"))
        assertEquals(AttendeeStatus.NEEDS_ACTION, AttendeeStatus.fromIcs(null))
        assertEquals(AttendeeStatus.TENTATIVE, AttendeeStatus.fromIcs(" tentative "))
    }

    // ---- editing (TN-01, TE-13) ----

    @Test
    fun `TN-01 the first attendee brings the user as organizer, the rest of the text stays byte-equal and SEQUENCE stays`() {
        val fields = fieldsOf(plain, userAddresses = me).copy(attendees = listOf(Attendee("jan@example.org", "Jan Beispiel")))
        val text = changed(editor.apply(plain, "", fields, SeriesScope.ALL, now, berlin, me, organizer))
        assertOnlyTouched(plain, text, "ORGANIZER", "ATTENDEE", "DTSTAMP", "LAST-MODIFIED")
        assertTrue("ORGANIZER;CN=Anna Muster:mailto:anna@example.org" in lines(text))
        assertTrue("ATTENDEE;CN=Jan Beispiel;CUTYPE=INDIVIDUAL;PARTSTAT=NEEDS-ACTION;ROLE=REQ-PARTICIPANT;RSVP=TRUE:mailto:jan@example.org" in lines(text))
        assertTrue("SEQUENCE:2" in lines(text))
        assertTrue("X-CUSTOM;X-P=1:bleibt" in lines(text))
    }

    @Test
    fun `TN-01 removing one attendee deletes only its line, the others keep their parameters`() {
        val base = fieldsOf(withAttendees, userAddresses = me)
        val read = content(withAttendees)
        val fields = base.copy(attendees = read.attendees.filter { it.key != "gast@example.org" })
        val text = changed(editor.apply(withAttendees, "", fields, SeriesScope.ALL, now, berlin, me, organizer))
        val (removed, added) = EditorTestSupport.diff(withAttendees, text)
        assertEquals(listOf("ATTENDEE;PARTSTAT=TENTATIVE:mailto:gast@example.org"), removed.filter { it.startsWith("ATTENDEE") })
        assertTrue(added.none { it.startsWith("ATTENDEE") || it.startsWith("ORGANIZER") })
        assertTrue("ATTENDEE;CN=Jan Beispiel;PARTSTAT=ACCEPTED;SCHEDULE-STATUS=1.2:mailto:jan@example.org" in lines(text))
    }

    @Test
    fun `TN-01 removing the last attendee removes the own organizer too`() {
        val fields = fieldsOf(withAttendees, userAddresses = me).copy(attendees = emptyList())
        val text = changed(editor.apply(withAttendees, "", fields, SeriesScope.ALL, now, berlin, me, organizer))
        assertTrue(lines(text).none { it.startsWith("ATTENDEE") || it.startsWith("ORGANIZER") })
        assertOnlyTouched(withAttendees, text, "ORGANIZER", "ATTENDEE", "DTSTAMP", "LAST-MODIFIED")
    }

    @Test
    fun `TE-13 attendees null or the same addresses change nothing`() {
        val read = content(withAttendees)
        val base = fieldsOf(withAttendees, userAddresses = me)
        assertEquals(EditResult.Unchanged, editor.apply(withAttendees, "", base, SeriesScope.ALL, now, berlin, me, organizer))
        // Same addresses, other case and other names: still no change.
        val same = read.attendees.map { it.copy(address = it.address.uppercase(), name = "x") }
        assertEquals(EditResult.Unchanged, editor.apply(withAttendees, "", base.copy(attendees = same), SeriesScope.ALL, now, berlin, me, organizer))
    }

    @Test
    fun `TN-01 an existing organizer is never replaced and an added address that is there already is not doubled`() {
        val read = content(withAttendees)
        val fields = fieldsOf(withAttendees, userAddresses = me).copy(attendees = read.attendees + Attendee("neu@example.org") + Attendee("NEU@example.org"))
        val text = changed(editor.apply(withAttendees, "", fields, SeriesScope.ALL, now, berlin, me, Attendee("other@example.org")))
        assertEquals(1, lines(text).count { it.startsWith("ORGANIZER") })
        assertEquals(1, lines(text).count { it.endsWith(":mailto:neu@example.org") })
    }

    @Test
    fun `TN-01 a change of the whole series goes to overrides with own attendees as a delta`() {
        val series = cal(
            "BEGIN:VEVENT", "UID:s-1", "DTSTAMP:20261201T080000Z", "DTSTART;TZID=Europe/Berlin:20261211T140000", "DTEND;TZID=Europe/Berlin:20261211T150000",
            "RRULE:FREQ=WEEKLY;COUNT=4", "SUMMARY:Runde", "ORGANIZER:mailto:anna@example.org",
            "ATTENDEE:mailto:jan@example.org", "ATTENDEE:mailto:hannah@example.org", "END:VEVENT",
            "BEGIN:VEVENT", "UID:s-1", "DTSTAMP:20261201T080000Z", "RECURRENCE-ID;TZID=Europe/Berlin:20261218T140000",
            "DTSTART;TZID=Europe/Berlin:20261218T160000", "DTEND;TZID=Europe/Berlin:20261218T170000", "SUMMARY:Runde",
            // This occurrence left Hannah out: removing Jan and adding Lea must not bring her back.
            "ORGANIZER:mailto:anna@example.org", "ATTENDEE:mailto:jan@example.org", "END:VEVENT",
        )
        val read = content(series)
        val fields = fieldsOf(series, "20261211T140000", userAddresses = me).copy(attendees = read.attendees.filter { it.key != "jan@example.org" } + Attendee("lea@example.org"))
        val text = changed(editor.apply(series, "20261211T140000", fields, SeriesScope.ALL, now, berlin, me, organizer))
        val events = text.replace("\r\n ", "").split("BEGIN:VEVENT").drop(1)
        assertEquals(listOf("mailto:hannah@example.org", "mailto:lea@example.org"), events[0].lines().filter { it.startsWith("ATTENDEE") }.map { it.substringAfter(":").trim() })
        assertEquals(listOf("mailto:lea@example.org"), events[1].lines().filter { it.startsWith("ATTENDEE") }.map { it.substringAfter(":").trim() })
    }

    private fun lineless(masterLines: List<String>) = cal(
        *(listOf(
            "BEGIN:VEVENT", "UID:l-1", "DTSTAMP:20261201T080000Z", "DTSTART;TZID=Europe/Berlin:20261211T140000", "DTEND;TZID=Europe/Berlin:20261211T150000",
            "RRULE:FREQ=WEEKLY;COUNT=4", "SUMMARY:Runde",
        ) + masterLines + listOf(
            "END:VEVENT",
            "BEGIN:VEVENT", "UID:l-1", "DTSTAMP:20261201T080000Z", "RECURRENCE-ID;TZID=Europe/Berlin:20261218T140000",
            "DTSTART;TZID=Europe/Berlin:20261218T160000", "DTEND;TZID=Europe/Berlin:20261218T170000", "SUMMARY:Runde später", "END:VEVENT",
        )).toTypedArray(),
    )

    private fun people(text: String, event: Int): List<String> =
        text.replace("\r\n ", "").split("BEGIN:VEVENT").drop(1)[event].lines().filter { it.startsWith("ATTENDEE") || it.startsWith("ORGANIZER") }
            .map { it.substringBefore(";").substringBefore(":") + " " + it.substringAfterLast(":") }

    @Test
    fun `TN-01 the first attendee of a series also reaches an override without lines of its own`() {
        val series = lineless(emptyList())
        val fields = fieldsOf(series, "20261211T140000", userAddresses = me).copy(attendees = listOf(Attendee("jan@example.org", "Jan")))
        val text = changed(editor.apply(series, "20261211T140000", fields, SeriesScope.ALL, now, berlin, me, organizer))
        val expected = listOf("ORGANIZER anna@example.org", "ATTENDEE jan@example.org")
        assertEquals(expected, people(text, 0))
        assertEquals(expected, people(text, 1), "the override inherited the master's lines and gets copies of the new ones")
    }

    @Test
    fun `TN-01 THIS on an override without lines copies the master's lines first, then adds or removes`() {
        val series = lineless(listOf("ORGANIZER;CN=Anna Muster:mailto:anna@example.org", "ATTENDEE;PARTSTAT=ACCEPTED:mailto:jan@example.org", "ATTENDEE:mailto:hannah@example.org"))
        val key = "20261218T140000"
        val read = content(series, key)
        assertEquals(listOf("jan@example.org", "hannah@example.org"), read.attendees.map { it.key }, "the override shows the master's attendees")

        val added = changed(editor.apply(series, key, fieldsOf(series, key, me).copy(attendees = read.attendees + Attendee("lea@example.org")), SeriesScope.THIS, now, berlin, me, organizer))
        assertEquals(listOf("ORGANIZER anna@example.org", "ATTENDEE jan@example.org", "ATTENDEE hannah@example.org"), people(added, 0), "the master stays")
        assertEquals(listOf("ORGANIZER anna@example.org", "ATTENDEE jan@example.org", "ATTENDEE hannah@example.org", "ATTENDEE lea@example.org"), people(added, 1))
        assertTrue("ATTENDEE;PARTSTAT=ACCEPTED:mailto:jan@example.org" in lines(added), "copied lines keep their parameters")

        val removed = changed(editor.apply(series, key, fieldsOf(series, key, me).copy(attendees = read.attendees.filter { it.key != "jan@example.org" }), SeriesScope.THIS, now, berlin, me, organizer))
        assertEquals(listOf("ORGANIZER anna@example.org", "ATTENDEE jan@example.org", "ATTENDEE hannah@example.org"), people(removed, 0))
        assertEquals(listOf("ORGANIZER anna@example.org", "ATTENDEE hannah@example.org"), people(removed, 1))
    }

    @Test
    fun `TN-04 an invitation stays read-only for the form, also for attendee changes`() {
        val fields = fieldsOf(invitation, "20261211T140000", userAddresses = me).copy(attendees = emptyList())
        assertEquals(EditResult.Rejected(ChangeRejection.READ_ONLY), editor.apply(invitation, "20261211T140000", fields, SeriesScope.ALL, now, berlin, me, organizer))
    }

    @Test
    fun `TN-01 a new event gets the attendees and the organizer`() {
        val text = AttendeeLines.withAttendees(plain, listOf(Attendee("jan@example.org", "Jan")), organizer, me)
        assertTrue("ORGANIZER;CN=Anna Muster:mailto:anna@example.org" in lines(text))
        assertEquals(1, lines(text).count { it.startsWith("ATTENDEE;CN=Jan;") })
        assertEquals(plain, AttendeeLines.withAttendees(plain, emptyList(), organizer, me))
    }

    // ---- answering (TN-03) ----

    @Test
    fun `TN-03 the answer sets PARTSTAT on every own line of the series, keeps RSVP and X- parameters, SEQUENCE stays`() {
        val text = AttendeeLines.answer(invitation, AttendeeStatus.ACCEPTED, me, now)!!
        assertOnlyTouched(invitation, text, "ATTENDEE;CN=Anna Muster", "DTSTAMP", "LAST-MODIFIED")
        assertTrue("ATTENDEE;CN=Anna Muster;PARTSTAT=ACCEPTED;RSVP=TRUE;X-FOO=bar:mailto:Anna@Example.org" in lines(text))
        assertTrue("ATTENDEE;CN=Anna Muster;PARTSTAT=ACCEPTED;RSVP=TRUE:mailto:anna@example.org" in lines(text))
        assertEquals(2, lines(text).count { it == "SEQUENCE:3" })
        assertEquals(2, lines(text).count { it == "DTSTAMP:20261209T101530Z" })
        assertTrue("ATTENDEE;CN=Hannah;PARTSTAT=ACCEPTED:mailto:hannah@example.org" in lines(text))
        // Round trip: the reader sees the answer.
        assertEquals(AttendeeStatus.ACCEPTED, content(text).toDetail(de.lulurobb.nckalender.model.OccurrenceRef(de.lulurobb.nckalender.model.ObjectId(1), ""), de.lulurobb.nckalender.model.CalendarId(1), true, true).ownAnswer)
    }

    @Test
    fun `TN-03 the same answer again leaves the text as it is, without an own line there is no answer`() {
        val accepted = AttendeeLines.answer(invitation, AttendeeStatus.DECLINED, me, now)!!
        assertEquals(accepted, AttendeeLines.answer(accepted, AttendeeStatus.DECLINED, me, now))
        assertNull(AttendeeLines.answer(plain, AttendeeStatus.ACCEPTED, me, now))
        assertNull(AttendeeLines.answer(invitation, AttendeeStatus.ACCEPTED, emptyList(), now))
        assertNull(AttendeeLines.answer("kein Kalender", AttendeeStatus.ACCEPTED, me, now))
    }

    @Test
    fun `TN-01 mail address check`() {
        assertTrue(Attendee.isMailAddress("lea@example.org"))
        assertTrue(Attendee.isMailAddress(" lea.m+test@sub.example.org "))
        assertFalse(Attendee.isMailAddress("lea@example"))
        assertFalse(Attendee.isMailAddress("lea example.org"))
        assertFalse(Attendee.isMailAddress("a b@example.org"))
        assertFalse(Attendee.isMailAddress("<lea@example.org>"))
        assertEquals("lea@example.org", Attendee.keyOf(" MAILTO:Lea@Example.org "))
    }
}
