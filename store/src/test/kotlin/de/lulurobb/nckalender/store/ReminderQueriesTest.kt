package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ER-03, ER-05, ER-06, M3, P8: nextTrigger and selectDue. */
class ReminderQueriesTest {

    private val now = 100 * HOUR

    private fun TestDb.nextTrigger(at: Long = now): Long? =
        db.reminderQueries.nextTrigger(at).executeAsOneOrNull()

    private fun TestDb.due(horizon: Long = now + 30_000, realNow: Long = now, lateLimit: Long = Long.MAX_VALUE): List<Long> =
        db.reminderQueries.selectDue(now = horizon, realNow = realNow, lateLimit = lateLimit).executeAsList().map { it.trigger_utc }

    private fun TestDb.markFired(uid: String, recurrenceKey: String, alarmKey: String, trigger: Long) {
        db.reminderQueries.insertFiredReminder(fireKey(uid, recurrenceKey, alarmKey, trigger), firedAt = now)
    }

    @Test
    fun `ER-12 reminders of subscription events are never due`() = withDb { t ->
        val sub = t.db.addCalendar(href = "/cal/sub/", canModify = false)
        t.db.calendarQueries.upsertCalendar(
            href = "/cal/sub/", displayName = "Ferien", serverColor = null, sortOrder = 0, kind = "SUBSCRIPTION", shareKind = "NONE",
            ownerDisplayName = null, canCreate = false, canModify = false, canDelete = false, components = "VEVENT", syncEnabled = true,
        )
        val obj = t.db.addObject(sub, href = "/cal/sub/1.ics", uid = "ferien")
        t.db.addReminder(obj, triggerUtc = now - 1_000, occurrenceStartUtc = now + HOUR, occurrenceEndUtc = now + 2 * HOUR, plannedAt = 0)
        t.db.addReminder(obj, triggerUtc = now + 10 * HOUR, occurrenceStartUtc = now + 11 * HOUR, occurrenceEndUtc = now + 12 * HOUR, plannedAt = 0)

        assertNull(t.nextTrigger())
        assertEquals(emptyList(), t.due())
    }

