package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.core.TestEnv
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.occurrence.BERLIN
import de.lulurobb.nckalender.core.occurrence.NEW_YORK
import de.lulurobb.nckalender.core.occurrence.calendarText
import de.lulurobb.nckalender.core.occurrence.OccurrenceMaterializer
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.occurrence.vevent
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.zone.TimeZoneResolver
import de.lulurobb.nckalender.ical.zone.WindowsZoneMapper
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Delivery and scheduling of reminders (ER-03, ER-05, ER-06, ER-12, docs/architektur.md 8.2 to 8.5, 8.9, M3). Time and zone only through the clock. */
class ReminderServiceTest {

    private fun at(text: String): Instant = Instant.parse(text)

    /** An event 11:00 to 12:00 UTC on the day of the test clock with a reminder 15 minutes before: trigger 10:45. */
    private fun meeting(summary: String = "Meeting", alarms: List<String> = listOf(alarm("TRIGGER:-PT15M"))) =
        timed("m", "20260115T110000Z", "20260115T120000Z", *alarms.toTypedArray(), summary = summary)

    private fun uidOf(env: RemEnv, id: ObjectId): String = env.occ.db.calendarObjectQueries.selectObjectById(id.value).executeAsOne().uid

    // ---- delivery ----

    @Test
    fun `ER-03 a reminder is shown at its trigger with the content of the occurrence and recorded as fired`() = withRem { env ->
        val ics = eventText(
            "m", "DTSTART:20260115T110000Z", "DTEND:20260115T120000Z", "SUMMARY:Planning", "LOCATION:Room 4", alarm("TRIGGER:-PT15M"),
        )
        val id = env.sync(ics)
        assertEquals(at("2026-01-15T10:45:00Z"), env.scheduler.current, "the one system alarm is set to the trigger")
        assertTrue(env.notifier.shown.isEmpty())

        val report = env.tick("2026-01-15T10:45:00Z")

        assertEquals(1, report.delivered)
        val shown = env.notifier.shown.single()
        assertEquals(OccurrenceRef(id, ""), shown.ref)
        assertEquals(uidOf(env, id), shown.uid)
        assertEquals("Planning", shown.title)
        assertEquals("Room 4", shown.location)
        assertEquals(at("2026-01-15T10:45:00Z"), shown.triggerAt)
        assertEquals(at("2026-01-15T11:00:00Z"), assertIs<EventTime.Timed>(shown.time).start)
        assertEquals(1L, env.firedCount())
        assertNull(env.scheduler.current, "nothing is left to schedule")
        assertNull(report.nextAlarm)
    }

    @Test
    fun `a reminder is never shown twice`() = withRem { env ->
        env.sync(meeting())
        env.tick("2026-01-15T10:45:00Z")
        env.tick("2026-01-15T10:45:05Z")
        env.service.refreshAndSchedule()
        env.service.allChanged()
        assertEquals(1, env.notifier.shown.size)
    }

    @Test
    fun `8-2 an alarm that fires up to 30 seconds early still delivers, earlier does not`() = withRem { env ->
        env.sync(meeting())
        assertEquals(0, env.tick("2026-01-15T10:44:29Z").delivered)
        assertEquals(1, env.tick("2026-01-15T10:44:31Z").delivered)
    }

    @Test
    fun `ER-03 after each delivery the alarm moves to the next trigger`() = withRem { env ->
        env.sync(meeting())
        env.sync(timed("n", "20260115T113000Z", "20260115T120000Z", alarm("TRIGGER:-PT15M"), summary = "Later"))
        assertEquals(at("2026-01-15T10:45:00Z"), env.scheduler.current)
        env.tick("2026-01-15T10:45:00Z")
        assertEquals(at("2026-01-15T11:15:00Z"), env.scheduler.current)
        env.tick("2026-01-15T11:15:00Z")
        assertNull(env.scheduler.current)
        assertEquals(listOf("Meeting", "Later"), env.notifier.shown.map { it.title })
    }

