package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TE-01 to TE-03, TE-07, TE-12 to TE-16, ER-01, ER-02, GE-02, GE-08, GE-15: new events and the forms. */
class EventServiceCreateTest {

    @Test
    fun `a new event is written in the device zone with a time zone definition and queued as a PUT`() = runTest {
        withEvents { e ->
            val fields = e.fields(title = "Lunch", reminders = listOf(ReminderSpec.BeforeStart(15)), location = "Cafe", description = "Bring notes")
            val result = e.service.createEvent(fields)

            assertTrue(result.isSavedWithoutToken())
            val id = e.allObjects().single()
            val text = e.text(id)
            assertContains(text, "SUMMARY:Lunch")
            assertContains(text, "DTSTART;TZID=Europe/Berlin:20260310T090000")
            assertContains(text, "BEGIN:VTIMEZONE")
            assertContains(text, "LOCATION:Cafe")
            assertContains(text, "TRIGGER:-PT15M")
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertEquals("/cal/work/new-uid-1.ics", e.store.database.calendarObjectQueries.selectObjectById(id.value).executeAsOne().href)
            assertEquals(ObjectState.PENDING, e.obj(id)!!.state)
            assertEquals(listOf(""), e.visibleKeys(id))
        }
    }

    @Test
    fun `creating tells the reminders and requests a sync and remembers the calendar`() = runTest {
        withEvents { e ->
            val other = e.calendar("private")
            e.service.createEvent(e.fields(calendarId = other))

            assertEquals(e.allObjects(), e.reminders.changedObjects.flatten())
            assertEquals(listOf(SyncTrigger.LOCAL_CHANGE), e.syncRequests)
            assertEquals("/cal/private/", e.store.lastUsedCalendarHref())
            assertEquals(other, e.chooser.choose())
        }
    }

