package de.lulurobb.nckalender.ical.event

import de.lulurobb.nckalender.ical.Cal
import de.lulurobb.nckalender.ical.alarm.AlarmCodec
import de.lulurobb.nckalender.ical.recur.RecurrenceCodec
import de.lulurobb.nckalender.ical.recur.SeriesStart
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.ical.value.IcsDateTime
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.ReminderSpec
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Findings of the review of AP-10a: frames, alarm keys, acknowledgements, override-only objects, builder checks. */
class Ap10aReviewTest {

    private val berlin = Cal.berlin
    private val reader = EventReader(Cal.resolver)
    private val now = Instant.parse("2026-12-09T10:15:30Z")

    private fun fields(time: EventTime, recurrence: RecurrenceChoice = RecurrenceChoice.None, title: String = "Event", reminders: List<ReminderSpec> = emptyList()) =
        EventFields(title, time, CalendarId(1), null, null, reminders, recurrence)

    private fun starts(text: String, zone: ZoneId = berlin): List<Instant> {
        val parsed = reader.parse(IcsParser.parse(text), zone)!!
        return reader.occurrences(parsed, Cal.window("2026-12-01T00:00:00Z", "2027-02-01T00:00:00Z"), zone).occurrences.map { (it.time as EventTime.Timed).start }
    }

    // ---- M1: frames ----