    @Test
    fun `ER-12 a reminder in a read-only calendar is shown like any other`() = withRem { env ->
        val readOnly = env.occ.addCalendar("shared", canModify = false, canDelete = false, canCreate = false)
        env.sync(meeting(), readOnly)
        assertEquals(1, env.tick("2026-01-15T10:45:00Z").delivered)
    }

    @Test
    fun `WH-01 every occurrence of a series reminds once, with its own reference`() = withRem { env ->
        val series = calendarText(
            vevent("s", "DTSTART:20260116T110000Z", "DTEND:20260116T120000Z", "RRULE:FREQ=WEEKLY", "SUMMARY:Standup", alarm("TRIGGER:-PT15M")),
        )
        val id = env.sync(series)
        assertEquals(at("2026-01-16T10:45:00Z"), env.scheduler.current)
        env.tick("2026-01-16T10:45:00Z")
        assertEquals(at("2026-01-23T10:45:00Z"), env.scheduler.current)
        env.tick("2026-01-23T10:45:00Z")
        assertEquals(listOf("20260116T110000Z", "20260123T110000Z"), env.notifier.shown.map { it.ref.recurrenceKey })
        assertTrue(env.notifier.shown.all { it.ref.objectId == id })
    }

    // ---- missed, too late, over ----

    @Test
    fun `M3 a reminder missed while the device was off is delivered once after the restart, while the event still runs`() = withRem { env ->
        env.sync(meeting())
        val restarted = env.newService()
        env.at("2026-01-15T11:20:00Z")

        val report = restarted.refreshAndSchedule()

        assertEquals(1, report.delivered)
        assertEquals("Meeting", env.notifier.shown.single().title)
        assertNull(env.scheduler.current)
        env.newService().refreshAndSchedule()
        assertEquals(1, env.notifier.shown.size, "a second restart shows nothing again")
    }

    @Test
    fun `M3 a reminder for an event that was created too late is not shown`() = withRem { env ->
        env.create(timed("late", "20260115T100500Z", "20260115T110000Z", alarm("TRIGGER:-PT15M")))
        assertNull(env.scheduler.current, "the trigger 09:50 is past, nothing to schedule")
        assertEquals(0, env.tick("2026-01-15T10:00:30Z").delivered)
        assertEquals(0, env.tick("2026-01-15T10:05:00Z").delivered)
        assertEquals(0, env.newService().refreshAndSchedule().delivered)
        assertTrue(env.notifier.shown.isEmpty())
    }

    @Test
    fun `P8 a missed reminder of an event that is over is not shown`() = withRem { env ->
        env.sync(meeting())
        assertEquals(0, env.tick("2026-01-15T12:00:00Z").delivered, "at the end")
        assertEquals(0, env.tick("2026-01-15T12:30:00Z").delivered)
        assertTrue(env.notifier.shown.isEmpty())
    }

    @Test
    fun `P8 an event without duration still reminds within the grace after its start, not after it`() {
        val zeroLength = eventText("z", "DTSTART:20260115T110000Z", "SUMMARY:At start", alarm("TRIGGER:PT0S"))
        withRem { env ->
            env.sync(zeroLength)
            assertEquals(1, env.tick("2026-01-15T11:00:05Z").delivered)
        }
        withRem { env ->
            env.sync(zeroLength)
            assertEquals(1, env.tick("2026-01-15T11:29:00Z").delivered, "late, but inside the grace of 30 minutes")
        }
        withRem { env ->
            env.sync(zeroLength)
            assertEquals(0, env.tick("2026-01-15T11:31:00Z").delivered, "the event is over and the grace is used up")
        }
    }

    @Test
    fun `an alarm after the end of the event is delivered at its time`() = withRem { env ->
        env.sync(timed("e", "20260115T110000Z", "20260115T120000Z", alarm("TRIGGER;RELATED=END:PT10M")))
        assertEquals(at("2026-01-15T12:10:00Z"), env.scheduler.current)
        assertEquals(1, env.tick("2026-01-15T12:10:01Z").delivered)
    }