    @Test
    fun `an event in a read-only calendar is refused and nothing is written`() = runTest {
        withEvents { e ->
            val readOnly = e.readOnlyCalendar("shared")
            val result = e.service.createEvent(e.fields(calendarId = readOnly))

            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), result)
            assertTrue(e.allObjects().isEmpty())
            assertTrue(e.queue().isEmpty())
            assertTrue(e.syncRequests.isEmpty())
            assertTrue(e.reminders.changedObjects.isEmpty())
        }
    }

    @Test
    fun `a calendar that only holds tasks is not a target for events`() = runTest {
        withEvents { e ->
            val tasks = e.calendar("tasks", components = "VTODO")
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.createEvent(e.fields(calendarId = tasks)))
        }
    }

    @Test
    fun `an unknown calendar and an end before the start are refused`() = runTest {
        withEvents { e ->
            assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), e.service.createEvent(e.fields(calendarId = de.lulurobb.nckalender.model.CalendarId(999))))
            val backwards = EventTime.Timed(berlinInstant("2026-03-10T10:00"), berlinInstant("2026-03-10T09:00"), "Europe/Berlin")
            assertEquals(ChangeResult.Rejected(ChangeRejection.END_BEFORE_START), e.service.createEvent(e.fields(time = backwards)))
            assertTrue(e.allObjects().isEmpty())
        }
    }

    @Test
    fun `a recurrence that cannot be written is refused`() = runTest {
        withEvents { e ->
            // Weekly on an empty set of days is the weekday of the start, but an interval of zero is not a rule.
            val spec = RecurrenceSpec(Frequency.WEEKLY, interval = 0)
            val result = e.service.createEvent(e.fields(recurrence = RecurrenceChoice.Set(spec)))
            assertEquals(ChangeResult.Rejected(ChangeRejection.SCOPE_NOT_ALLOWED), result)
            assertTrue(e.allObjects().isEmpty())
        }
    }

    @Test
    fun `a new all-day event with a recurrence is stored as a series`() = runTest {
        withEvents { e ->
            val time = EventTime.AllDay(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 10))
            val spec = RecurrenceSpec(Frequency.WEEKLY, interval = 2)
            e.service.createEvent(e.fields(time = time, recurrence = RecurrenceChoice.Set(spec), reminders = listOf(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)))))

            val text = e.text(e.allObjects().single())
            assertContains(text, "DTSTART;VALUE=DATE:20260310")
            assertContains(text, "RRULE:FREQ=WEEKLY;INTERVAL=2")
            assertContains(text, "TRIGGER:-PT6H")
        }
    }

    @Test
    fun `createEvent writes exactly the reminders it gets and adds no default reminder`() = runTest {
        withEvents { e ->
            e.service.createEvent(e.fields(reminders = emptyList()))
            assertFalse("VALARM" in e.text(e.allObjects().single()))
        }
    }

    @Test
    fun `a reminder of the wrong kind for the event is converted to the nearest one`() = runTest {
        withEvents { e ->
            // "1 day before at 18:00" on a timed event: one day before; "1 day before" on an all-day event: the day before at 9:00.
            e.service.createEvent(e.fields(reminders = listOf(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)))))
            val allDay = EventTime.AllDay(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 10))
            e.service.createEvent(e.fields(time = allDay, reminders = listOf(ReminderSpec.BeforeStart(1440), ReminderSpec.BeforeStart(15))))

            val (timed, wholeDay) = e.allObjects().map { e.text(it) }
            assertContains(timed, "TRIGGER:-P1D")
            assertContains(wholeDay, "TRIGGER:-PT15H")
            assertContains(wholeDay, "TRIGGER:PT9H")
        }
    }

    @Test
    fun `an event cannot be created in a hidden calendar`() = runTest {
        withEvents { e ->
            val hidden = e.calendar("hidden")
            e.hide(hidden)

            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.createEvent(e.fields(calendarId = hidden)))
            assertTrue(e.allObjects().isEmpty())
        }
    }

    @Test
    fun `a failing reminder hook or sync request does not turn a saved event into a failure`() = runTest {
        withEvents { e ->
            e.failHooks = true

            val result = e.service.createEvent(e.fields())

            assertTrue(result.isSavedWithoutToken())
            assertEquals(1, e.allObjects().size)
            assertEquals(1, e.queue().size)
        }
    }

    // ---- forms ----

    @Test
    fun `the form for a new timed event has the default reminder, the default duration and the preselected calendar`() = runTest {
        withEvents { e ->
            val fields = e.service.newEventFields(null, null, allDay = false)

            // The clock is 10:00 UTC = 11:00 in Berlin: the next full hour is 12:00.
            assertEquals(EventTime.Timed(berlinInstant("2026-01-15T12:00"), berlinInstant("2026-01-15T13:00"), "Europe/Berlin"), fields.time)
            assertEquals(listOf(ReminderSpec.BeforeStart(15)), fields.reminders)
            assertEquals(e.work, fields.calendarId)
            assertEquals(RecurrenceChoice.None, fields.recurrence)
            assertEquals("", fields.title)
        }
    }

    @Test
    fun `the form takes the start and end it is given and the default duration for a missing end`() = runTest {
        withEvents { e ->
            e.settings.setDefaultDurationMinutes(90)
            val withEnd = e.service.newEventFields(LocalDateTime.parse("2026-03-10T14:15"), LocalDateTime.parse("2026-03-10T15:00"), false)
            assertEquals(EventTime.Timed(berlinInstant("2026-03-10T14:15"), berlinInstant("2026-03-10T15:00"), "Europe/Berlin"), withEnd.time)
            val withoutEnd = e.service.newEventFields(LocalDateTime.parse("2026-03-10T14:15"), null, false)
            assertEquals(EventTime.Timed(berlinInstant("2026-03-10T14:15"), berlinInstant("2026-03-10T15:45"), "Europe/Berlin"), withoutEnd.time)
        }
    }

    @Test
    fun `the form for a new all-day event has today or the given days and the all-day default reminder`() = runTest {
        withEvents { e ->
            val today = e.service.newEventFields(null, null, allDay = true)
            assertEquals(EventTime.AllDay(LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 15)), today.time)
            assertEquals(listOf(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0))), today.reminders)

            val span = e.service.newEventFields(LocalDateTime.parse("2026-03-10T00:00"), LocalDateTime.parse("2026-03-12T00:00"), allDay = true)
            assertEquals(EventTime.AllDay(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 12)), span.time)
        }
    }

    @Test
    fun `the default reminders follow the settings and can be none`() = runTest {
        withEvents { e ->
            e.settings.setDefaultTimedReminder(DefaultTimedReminder.HOUR_1)
            e.settings.setDefaultAllDayReminder(DefaultAllDayReminder.SAME_DAY_9)
            assertEquals(listOf(ReminderSpec.BeforeStart(60)), e.service.defaultReminders(allDay = false))
            assertEquals(listOf(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0))), e.service.defaultReminders(allDay = true))
            e.settings.setDefaultTimedReminder(DefaultTimedReminder.NONE)
            e.settings.setDefaultAllDayReminder(DefaultAllDayReminder.NONE)
            assertTrue(e.service.newEventFields(null, null, false).reminders.isEmpty())
            assertTrue(e.service.newEventFields(null, null, true).reminders.isEmpty())
        }
    }

    @Test
    fun `the form of a saved new event round trips with the default reminder in the text`() = runTest {
        withEvents { e ->
            val form = e.service.newEventFields(LocalDateTime.parse("2026-03-10T14:00"), null, false).copy(title = "Dentist")
            e.service.createEvent(form)

            val id = e.allObjects().single()
            assertContains(e.text(id), "TRIGGER:-PT15M")
            assertEquals(listOf(ReminderSpec.BeforeStart(15)), e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL)!!.reminders)
        }
    }

    @Test
    fun `without a calendar that takes events the form has no preselection`() = runTest {
        withEvents { e ->
            e.store.removeCalendar(e.work)
            assertEquals(EventService.NO_CALENDAR, e.service.newEventFields(null, null, false).calendarId)
        }
    }

    @Test
    fun `the form for add to calendar from another app carries the extras and the default reminder`() = runTest {
        withEvents { e ->
            val extras = mapOf<String, Any?>(
                "title" to "Flight",
                "eventLocation" to "Airport",
                "description" to "Gate 4",
                "beginTime" to berlinInstant("2026-03-10T14:00").toEpochMilli(),
                "rrule" to "FREQ=WEEKLY;COUNT=3",
            )
            val request = de.lulurobb.nckalender.core.intent.InsertIntentMapper.map(extras, BERLIN, e.clock.now())

            val fields = e.service.fieldsForInsert(request)

            assertEquals("Flight", fields.title)
            assertEquals("Airport", fields.location)
            assertEquals("Gate 4", fields.description)
            // No end in the intent: start plus the default duration (ES-04, 60 minutes).
            assertEquals(EventTime.Timed(berlinInstant("2026-03-10T14:00"), berlinInstant("2026-03-10T15:00"), "Europe/Berlin"), fields.time)
            assertEquals(listOf(ReminderSpec.BeforeStart(15)), fields.reminders)
            assertEquals(RecurrenceChoice.Set(RecurrenceSpec(Frequency.WEEKLY, end = de.lulurobb.nckalender.model.event.RecurrenceEnd.Count(3))), fields.recurrence)
            assertEquals(e.work, fields.calendarId)

            e.service.createEvent(fields)
            val text = e.text(e.allObjects().single())
            assertContains(text, "RRULE:FREQ=WEEKLY;COUNT=3")
            assertContains(text, "TRIGGER:-PT15M")
        }
    }

    @Test
    fun `the form for add to calendar without a start starts at the next full hour`() = runTest {
        withEvents { e ->
            val request = de.lulurobb.nckalender.core.intent.InsertIntentMapper.map(mapOf("title" to "Idea"), BERLIN, e.clock.now())

            val fields = e.service.fieldsForInsert(request)

            assertEquals(EventTime.Timed(berlinInstant("2026-01-15T12:00"), berlinInstant("2026-01-15T13:00"), "Europe/Berlin"), fields.time)
            assertEquals("Idea", fields.title)
        }
    }

    // ---- default reminder only for new events ----

    @Test
    fun `changing, moving and editing never add the default reminder`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val ref = e.ref(id)
            val form = e.service.fieldsForEdit(ref, SeriesScope.ALL)!!
            assertTrue(form.reminders.isEmpty())

            e.service.updateEvent(ref, SeriesScope.ALL, form.copy(title = "Changed"))
            e.service.moveEvent(ref, SeriesScope.ALL, e.berlin("2026-02-10T12:00", "2026-02-10T13:00"))

            assertFalse("VALARM" in e.text(id))
        }
    }

}