    @Test
    fun `upsert with an unchanged trigger keeps planned_at and refreshes the occurrence times`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        t.db.addReminder(obj, triggerUtc = 200, occurrenceStartUtc = 300, occurrenceEndUtc = 400, plannedAt = 10)
        t.db.addReminder(obj, triggerUtc = 200, occurrenceStartUtc = 350, occurrenceEndUtc = 450, plannedAt = 999)
        val row = t.db.reminderQueries.selectRemindersOfObject(obj).executeAsOne()
        assertEquals(10L, row.planned_at)
        assertEquals(200L, row.trigger_utc)
        assertEquals(350L, row.occurrence_start_utc)
        assertEquals(450L, row.occurrence_end_utc)
        assertEquals(1L, t.count("reminder"))
    }

    @Test
    fun `upsert with a moved trigger resets planned_at`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        t.db.addReminder(obj, triggerUtc = 200, plannedAt = 10)
        t.db.addReminder(obj, triggerUtc = 250, plannedAt = 999)
        val row = t.db.reminderQueries.selectRemindersOfObject(obj).executeAsOne()
        assertEquals(999L, row.planned_at)
        assertEquals(250L, row.trigger_utc)
    }

    @Test
    fun `an event moved earlier so that its trigger is already past does not notify`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, uid = "moved-event")
        val today = 1_000 * DAY_MS
        val at1250 = today + 12 * HOUR + 50 * 60_000L
        // Event at 15:00 with an alarm 15 minutes before, known since the morning.
        t.db.addReminder(
            obj, triggerUtc = today + 14 * HOUR + 45 * 60_000L, occurrenceStartUtc = today + 15 * HOUR,
            occurrenceEndUtc = today + 16 * HOUR, plannedAt = today + 8 * HOUR,
        )
        // At 12:50 the event is moved to 13:00: the new trigger 12:45 is past and was not known before.
        t.db.addReminder(
            obj, triggerUtc = today + 12 * HOUR + 45 * 60_000L, occurrenceStartUtc = today + 13 * HOUR,
            occurrenceEndUtc = today + 14 * HOUR, plannedAt = at1250,
        )
        assertEquals(emptyList(), t.db.reminderQueries.selectDue(at1250 + 30_000, at1250, Long.MAX_VALUE).executeAsList())
    }

    @Test
    fun `a zero-length event with an alarm at its start is delivered within the grace window and not after it`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        val start = now - 10_000
        t.db.addReminder(obj, triggerUtc = start, occurrenceStartUtc = start, occurrenceEndUtc = start, plannedAt = 0)
        val grace = 60_000L
        assertEquals(listOf(start), t.due(horizon = now + 30_000, realNow = now, lateLimit = now - grace))
        // Strictly after the grace window the same row is no longer delivered.
        val later = now + 2 * 60_000L
        assertEquals(emptyList(), t.due(horizon = later + 30_000, realNow = later, lateLimit = later - grace))
    }

    @Test
    fun `an alarm related to the end of an occurrence is delivered within the grace window`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        val end = now - 20_000
        t.db.addReminder(obj, triggerUtc = end, occurrenceStartUtc = end - HOUR, occurrenceEndUtc = end, plannedAt = 0)
        assertEquals(listOf(end), t.due(lateLimit = now - 60_000L))
        assertEquals(emptyList(), t.due(lateLimit = now))
    }

    @Test
    fun `a late limit does not revive fired or never planned reminders`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, uid = "u-late")
        val trigger = now - 5_000
        t.db.addReminder(obj, triggerUtc = trigger, occurrenceStartUtc = trigger, occurrenceEndUtc = trigger, plannedAt = trigger + 1)
        assertEquals(emptyList(), t.due(lateLimit = now - 60_000L))
        t.db.addReminder(obj, triggerUtc = trigger, occurrenceStartUtc = trigger, occurrenceEndUtc = trigger, plannedAt = 0, alarmKey = "known")
        assertEquals(listOf(trigger), t.due(lateLimit = now - 60_000L))
        t.markFired("u-late", "", "known", trigger)
        assertEquals(emptyList(), t.due(lateLimit = now - 60_000L))
    }

    @Test
    fun `the VALARM position in the key keeps two alarms of one occurrence apart`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        t.db.addReminder(obj, triggerUtc = 200, alarmKey = "h1-0-0")
        t.db.addReminder(obj, triggerUtc = 300, alarmKey = "h1-1-0")
        assertEquals(2L, t.count("reminder"))
        t.db.reminderQueries.deleteReminder(objectId = obj, recurrenceKey = "", alarmKey = "h1-0-0")
        assertEquals(listOf(300L), t.db.reminderQueries.selectRemindersOfObject(obj).executeAsList().map { it.trigger_utc })
    }

    @Test
    fun `nextTrigger is the earliest trigger after now`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        assertNull(t.nextTrigger())
        t.db.addReminder(obj, triggerUtc = now - 1, alarmKey = "past")
        t.db.addReminder(obj, triggerUtc = now, alarmKey = "exactly-now")
        t.db.addReminder(obj, triggerUtc = now + 5 * HOUR, alarmKey = "later")
        t.db.addReminder(obj, triggerUtc = now + 2 * HOUR, alarmKey = "sooner")
        assertEquals(now + 2 * HOUR, t.nextTrigger())
    }

    @Test
    fun `nextTrigger skips fired hidden and deleted`() = withDb { t ->
        val visible = t.db.addCalendar(href = "/cal/v/")
        val hidden = t.db.addCalendar(href = "/cal/h/", hidden = true)
        val fired = t.db.addObject(visible, href = "/cal/v/f.ics", uid = "fired")
        val gone = t.db.addObject(visible, href = "/cal/v/g.ics", uid = "gone")
        val inHidden = t.db.addObject(hidden, href = "/cal/h/1.ics", uid = "in-hidden")
        val open = t.db.addObject(visible, href = "/cal/v/o.ics", uid = "open")
        t.db.addReminder(fired, triggerUtc = now + 1 * HOUR)
        t.db.addReminder(gone, triggerUtc = now + 2 * HOUR)
        t.db.addReminder(inHidden, triggerUtc = now + 3 * HOUR)
        t.db.addReminder(open, triggerUtc = now + 4 * HOUR)
        t.markFired("fired", "", "alarm-a", now + 1 * HOUR)
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 1, id = gone)
        assertEquals(now + 4 * HOUR, t.nextTrigger())

        t.db.calendarQueries.updateCalendarHidden(hidden = false, id = hidden)
        assertEquals(now + 3 * HOUR, t.nextTrigger())
    }

    @Test
    fun `a fire key of another trigger time does not hide a moved reminder`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, uid = "moved")
        t.db.addReminder(obj, triggerUtc = now + HOUR)
        t.markFired("moved", "", "alarm-a", now + 2 * HOUR)
        assertEquals(now + HOUR, t.nextTrigger())
        t.markFired("moved", "", "alarm-a", now + HOUR)
        assertNull(t.nextTrigger())
    }

    @Test
    fun `selectDue returns known reminders up to the horizon in trigger order`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, uid = "u")
        t.db.addReminder(obj, triggerUtc = now - 2 * HOUR, plannedAt = 0, alarmKey = "a", occurrenceStartUtc = now + 10 * HOUR)
        t.db.addReminder(obj, triggerUtc = now + 20_000, plannedAt = 0, alarmKey = "b", occurrenceStartUtc = now + 10 * HOUR)
        t.db.addReminder(obj, triggerUtc = now + 40_000, plannedAt = 0, alarmKey = "c", occurrenceStartUtc = now + 10 * HOUR)
        val rows = t.db.reminderQueries.selectDue(now = now + 30_000, realNow = now, lateLimit = Long.MAX_VALUE).executeAsList()
        assertEquals(listOf("a", "b"), rows.map { it.alarm_key })
        assertEquals("u", rows.first().uid)
    }

    @Test
    fun `selectDue does not show a reminder that was created after its trigger`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        t.db.addReminder(obj, triggerUtc = now - HOUR, plannedAt = now - 30 * 60_000L, alarmKey = "late", occurrenceStartUtc = now + HOUR)
        t.db.addReminder(obj, triggerUtc = now - HOUR, plannedAt = now - HOUR, alarmKey = "same-moment", occurrenceStartUtc = now + HOUR)
        t.db.addReminder(obj, triggerUtc = now - HOUR, plannedAt = now - 2 * HOUR, alarmKey = "known", occurrenceStartUtc = now + HOUR)
        assertEquals(
            listOf("known", "same-moment"),
            t.db.reminderQueries.selectDue(now + 30_000, now, Long.MAX_VALUE).executeAsList().map { it.alarm_key }.sorted(),
        )
    }

    @Test
    fun `selectDue stops when the occurrence has ended`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        t.db.addReminder(obj, triggerUtc = now - 3 * HOUR, alarmKey = "over", occurrenceStartUtc = now - 2 * HOUR, occurrenceEndUtc = now - HOUR)
        t.db.addReminder(obj, triggerUtc = now - 3 * HOUR, alarmKey = "ends-now", occurrenceStartUtc = now - 2 * HOUR, occurrenceEndUtc = now)
        t.db.addReminder(obj, triggerUtc = now - 3 * HOUR, alarmKey = "running", occurrenceStartUtc = now - 2 * HOUR, occurrenceEndUtc = now + 1)
        assertEquals(listOf("running"), t.db.reminderQueries.selectDue(now + 30_000, now, Long.MAX_VALUE).executeAsList().map { it.alarm_key })
    }

    @Test
    fun `selectDue skips fired hidden and deleted`() = withDb { t ->
        val visible = t.db.addCalendar(href = "/cal/v/")
        val hidden = t.db.addCalendar(href = "/cal/h/", hidden = true)
        val fired = t.db.addObject(visible, href = "/cal/v/f.ics", uid = "fired")
        val gone = t.db.addObject(visible, href = "/cal/v/g.ics", uid = "gone")
        val inHidden = t.db.addObject(hidden, href = "/cal/h/1.ics", uid = "in-hidden")
        val open = t.db.addObject(visible, href = "/cal/v/o.ics", uid = "open")
        val start = now + 5 * HOUR
        for ((i, id) in listOf(fired, gone, inHidden, open).withIndex()) {
            t.db.addReminder(id, triggerUtc = now - (i + 1) * HOUR, occurrenceStartUtc = start)
        }
        t.markFired("fired", "", "alarm-a", now - HOUR)
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 1, id = gone)
        assertEquals(listOf(now - 4 * HOUR), t.due())
    }

    @Test
    fun `fired reminders are written once and pruned by age`() = withDb { t ->
        val q = t.db.reminderQueries
        q.insertFiredReminder("k1", firedAt = 100)
        q.insertFiredReminder("k1", firedAt = 200)
        q.insertFiredReminder("k2", firedAt = 300)
        assertEquals(2L, t.count("fired_reminder"))
        assertEquals(1L, q.isReminderFired("k1").executeAsOne())
        q.deleteFiredRemindersBefore(firedBefore = 250)
        assertEquals(0L, q.isReminderFired("k1").executeAsOne())
        assertEquals(1L, q.isReminderFired("k2").executeAsOne())
    }

    @Test
    fun `reminders of ended occurrences can be pruned and rebuilt per object`() = withDb { t ->
        val cal = t.db.addCalendar()
        val a = t.db.addObject(cal, href = "/cal/a.ics", uid = "a")
        val b = t.db.addObject(cal, href = "/cal/b.ics", uid = "b")
        t.db.addReminder(a, triggerUtc = 10, occurrenceStartUtc = 20, occurrenceEndUtc = 30)
        t.db.addReminder(b, triggerUtc = 10, occurrenceStartUtc = 20, occurrenceEndUtc = 300)
        t.db.reminderQueries.deleteRemindersEndedBefore(100)
        assertEquals(1L, t.count("reminder"))
        t.db.reminderQueries.deleteRemindersOfObject(b)
        assertEquals(0L, t.count("reminder"))
    }

    @Test
    fun `the fire key helper matches the key built in SQL`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, uid = "uid-with-text")
        t.db.addReminder(obj, triggerUtc = now - HOUR, recurrenceKey = "20260101T100000Z", alarmKey = "h-0-1", occurrenceStartUtc = now + HOUR)
        assertEquals(1, t.db.reminderQueries.selectDue(now, now, Long.MAX_VALUE).executeAsList().size)
        t.markFired("uid-with-text", "20260101T100000Z", "h-0-1", now - HOUR)
        assertEquals(0, t.db.reminderQueries.selectDue(now, now, Long.MAX_VALUE).executeAsList().size)
        assertEquals("uid|rk|ak|42", fireKey("uid", "rk", "ak", 42))
    }
}