    // ---- edits ----

    @Test
    fun `M3 an event moved so that the new trigger is already past is not shown`() = withRem { env ->
        val id = env.sync(meeting())
        env.at("2026-01-15T10:30:00Z")
        env.edit(id, timed("m", "20260115T103500Z", "20260115T110000Z", alarm("TRIGGER:-PT15M")))
        assertNull(env.scheduler.current, "the new trigger 10:20 is past")
        assertEquals(0, env.tick("2026-01-15T10:35:00Z").delivered)
        assertEquals(0, env.tick("2026-01-15T10:45:00Z").delivered, "also not at the old trigger time")
        assertTrue(env.notifier.shown.isEmpty())
    }

    @Test
    fun `an event moved later reminds at the new trigger, not at the old one`() = withRem { env ->
        val id = env.sync(meeting())
        env.at("2026-01-15T10:30:00Z")
        env.edit(id, timed("m", "20260115T120000Z", "20260115T130000Z", alarm("TRIGGER:-PT15M")))
        assertEquals(at("2026-01-15T11:45:00Z"), env.scheduler.current)
        assertEquals(0, env.tick("2026-01-15T10:45:00Z").delivered)
        assertEquals(1, env.tick("2026-01-15T11:45:00Z").delivered)
    }

    @Test
    fun `an event moved after its reminder was shown reminds again at the new time`() = withRem { env ->
        val id = env.sync(meeting())
        env.tick("2026-01-15T10:45:00Z")
        env.at("2026-01-15T10:50:00Z")
        env.edit(id, timed("m", "20260115T120000Z", "20260115T130000Z", alarm("TRIGGER:-PT15M")))
        env.tick("2026-01-15T11:45:00Z")
        assertEquals(2, env.notifier.shown.size)
    }

    @Test
    fun `an unrelated edit after the trigger does not turn a missed reminder into a late one`() = withRem { env ->
        val id = env.sync(meeting())
        env.at("2026-01-15T11:10:00Z")
        env.edit(id, meeting(summary = "Renamed")) // the refresher call delivers what is due: planned before the trigger, event still running
        assertEquals("Renamed", env.notifier.shown.single().title)
        assertEquals(0, env.service.deliverDueAndSchedule().delivered)
    }

    @Test
    fun `6-4 an event that turns cancelled gives no reminder any more`() = withRem { env ->
        val id = env.sync(meeting())
        env.edit(id, eventText("m", "DTSTART:20260115T110000Z", "DTEND:20260115T120000Z", "STATUS:CANCELLED", alarm("TRIGGER:-PT15M")))
        assertNull(env.scheduler.current)
        assertEquals(0, env.tick("2026-01-15T10:45:00Z").delivered)
    }

    @Test
    fun `RFC 9074 an acknowledged alarm is not shown`() = withRem { env ->
        env.sync(meeting(alarms = listOf(alarm("TRIGGER:-PT15M", "ACKNOWLEDGED:20260115T104500Z"))))
        assertNull(env.scheduler.current)
        assertEquals(0, env.tick("2026-01-15T10:45:00Z").delivered)
    }

    @Test
    fun `a deleted event gives no reminder, also while its tombstone waits for the server`() = withRem { env ->
        val id = env.sync(meeting())
        env.occ.store.deleteLocally(id, env.clock.now())
        env.service.objectsChanged(listOf(id))
        assertNull(env.scheduler.current)
        assertEquals(0, env.tick("2026-01-15T10:45:00Z").delivered)
    }

    // ---- hidden calendars ----