/** TE-13, TE-14, TE-12, WH-05: changing an event and the rights of the user. */
class EventServiceChangeTest {

    @Test
    fun `changing a title writes the smallest change and queues one PUT`() = runTest {
        withEvents { e ->
            val original = singleIcs("single-1", "X-KEEP:untouched")
            val id = e.server(original)
            val ref = e.ref(id)
            val form = e.service.fieldsForEdit(ref, SeriesScope.ALL)!!

            val result = e.service.updateEvent(ref, SeriesScope.ALL, form.copy(title = "Renamed"))

            assertNotNull((result as ChangeResult.Saved).undo)
            val text = e.text(id)
            assertContains(text, "SUMMARY:Renamed")
            // Every line that was not touched is byte equal.
            for (line in original.lines().filter { it.isNotEmpty() && !it.startsWith("SUMMARY") && !it.startsWith("DTSTAMP") }) assertContains(text, line)
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertEquals(ObjectState.PENDING, e.obj(id)!!.state)
            assertEquals("\"etag-1\"", e.store.database.calendarObjectQueries.selectObjectById(id.value).executeAsOne().etag)
            assertEquals(listOf(id), e.reminders.changedObjects.flatten())
            assertEquals(listOf(SyncTrigger.LOCAL_CHANGE), e.syncRequests)
        }
    }