    @Test
    fun `M1 a weekly series in a fixed-offset device zone stays on its local weekday`() {
        // Monday 03:00 in UTC+5 is Sunday 22:00Z.
        val zone = ZoneId.of("Etc/GMT-5")
        val time = EventTime.Timed(Instant.parse("2026-12-06T22:00:00Z"), Instant.parse("2026-12-06T23:00:00Z"), null)
        val weekly = RecurrenceChoice.Set(RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.MONDAY)))
        val event = NewEventBuilder("0.1.0") { "uid-1" }.build(fields(time, weekly), now, zone)
        assertTrue(event.text.contains("DTSTART;TZID=Etc/GMT-5:20261207T030000"), "a named fixed zone gets a TZID and a VTIMEZONE")
        assertTrue(event.text.contains("BEGIN:VTIMEZONE"))
        assertTrue(event.text.contains("RRULE:FREQ=WEEKLY;BYDAY=MO"))
        val instants = starts(event.text, zone)
        assertTrue(instants.take(3).all { LocalDateTime.ofInstant(it, zone).dayOfWeek == DayOfWeek.MONDAY })
        assertEquals(Instant.parse("2026-12-06T22:00:00Z"), instants.first())
    }

    @Test
    fun `M1 a UTC start near midnight shifts the weekday into the rule's frame`() {
        // A bare offset has no name: it is written as UTC, and BYDAY moves to the UTC weekday (Sunday).
        val zone = ZoneOffset.ofHours(5)
        val time = EventTime.Timed(Instant.parse("2026-12-06T22:00:00Z"), Instant.parse("2026-12-06T23:00:00Z"), null)
        val weekly = RecurrenceChoice.Set(RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.MONDAY)))
        val event = NewEventBuilder("0.1.0") { "uid-1" }.build(fields(time, weekly), now, zone)
        assertTrue(event.text.contains("DTSTART:20261206T220000Z"))
        assertTrue(event.text.contains("RRULE:FREQ=WEEKLY;BYDAY=SU"))
        assertTrue(starts(event.text, zone).take(3).all { LocalDateTime.ofInstant(it, zone).dayOfWeek == DayOfWeek.MONDAY })
        // An n-th weekday cannot be moved to the other day: refused with a typed problem, build throws.
        val nth = RecurrenceChoice.Set(RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(2, DayOfWeek.MONDAY)))
        val builder = NewEventBuilder("0.1.0") { "uid-1" }
        assertEquals(NewEventBuilder.Problem.RECURRENCE_NOT_WRITABLE, builder.check(fields(time, nth), zone))
        assertFailsWith<IllegalArgumentException> { builder.build(fields(time, nth), now, zone) }
    }

    @Test
    fun `M1 the form shows the user's weekdays for a series in another zone and writes them back in the rule's frame`() {
        // Monday 20:00 in New York is Tuesday 02:00 in Berlin.
        val start = SeriesStart.of(IcsDateTime.Zoned(LocalDateTime.of(2026, 12, 7, 20, 0), "America/New_York"), Cal.newYork, berlin)
        assertNull(RecurrenceCodec.parse("FREQ=WEEKLY;BYDAY=MO", start), "the form would show Monday, the user sees Tuesday")
        assertNull(RecurrenceCodec.parse("FREQ=WEEKLY", start), "without BYDAY the weekday is that of the start")
        assertNull(RecurrenceCodec.parse("FREQ=MONTHLY;BYDAY=2MO", start))
        assertEquals(RecurrenceSpec(Frequency.DAILY), RecurrenceCodec.parse("FREQ=DAILY", start))
        // The user adds Thursday to Tuesday: the rule frame has Monday and Wednesday.
        val spec = RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY))
        assertEquals("FREQ=WEEKLY;BYDAY=MO,WE", RecurrenceCodec.format(spec, start))
        val nth = RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(2, DayOfWeek.TUESDAY))
        assertEquals(RecurrenceCodec.WriteResult.Refused(RecurrenceCodec.WriteProblem.NTH_WEEKDAY_ACROSS_DAY_BOUNDARY), RecurrenceCodec.write(nth, start))
    }

    @Test
    fun `an end date before the start is refused, not written as an invalid rule`() {
        val start = SeriesStart.of(IcsDateTime.Zoned(LocalDateTime.of(2026, 12, 7, 10, 0), "Europe/Berlin"), berlin, berlin)
        val spec = RecurrenceSpec(Frequency.DAILY, end = RecurrenceEnd.Until(LocalDate.of(2026, 12, 6)))
        assertEquals(RecurrenceCodec.WriteResult.Refused(RecurrenceCodec.WriteProblem.UNTIL_BEFORE_START), RecurrenceCodec.write(spec, start))
        assertFailsWith<IllegalArgumentException> { RecurrenceCodec.format(spec, start) }
    }

    @Test
    fun `an UNTIL in the zone of the rule is shown as the day of the device zone`() {
        val start = SeriesStart.of(IcsDateTime.Zoned(LocalDateTime.of(2026, 12, 7, 20, 0), "America/New_York"), Cal.newYork, berlin)
        // The last occurrence is Dec 31, 20:00 New York = Jan 1, 02:00 Berlin.
        for (until in listOf("20261231T235959", "20261231")) {
            assertEquals(RecurrenceEnd.Until(LocalDate.of(2027, 1, 1)), RecurrenceCodec.parse("FREQ=DAILY;UNTIL=$until", start)!!.end, until)
        }
        assertEquals(RecurrenceEnd.Until(LocalDate.of(2027, 1, 1)), RecurrenceCodec.parse("FREQ=DAILY;UNTIL=20270101T045959Z", start)!!.end)
    }

    // ---- M2: cancelled events ----

    @Test
    fun `M2 a cancelled series master shows nothing, a cancelled override hides only its instance`() {
        val cancelled = Cal.calendar(Cal.vevent("DTSTART:20261210T100000Z", "RRULE:FREQ=DAILY;COUNT=3", "STATUS:CANCELLED"))
        val parsed = reader.parse(IcsParser.parse(cancelled), berlin)!!
        assertTrue(reader.occurrences(parsed, Cal.wide, berlin).occurrences.isEmpty())
        assertNull(reader.occurrence(parsed, "20261210T100000Z", berlin))
    }

    // ---- minor 1 and 7: alarm keys ----

    private fun alarmComponent(vararg lines: String): IcsComponent {
        val event = IcsParser.parse(Cal.calendar(Cal.vevent("DTSTART:20261215T080000Z", *(lines.toList().flatMap { listOf("BEGIN:VALARM") + it.split("|") + "END:VALARM" }).toTypedArray()))).events.single()
        return event
    }

    private fun keysOf(event: IcsComponent) = AlarmCodec.read(event, false, berlin).map { it.key }

    @Test
    fun `an alarm key is pinned by a golden vector`() {
        val event = alarmComponent("ACTION:DISPLAY|DESCRIPTION:Reminder|TRIGGER:-PT15M", "ACTION:DISPLAY|DESCRIPTION:Reminder|TRIGGER:-PT15M")
        assertEquals(listOf("06c9120da3d431b4", "b9a14a50c4362294"), keysOf(event))
    }

    @Test
    fun `removing or reordering an earlier alarm does not re-key the others`() {
        val a = "ACTION:DISPLAY|DESCRIPTION:Reminder|TRIGGER:-PT15M"
        val b = "ACTION:DISPLAY|DESCRIPTION:Reminder|TRIGGER:-PT30M"
        val c = "ACTION:EMAIL|SUMMARY:Mail|TRIGGER:-P1D"
        val full = keysOf(alarmComponent(a, b, c))
        val withoutFirst = keysOf(alarmComponent(b, c))
        assertEquals(full.drop(1), withoutFirst)
        val reordered = keysOf(alarmComponent(c, a, b))
        assertEquals(setOf(full[0], full[1], full[2]), reordered.toSet())
        // Of two equal alarms the first keeps its key when the second goes.
        val twin = keysOf(alarmComponent(a, a))
        assertEquals(twin.first(), keysOf(alarmComponent(a)).single())
    }

    @Test
    fun `acknowledgement markers and parameter order do not change the key`() {
        val plain = keysOf(alarmComponent("ACTION:DISPLAY|TRIGGER;RELATED=START;X-A=1:-PT15M"))
        val marked = keysOf(alarmComponent("ACTION:DISPLAY|TRIGGER;X-A=1;RELATED=START:-PT15M|ACKNOWLEDGED:20261215T070000Z|X-MOZ-LASTACK:20261215T070000Z|X-MOZ-SNOOZE-TIME:20261215T071500Z"))
        assertEquals(plain, marked)
    }

    @Test
    fun `7 an acknowledged alarm is dismissed for every trigger up to the acknowledged time`() {
        val event = alarmComponent("ACTION:DISPLAY|TRIGGER:-PT15M|ACKNOWLEDGED:20261215T074500Z")
        val info = AlarmCodec.read(event, false, berlin).single()
        assertEquals(Instant.parse("2026-12-15T07:45:00Z"), info.acknowledgedAt)
        assertTrue(info.isAcknowledged(Instant.parse("2026-12-15T07:45:00Z")))
        assertTrue(info.isAcknowledged(Instant.parse("2026-12-14T07:45:00Z")))
        assertFalse(info.isAcknowledged(Instant.parse("2026-12-15T07:45:01Z")))
        assertNull(AlarmCodec.read(alarmComponent("ACTION:DISPLAY|TRIGGER:-PT15M"), false, berlin).single().acknowledgedAt)
    }

    @Test
    fun `7 an Apple default alarm with ACTION NONE never fires`() {
        val info = AlarmCodec.read(alarmComponent("ACTION:NONE|TRIGGER;VALUE=DATE-TIME:19760401T005545Z|X-APPLE-DEFAULT-ALARM:TRUE"), false, berlin).single()
        assertFalse(info.firesReminder)
        assertEquals(ReminderSpec.Kept(info.key, visible = false), info.spec)
    }

    @Test
    fun `6 an absolute trigger with a Windows or VTIMEZONE zone is resolved like every other TZID`() {
        val text = Cal.calendar(
            Cal.vevent("DTSTART:20261215T080000Z", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER;VALUE=DATE-TIME;TZID=W. Europe Standard Time:20261214T170000", "END:VALARM"),
        )
        val parsed = reader.parse(IcsParser.parse(text), Cal.newYork)!!
        assertEquals(listOf(ReminderSpec.Absolute(Instant.parse("2026-12-14T16:00:00Z"))), parsed.alarms.map { it.spec })
    }

    // ---- minor 2, 4, 10: content equality, override-only objects, invitation lines ----

    @Test
    fun `2 two reads of the same occurrence are equal`() {
        val text = Cal.calendar(Cal.vevent("DTSTART:20261215T080000Z", "DTEND:20261215T090000Z", "SUMMARY:S", "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT15M", "END:VALARM"))
        fun read(): EventContent {
            val parsed = reader.parse(IcsParser.parse(text), berlin)!!
            return reader.readOccurrence(parsed, "", berlin, emptyList())!!
        }
        assertEquals(read(), read())
        assertEquals(read().hashCode(), read().hashCode())
    }

    @Test
    fun `4 several instances of a series without master are all shown`() {
        val text = Cal.calendar(
            Cal.vevent("RECURRENCE-ID:20261013T100000Z", "DTSTART:20261013T110000Z", "DTEND:20261013T120000Z", "SUMMARY:First"),
            Cal.vevent("RECURRENCE-ID:20261020T100000Z", "DTSTART:20261020T110000Z", "DTEND:20261020T120000Z", "SUMMARY:Second"),
            Cal.vevent("RECURRENCE-ID:20261027T100000Z", "DTSTART:20261027T110000Z", "DTEND:20261027T120000Z", "SUMMARY:Third", "STATUS:CANCELLED"),
        )
        val parsed = reader.parse(IcsParser.parse(text), berlin)!!
        assertTrue(parsed.isStandaloneOverride)
        assertEquals(setOf("20261013T100000Z", "20261020T100000Z", "20261027T100000Z"), parsed.standalones.keys)
        val occurrences = reader.occurrences(parsed, Cal.wide, berlin).occurrences
        assertEquals(listOf("20261013T100000Z", "20261020T100000Z"), occurrences.map { it.recurrenceKey }, "the cancelled one is not shown")
        assertEquals("Second", reader.readOccurrence(parsed, "20261020T100000Z", berlin, emptyList())!!.title)
        assertNull(reader.occurrence(parsed, "", berlin))
        assertTrue(parsed.otherEvents.isEmpty())
    }

    @Test
    fun `10 an override with only ATTENDEE lines takes the organizer from the master`() {
        val text = Cal.calendar(
            Cal.vevent("DTSTART:20261012T180000Z", "RRULE:FREQ=DAILY;COUNT=3", "ORGANIZER:mailto:boss@example.org", "ATTENDEE:mailto:me@example.org"),
            Cal.vevent("RECURRENCE-ID:20261013T180000Z", "DTSTART:20261013T190000Z", "ATTENDEE:mailto:me@example.org"),
        )
        val parsed = reader.parse(IcsParser.parse(text), berlin)!!
        assertTrue(reader.readOccurrence(parsed, "20261013T180000Z", berlin, listOf("me@example.org"))!!.isInvitation)
        assertFalse(reader.readOccurrence(parsed, "20261013T180000Z", berlin, listOf("boss@example.org"))!!.isInvitation)
    }

    @Test
    fun `12 an end before the start reads as no length, an all-day end before the start as one day`() {
        val timed = reader.parse(IcsParser.parse(Cal.calendar(Cal.vevent("DTSTART:20261215T100000Z", "DTEND:20261215T090000Z"))), berlin)!!
        val time = reader.occurrence(timed, "", berlin)!!.time as EventTime.Timed
        assertEquals(time.start, time.end)
        val allDay = reader.parse(IcsParser.parse(Cal.calendar(Cal.vevent("DTSTART;VALUE=DATE:20261215", "DTEND;VALUE=DATE:20261214"))), berlin)!!
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 12, 15), LocalDate.of(2026, 12, 15)), reader.occurrence(allDay, "", berlin)!!.time)
    }

    // ---- minor 9: builder checks ----

    @Test
    fun `9 reminders must fit the kind of the event and a blank title is no title`() {
        val builder = NewEventBuilder("0.1.0") { "uid-1" }
        val timed = EventTime.Timed(Instant.parse("2026-12-09T13:00:00Z"), Instant.parse("2026-12-09T14:00:00Z"), null)
        val allDay = EventTime.AllDay(LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 9))
        assertEquals(NewEventBuilder.Problem.REMINDER_DOES_NOT_FIT_EVENT, builder.check(fields(allDay, reminders = listOf(ReminderSpec.BeforeStart(15))), berlin))
        assertEquals(NewEventBuilder.Problem.REMINDER_DOES_NOT_FIT_EVENT, builder.check(fields(timed, reminders = listOf(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)))), berlin))
        assertNull(builder.check(fields(allDay, reminders = listOf(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)), ReminderSpec.Absolute(Instant.parse("2026-12-08T09:00:00Z")))), berlin))
        assertEquals(NewEventBuilder.Problem.END_BEFORE_START, builder.check(fields(EventTime.Timed(timed.end, timed.start, null)), berlin))
        assertNull(builder.build(fields(timed, title = "   "), now, berlin).document.events.single().property("SUMMARY"))
        assertNotEquals(null, builder.build(fields(timed, title = " x "), now, berlin).document.events.single().property("SUMMARY"))
    }
}