    @Test
    fun `ER-06 a hidden calendar gives no reminders, showing it again delivers what is still due`() = withRem { env ->
        val id = env.sync(meeting())
        assertEquals(at("2026-01-15T10:45:00Z"), env.scheduler.current)
        val calendar = env.occ.db.calendarObjectQueries.selectObjectById(id.value).executeAsOne().calendar_id

        env.occ.db.calendarQueries.updateCalendarHidden(true, calendar)
        env.service.allChanged()
        assertNull(env.scheduler.current, "a hidden calendar cancels the alarm")
        assertEquals(0, env.tick("2026-01-15T10:45:00Z").delivered)

        env.at("2026-01-15T11:00:00Z")
        env.occ.db.calendarQueries.updateCalendarHidden(false, calendar)
        env.service.allChanged()
        assertEquals("Meeting", env.notifier.shown.single().title, "shown again: the event still runs")
    }

    @Test
    fun `ER-06 a new event in a hidden calendar is not scheduled`() = withRem { env ->
        val hidden = env.occ.addCalendar("hidden")
        env.occ.db.calendarQueries.updateCalendarHidden(true, hidden.value)
        env.sync(meeting(), hidden)
        assertNull(env.scheduler.current)
    }

    // ---- ports that fail or deny ----

    @Test
    fun `a notification that fails does not stop the others and is tried again`() = withRem { env ->
        env.sync(meeting("Bad"))
        env.sync(timed("g", "20260115T110000Z", "20260115T120000Z", alarm("TRIGGER:-PT15M"), summary = "Good"))
        env.notifier.failWhen = { it.title == "Bad" }

        val first = env.tick("2026-01-15T10:45:00Z")
        assertEquals(1, first.delivered)
        assertEquals(1, first.failed)
        assertEquals(1L, env.firedCount(), "only the shown one is recorded")

        env.notifier.failWhen = { false }
        val second = env.tick("2026-01-15T10:46:00Z")
        assertEquals(1, second.delivered)
        assertEquals(listOf("Good", "Bad"), env.notifier.shown.map { it.title })
    }

    @Test
    fun `ER-07 without the permission for notifications nothing is shown or recorded until it is back`() = withRem { env ->
        env.sync(meeting())
        env.permissions.notificationsAllowed = false
        val blocked = env.tick("2026-01-15T10:45:00Z")
        assertTrue(blocked.notificationsBlocked)
        assertEquals(0, blocked.delivered)
        assertEquals(0L, env.firedCount())

        env.permissions.notificationsAllowed = true
        assertEquals(1, env.tick("2026-01-15T11:00:00Z").delivered)
    }

    @Test
    fun `8-9 the refresher calls swallow a failing alarm port, the explicit call reports it after delivering`() = withRem { env ->
        val id = env.sync(meeting())
        env.scheduler.failing = true
        env.service.objectsChanged(listOf(id))
        env.service.allChanged()
        env.at("2026-01-15T10:45:00Z")
        assertFailsWith<IllegalStateException> { env.service.deliverDueAndSchedule() }
        assertEquals(1, env.notifier.shown.size, "delivered before the alarm port failed")
    }

    @Test
    fun `an empty list of changed objects does nothing`() = withRem { env ->
        env.service.objectsChanged(emptyList())
        assertTrue(env.scheduler.calls.isEmpty())
    }

    // ---- housekeeping ----

    @Test
    fun `8-4 delivered keys are pruned after 14 days and a reminder that old is never shown again`() = withRem { env ->
        env.at("2026-01-14T00:00:00Z")
        env.sync(eventText("long", "DTSTART;VALUE=DATE:20260115", "DTEND;VALUE=DATE:20260221", "SUMMARY:Camp", alarm("TRIGGER:PT9H")))
        env.tick("2026-01-15T09:00:00Z")
        assertEquals(1, env.notifier.shown.size)
        assertEquals(1L, env.firedCount())

        env.tick("2026-02-01T12:00:00Z")
        assertEquals(0L, env.firedCount(), "the delivered key is older than 14 days")
        env.tick("2026-02-01T12:01:00Z")
        assertEquals(1, env.notifier.shown.size, "the event still runs, but 17 days late is not delivered")
    }

    // ---- DST and zone ----