    @Test
    fun `equal content writes nothing, queues nothing and gives no undo token`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("single-1", ALARM_15, "X-KEEP:1"))
            val ref = e.ref(id)
            val before = e.text(id)
            val form = e.service.fieldsForEdit(ref, SeriesScope.ALL)!!

            val result = e.service.updateEvent(ref, SeriesScope.ALL, form)

            assertTrue(result.isSavedWithoutToken())
            assertEquals(before, e.text(id))
            assertTrue(e.queue().isEmpty())
            assertEquals(ObjectState.CLEAN, e.obj(id)!!.state)
            assertEquals(0L, e.obj(id)!!.localVersion)
            assertTrue(e.syncRequests.isEmpty())
            assertTrue(e.reminders.changedObjects.isEmpty())
        }
    }

    @Test
    fun `an ordinary edit keeps the place of the queue row`() = runTest {
        withEvents { e ->
            val a = e.server(singleIcs("a"))
            val b = e.server(singleIcs("b"))
            e.service.updateEvent(e.ref(a), SeriesScope.ALL, e.service.fieldsForEdit(e.ref(a), SeriesScope.ALL)!!.copy(title = "A1"))
            e.service.updateEvent(e.ref(b), SeriesScope.ALL, e.service.fieldsForEdit(e.ref(b), SeriesScope.ALL)!!.copy(title = "B1"))
            e.service.updateEvent(e.ref(a), SeriesScope.ALL, e.service.fieldsForEdit(e.ref(a), SeriesScope.ALL)!!.copy(title = "A2"))

            assertEquals(listOf(a to QueueOp.PUT, b to QueueOp.PUT), e.queue())
        }
    }

    @Test
    fun `a change in a read-only calendar is refused`() = runTest {
        withEvents { e ->
            val readOnly = e.readOnlyCalendar("shared")
            val id = e.server(singleIcs(), readOnly)
            val before = e.text(id)

            val result = e.service.updateEvent(e.ref(id), SeriesScope.ALL, e.fields(calendarId = readOnly, title = "X"))
            val moved = e.service.moveEvent(e.ref(id), SeriesScope.ALL, e.berlin("2026-02-10T12:00", "2026-02-10T13:00"))

            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), result)
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), moved)
            assertEquals(before, e.text(id))
            assertTrue(e.queue().isEmpty())
            assertNull(e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL))
        }
    }

    @Test
    fun `an invitation from another organizer is read-only`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("inv-1", "ORGANIZER:mailto:boss@example.org", "ATTENDEE:$ME"))
            val ref = e.ref(id)
            val before = e.text(id)

            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.updateEvent(ref, SeriesScope.ALL, e.fields(title = "X")))
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.moveEvent(ref, SeriesScope.ALL, e.berlin("2026-02-10T12:00", "2026-02-10T13:00")))
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.deleteEvent(ref, SeriesScope.ALL))
            assertNull(e.service.fieldsForEdit(ref, SeriesScope.ALL))
            assertTrue(e.service.allowedScopes(ref, dayShift = false).isEmpty())
            assertEquals(before, e.text(id))
            assertTrue(e.queue().isEmpty())
            assertFalse(e.obj(id)!!.deleted)
        }
    }

    @Test
    fun `an event the user organizes is editable even with attendees`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("own-1", "ORGANIZER:$ME", "ATTENDEE:mailto:guest@example.org"))
            val form = e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL)!!

            assertTrue(e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(title = "Mine")) is ChangeResult.Saved)
            assertContains(e.text(id), "ATTENDEE:mailto:guest@example.org")
        }
    }

    @Test
    fun `unknown and deleted objects are not found`() = runTest {
        withEvents { e ->
            assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), e.service.updateEvent(e.ref(de.lulurobb.nckalender.model.ObjectId(42)), SeriesScope.ALL, e.fields()))
            val id = e.server(singleIcs())
            e.service.deleteEvent(e.ref(id), SeriesScope.ALL)
            assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), e.service.updateEvent(e.ref(id), SeriesScope.ALL, e.fields()))
            assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), e.service.deleteEvent(e.ref(id), SeriesScope.ALL))
            val unknownKey = e.server(seriesIcs("s1"))
            assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), e.service.deleteEvent(e.ref(unknownKey, "20990101T100000"), SeriesScope.THIS))
        }
    }

    @Test
    fun `an end before the start is refused`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val form = e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL)!!
            val backwards = EventTime.Timed(berlinInstant("2026-02-10T12:00"), berlinInstant("2026-02-10T11:00"), "Europe/Berlin")

            assertEquals(ChangeResult.Rejected(ChangeRejection.END_BEFORE_START), e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(time = backwards)))
            assertEquals(ChangeResult.Rejected(ChangeRejection.END_BEFORE_START), e.service.moveEvent(e.ref(id), SeriesScope.ALL, backwards))
            assertTrue(e.queue().isEmpty())
        }
    }

    @Test
    fun `the form shows the reminders the form does not show and a change keeps them`() = runTest {
        withEvents { e ->
            val email = "BEGIN:VALARM\r\nACTION:EMAIL\r\nSUMMARY:Mail\r\nTRIGGER:-PT1H\r\nEND:VALARM"
            val id = e.server(singleIcs("single-1", ALARM_15, email))
            val form = e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL)!!

            assertEquals(2, form.reminders.size)
            assertTrue(form.reminders.any { it is ReminderSpec.Kept && !it.visible })
            e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(title = "Still has both"))
            assertContains(e.text(id), "ACTION:EMAIL")
            assertContains(e.text(id), "TRIGGER:-PT15M")
        }
    }

    @Test
    fun `a reminder is added and removed through the form`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("single-1", ALARM_15))
            val form = e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL)!!

            e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(reminders = listOf(ReminderSpec.BeforeStart(60))))

            assertFalse("TRIGGER:-PT15M" in e.text(id))
            assertContains(e.text(id), "TRIGGER:-PT1H")
        }
    }

    // ---- zone ----

    @Test
    fun `a moved event keeps the zone that is stored and the lines it does not touch`() = runTest {
        withEvents { e ->
            val original = eventIcs("ny-1", "SUMMARY:Call", "DTSTART;TZID=America/New_York:20260310T090000", "DTEND;TZID=America/New_York:20260310T100000", "X-KEEP:1")
            val id = e.server(original)

            // 15:00 Berlin = 14:00 UTC = 10:00 in New York.
            val result = e.service.moveEvent(e.ref(id), SeriesScope.ALL, e.berlin("2026-03-10T15:00", "2026-03-10T16:00"))

            assertTrue(result is ChangeResult.Saved)
            val text = e.text(id)
            assertContains(text, "DTSTART;TZID=America/New_York:20260310T100000")
            assertContains(text, "DTEND;TZID=America/New_York:20260310T110000")
            assertFalse("Europe/Berlin" in text)
            assertContains(text, "X-KEEP:1")
            assertContains(text, "SUMMARY:Call")
        }
    }

    @Test
    fun `a title change on an event in another zone does not touch its times`() = runTest {
        withEvents { e ->
            val original = eventIcs("ny-1", "SUMMARY:Call", "DTSTART;TZID=America/New_York:20260310T090000", "DTEND;TZID=America/New_York:20260310T100000")
            val id = e.server(original)
            val form = e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL)!!
            assertEquals("America/New_York", (form.time as EventTime.Timed).zoneId)

            e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(title = "Call 2"))

            assertContains(e.text(id), "DTSTART;TZID=America/New_York:20260310T090000")
            assertContains(e.text(id), "DTEND;TZID=America/New_York:20260310T100000")
        }
    }

    // ---- scopes of a series ----

    @Test
    fun `THIS creates an override and leaves the series alone`() = runTest {
        withEvents { e ->
            val id = e.server(seriesIcs())
            val ref = e.ref(id, SECOND)
            val form = e.service.fieldsForEdit(ref, SeriesScope.THIS)!!

            val result = e.service.updateEvent(ref, SeriesScope.THIS, form.copy(title = "Special"))

            assertTrue(result is ChangeResult.Saved)
            val text = e.text(id)
            assertContains(text, "RECURRENCE-ID;TZID=Europe/Berlin:20260112T100000")
            assertContains(text, "SUMMARY:Special")
            assertContains(text, "SUMMARY:Weekly")
            assertContains(text, "RRULE:FREQ=WEEKLY;COUNT=6")
            assertEquals(1, e.allObjects().size)
            assertEquals(6, e.visibleKeys(id).size)
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            val titles = e.store.occurrences(java.time.Instant.parse("2026-01-01T00:00:00Z"), java.time.Instant.parse("2026-03-01T00:00:00Z")).associate { it.ref.recurrenceKey to it.title }
            assertEquals("Special", titles[SECOND])
            assertEquals("Weekly", titles[FIRST])
        }
    }

    @Test
    fun `ALL changes the series`() = runTest {
        withEvents { e ->
            val id = e.server(seriesIcs())
            val ref = e.ref(id, SECOND)
            val form = e.service.fieldsForEdit(ref, SeriesScope.ALL)!!

            e.service.updateEvent(ref, SeriesScope.ALL, form.copy(title = "Renamed"))

            val text = e.text(id)
            assertContains(text, "SUMMARY:Renamed")
            assertFalse("RECURRENCE-ID" in text)
            assertEquals(1, e.allObjects().size)
        }
    }

    @Test
    fun `ALL with a moved time shifts the whole series`() = runTest {
        withEvents { e ->
            val id = e.server(seriesIcs())

            e.service.moveEvent(e.ref(id, SECOND), SeriesScope.ALL, e.berlin("2026-01-12T11:00", "2026-01-12T12:00"))

            assertContains(e.text(id), "DTSTART;TZID=Europe/Berlin:20260105T110000")
            assertContains(e.text(id), "DTEND;TZID=Europe/Berlin:20260105T120000")
        }
    }

    @Test
    fun `THIS_AND_FOLLOWING splits the series and queues the new series before the old one`() = runTest {
        withEvents { e ->
            // The old series was never sent and has the first queue row, another new event follows it: only moving the old
            // row to the end puts the new series first.
            val old = e.local(seriesIcs())
            val other = e.local(singleIcs("other"))
            val ref = e.ref(old, SECOND)
            val form = e.service.fieldsForEdit(ref, SeriesScope.THIS_AND_FOLLOWING)!!

            val result = e.service.updateEvent(ref, SeriesScope.THIS_AND_FOLLOWING, form.copy(title = "From now on"))

            assertTrue(result is ChangeResult.Saved)
            val created = e.allObjects().single { it != old && it != other }
            assertEquals(listOf(other, created, old), e.queue().map { it.first })
            assertTrue(e.queue().all { it.second == QueueOp.PUT })
            assertContains(e.text(created), "UID:split-uid-1")
            assertContains(e.text(created), "SUMMARY:From now on")
            assertContains(e.text(created), "DTSTART;TZID=Europe/Berlin:20260112T100000")
            assertContains(e.text(created), "RELATED-TO;RELTYPE=SIBLING:series-1")
            assertContains(e.text(old), "UNTIL=")
            assertEquals("/cal/work/split-uid-1.ics", e.store.database.calendarObjectQueries.selectObjectById(created.value).executeAsOne().href)
            assertEquals(listOf(created, old).sortedBy { it.value }, e.reminders.changedObjects.flatten().sortedBy { it.value })
        }
    }

    @Test
    fun `THIS_AND_FOLLOWING on the first occurrence acts like all`() = runTest {
        withEvents { e ->
            val id = e.server(seriesIcs())
            val ref = e.ref(id, FIRST)
            val form = e.service.fieldsForEdit(ref, SeriesScope.THIS_AND_FOLLOWING)!!

            e.service.updateEvent(ref, SeriesScope.THIS_AND_FOLLOWING, form.copy(title = "Renamed"))

            assertEquals(1, e.allObjects().size)
            assertContains(e.text(id), "SUMMARY:Renamed")
        }
    }

    @Test
    fun `allowedScopes offers one scope for a single event and all three for a series`() = runTest {
        withEvents { e ->
            val single = e.server(singleIcs())
            val series = e.server(seriesIcs())
            assertEquals(setOf(SeriesScope.ALL), e.service.allowedScopes(e.ref(single), dayShift = false))
            assertEquals(SeriesScope.entries.toSet(), e.service.allowedScopes(e.ref(series, SECOND), dayShift = false))
            assertEquals(SeriesScope.entries.toSet(), e.service.allowedScopes(e.ref(series, SECOND), dayShift = true))
        }
    }

    @Test
    fun `allowedScopes does not offer a day shift of a rule the form cannot show`() = runTest {
        withEvents { e ->
            val custom = e.server(seriesIcs("custom-1", "FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=1;COUNT=6"))
            val ref = e.ref(custom, "20260105T100000")

            assertEquals(setOf(SeriesScope.THIS), e.service.allowedScopes(ref, dayShift = true))
            assertEquals(SeriesScope.entries.toSet(), e.service.allowedScopes(ref, dayShift = false))
            assertEquals(SeriesScope.entries.toSet(), e.service.allowedScopes(ref, dayShift = true, recurrenceUnchanged = false))
        }
    }

    @Test
    fun `allowedScopes is empty for an unknown occurrence and a calendar that allows nothing`() = runTest {
        withEvents { e ->
            val series = e.server(seriesIcs())
            val readOnly = e.server(singleIcs("ro-1"), e.readOnlyCalendar("shared"))
            assertTrue(e.service.allowedScopes(e.ref(series, "20990101T100000"), dayShift = false).isEmpty())
            assertTrue(e.service.allowedScopes(e.ref(readOnly), dayShift = false).isEmpty())
            assertTrue(e.service.allowedScopes(e.ref(de.lulurobb.nckalender.model.ObjectId(77)), dayShift = false).isEmpty())
        }
    }

    // ---- change of the calendar ----

    @Test
    fun `a calendar change creates the object in the new calendar and deletes the old one, new first`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            val old = e.server(singleIcs("single-1", "X-KEEP:1"))
            val form = e.service.fieldsForEdit(e.ref(old), SeriesScope.ALL)!!

            val result = e.service.updateEvent(e.ref(old), SeriesScope.ALL, form.copy(calendarId = target, title = "Moved"))

            assertTrue(result is ChangeResult.Saved)
            val created = e.allObjects().single { it != old }
            val row = e.store.database.calendarObjectQueries.selectObjectById(created.value).executeAsOne()
            assertEquals(target.value, row.calendar_id)
            assertEquals("single-1", row.uid)
            assertEquals("/cal/private/moved-1.ics", row.href)
            assertContains(e.text(created), "SUMMARY:Moved")
            assertContains(e.text(created), "X-KEEP:1")
            assertEquals(listOf(created to QueueOp.PUT, old to QueueOp.DELETE), e.queue())
            assertTrue(e.obj(old)!!.deleted)
            assertEquals(emptyList(), e.visibleKeys(old))
            assertEquals(listOf(""), e.visibleKeys(created))
        }
    }

    @Test
    fun `moving an object that was never sent leaves only the new object`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            val old = e.local(singleIcs())
            val form = e.service.fieldsForEdit(e.ref(old), SeriesScope.ALL)!!

            e.service.updateEvent(e.ref(old), SeriesScope.ALL, form.copy(calendarId = target))

            assertNull(e.obj(old))
            val created = e.allObjects().single()
            assertEquals(listOf(created to QueueOp.PUT), e.queue())
        }
    }

    @Test
    fun `a calendar change of only one occurrence of a series is refused`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            val id = e.server(seriesIcs())
            val form = e.service.fieldsForEdit(e.ref(id, SECOND), SeriesScope.THIS)!!

            val result = e.service.updateEvent(e.ref(id, SECOND), SeriesScope.THIS, form.copy(calendarId = target))

            assertEquals(ChangeResult.Rejected(ChangeRejection.SCOPE_NOT_ALLOWED), result)
            assertEquals(1, e.allObjects().size)
            assertTrue(e.queue().isEmpty())
        }
    }

    @Test
    fun `a calendar change of the whole series moves the object with its exceptions`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            val id = e.server(seriesIcs())
            val form = e.service.fieldsForEdit(e.ref(id, SECOND), SeriesScope.ALL)!!

            e.service.updateEvent(e.ref(id, SECOND), SeriesScope.ALL, form.copy(calendarId = target))

            val created = e.allObjects().single { it != id }
            assertContains(e.text(created), "RRULE:FREQ=WEEKLY;COUNT=6")
            assertEquals(6, e.visibleKeys(created).size)
            assertEquals(listOf(created to QueueOp.PUT, id to QueueOp.DELETE), e.queue())
        }
    }

    @Test
    fun `a calendar change into a read-only calendar or out of one that does not allow deleting is refused`() = runTest {
        withEvents { e ->
            val readOnly = e.readOnlyCalendar("shared")
            val noDelete = e.calendar("nodelete", canDelete = false)
            val inWork = e.server(singleIcs("a"))
            val inNoDelete = e.server(singleIcs("b"), noDelete)
            val private = e.calendar("private")

            val intoReadOnly = e.service.updateEvent(e.ref(inWork), SeriesScope.ALL, e.service.fieldsForEdit(e.ref(inWork), SeriesScope.ALL)!!.copy(calendarId = readOnly))
            val outOfNoDelete = e.service.updateEvent(e.ref(inNoDelete), SeriesScope.ALL, e.service.fieldsForEdit(e.ref(inNoDelete), SeriesScope.ALL)!!.copy(calendarId = private))

            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), intoReadOnly)
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), outOfNoDelete)
            assertEquals(2, e.allObjects().size)
            assertTrue(e.queue().isEmpty())
        }
    }

    @Test
    fun `a split in a form with another calendar puts the new series there and leaves the old one`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            val old = e.server(seriesIcs())
            val form = e.service.fieldsForEdit(e.ref(old, SECOND), SeriesScope.THIS_AND_FOLLOWING)!!

            e.service.updateEvent(e.ref(old, SECOND), SeriesScope.THIS_AND_FOLLOWING, form.copy(calendarId = target, title = "Elsewhere"))

            val created = e.allObjects().single { it != old }
            assertEquals(target.value, e.store.database.calendarObjectQueries.selectObjectById(created.value).executeAsOne().calendar_id)
            assertEquals(e.work.value, e.store.database.calendarObjectQueries.selectObjectById(old.value).executeAsOne().calendar_id)
            assertEquals(listOf(created, old), e.queue().map { it.first })
            assertFalse(e.obj(old)!!.deleted)
        }
    }
}

/** TE-09, TE-11, WH-05, WH-06: deleting. */
class EventServiceDeleteTest {

    @Test
    fun `deleting a single event leaves a tombstone and a DELETE in the queue`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())

            val result = e.service.deleteEvent(e.ref(id), SeriesScope.ALL)

            assertNotNull((result as ChangeResult.Saved).undo)
            assertTrue(e.obj(id)!!.deleted)
            assertEquals(listOf(id to QueueOp.DELETE), e.queue())
            assertEquals(emptyList(), e.visibleKeys(id))
            assertEquals(listOf(id), e.reminders.changedObjects.flatten())
            assertEquals(listOf(SyncTrigger.LOCAL_CHANGE), e.syncRequests)
        }
    }

    @Test
    fun `deleting an object that was never sent removes it at once`() = runTest {
        withEvents { e ->
            val id = e.local(singleIcs())

            e.service.deleteEvent(e.ref(id), SeriesScope.ALL)

            assertNull(e.obj(id))
            assertTrue(e.queue().isEmpty())
        }
    }

    @Test
    fun `THIS on a series adds an exception and keeps the object`() = runTest {
        withEvents { e ->
            val id = e.server(seriesIcs())

            e.service.deleteEvent(e.ref(id, SECOND), SeriesScope.THIS)

            assertContains(e.text(id), "EXDATE;TZID=Europe/Berlin:20260112T100000")
            assertFalse(e.obj(id)!!.deleted)
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertEquals(5, e.visibleKeys(id).size)
            assertFalse(SECOND in e.visibleKeys(id))
        }
    }

    @Test
    fun `THIS on an overridden occurrence removes the override and adds the exception`() = runTest {
        withEvents { e ->
            val id = e.server(seriesIcs())
            val form = e.service.fieldsForEdit(e.ref(id, SECOND), SeriesScope.THIS)!!
            e.service.updateEvent(e.ref(id, SECOND), SeriesScope.THIS, form.copy(title = "Special"))

            e.service.deleteEvent(e.ref(id, SECOND), SeriesScope.THIS)

            assertFalse("RECURRENCE-ID" in e.text(id))
            assertFalse("Special" in e.text(id))
            assertContains(e.text(id), "EXDATE")
        }
    }

    @Test
    fun `THIS_AND_FOLLOWING ends the series before the occurrence`() = runTest {
        withEvents { e ->
            val id = e.server(seriesIcs())

            e.service.deleteEvent(e.ref(id, SECOND), SeriesScope.THIS_AND_FOLLOWING)

            assertContains(e.text(id), "UNTIL=")
            assertFalse("COUNT=" in e.text(id))
            assertFalse(e.obj(id)!!.deleted)
            assertEquals(listOf(FIRST), e.visibleKeys(id))
        }
    }

    @Test
    fun `THIS_AND_FOLLOWING on the first occurrence and ALL delete the whole object`() = runTest {
        withEvents { e ->
            val first = e.server(seriesIcs("s1"))
            val all = e.server(seriesIcs("s2"))

            e.service.deleteEvent(e.ref(first, FIRST), SeriesScope.THIS_AND_FOLLOWING)
            e.service.deleteEvent(e.ref(all, SECOND), SeriesScope.ALL)

            assertTrue(e.obj(first)!!.deleted)
            assertTrue(e.obj(all)!!.deleted)
            assertEquals(listOf(first to QueueOp.DELETE, all to QueueOp.DELETE), e.queue())
        }
    }

    @Test
    fun `deleting in a read-only calendar is refused`() = runTest {
        withEvents { e ->
            val readOnly = e.readOnlyCalendar("shared")
            val id = e.server(singleIcs(), readOnly)

            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.deleteEvent(e.ref(id), SeriesScope.ALL))
            assertFalse(e.obj(id)!!.deleted)
            assertTrue(e.queue().isEmpty())
            assertTrue(e.syncRequests.isEmpty())
        }
    }

    @Test
    fun `a calendar that allows changing but not deleting refuses a delete`() = runTest {
        withEvents { e ->
            val noDelete = e.calendar("nodelete", canDelete = false)
            val id = e.server(seriesIcs(), noDelete)

            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.deleteEvent(e.ref(id, SECOND), SeriesScope.THIS))
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.deleteEvent(e.ref(id, SECOND), SeriesScope.ALL))
        }
    }

    @Test
    fun `deleting is not a change of the default reminder or anything else`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            e.service.deleteEvent(e.ref(id), SeriesScope.ALL)
            assertFalse("VALARM" in e.text(id))
        }
    }
}