    @Test
    fun `ER-05 an all-day reminder at 9 00 on the day of the DST change fires at 9 00 local time`() = withRem(BERLIN) { env ->
        env.at("2026-03-20T10:00:00Z")
        env.sync(eventText("d", "DTSTART;VALUE=DATE:20260329", "DTEND;VALUE=DATE:20260330", "SUMMARY:Switch", alarm("TRIGGER:PT9H")))
        assertEquals(at("2026-03-29T07:00:00Z"), env.scheduler.current)
        assertEquals(0, env.tick("2026-03-29T06:59:00Z").delivered)
        assertEquals(1, env.tick("2026-03-29T07:00:00Z").delivered)
        assertEquals(EventTime.AllDay(LocalDate.of(2026, 3, 29), LocalDate.of(2026, 3, 29)), env.notifier.shown.single().time)
    }

    @Test
    fun `ER-05 after a zone change the alarm is set to the new trigger time`() = withRem(BERLIN) { env ->
        env.sync(eventText("d", "DTSTART;VALUE=DATE:20260210", "DTEND;VALUE=DATE:20260211", "SUMMARY:Day", alarm("TRIGGER:PT9H")))
        assertEquals(at("2026-02-10T08:00:00Z"), env.scheduler.current)
        env.at("2026-01-15T11:00:00Z")
        env.clock.setZone(NEW_YORK)
        env.service.refreshAndSchedule()
        assertEquals(at("2026-02-10T14:00:00Z"), env.scheduler.current)
        assertEquals(0, env.tick("2026-02-10T08:00:00Z").delivered, "not at the old time")
        assertEquals(1, env.tick("2026-02-10T14:00:00Z").delivered)
    }

    @Test
    fun `ER-05 a caller that moved the zone of the materializer itself re-plans through rebuildAfterZoneChange`() = withRem(BERLIN) { env ->
        val id = env.sync(eventText("d", "DTSTART;VALUE=DATE:20260210", "DTEND;VALUE=DATE:20260211", "SUMMARY:Day", alarm("TRIGGER:PT9H")))
        env.at("2026-01-15T11:00:00Z")
        env.clock.setZone(NEW_YORK)
        assertEquals(setOf(id), env.occ.materializer.onTimeZoneChanged())
        env.service.rebuildAfterZoneChange()
        assertEquals(at("2026-02-10T14:00:00Z"), env.scheduler.current)
    }

    @Test
    fun `ER-05 the first start after an update builds window, occurrences and reminder rows for objects written before, then schedules`() {
        TestEnv().use { env ->
            val resolver = TimeZoneResolver(WindowsZoneMapper.NONE)
            val reader = EventReader(resolver)
            val materializer = OccurrenceMaterializer(env.db, env.clock, reader, resolver) { env.store.objectContent(it) }
            val planner = ReminderPlanner(env.db, env.clock, reader, resolver) { env.store.objectContent(it) }
            val scheduler = FakeAlarmScheduler()
            val notifier = FakeReminderNotifier()
            val service = ReminderService(env.db, env.clock, planner, materializer, notifier, scheduler)
            val calendar = CalendarId(env.db.addCalendar())
            // Written with no listener: the object exists, but there is no window, no occurrence and no reminder row yet.
            val id = env.store.insertServerObject(calendar, "/cal/a.ics", "uid-a", ComponentType.VEVENT, "\"e\"", meeting(), ObjectDerived(), env.clock.now())
            assertEquals(0L, env.count("reminder"))

            val report = service.refreshAndSchedule()

            assertEquals(1L, env.count("reminder"))
            assertEquals(at("2026-01-15T10:45:00Z"), report.nextAlarm)
            assertEquals(at("2026-01-15T10:45:00Z"), scheduler.current)
            env.clock.set(at("2026-01-15T10:45:00Z"))
            assertEquals(1, service.deliverDueAndSchedule().delivered)
            assertEquals(id, notifier.shown.single().ref.objectId)
        }
    }
}
