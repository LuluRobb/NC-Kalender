package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ER-03, ER-05, ER-06, M3, P8: nextTrigger and selectDue. */
class ReminderQueriesTest {

    private val now = 100 * HOUR

    private fun TestDb.nextTrigger(at: Long = now): Long? =
        db.reminderQueries.nextTrigger(at).executeAsOne().MIN

    private fun TestDb.due(horizon: Long = now + 30_000, realNow: Long = now): List<Long> =
        db.reminderQueries.selectDue(now = horizon, realNow = realNow).executeAsList().map { it.trigger_utc }

    private fun TestDb.markFired(uid: String, recurrenceKey: String, alarmKey: String, trigger: Long) {
        db.reminderQueries.insertFiredReminder(fireKey(uid, recurrenceKey, alarmKey, trigger), firedAt = now)
    }

    @Test
    fun `upsert keeps planned_at and refreshes the times of an existing row`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        t.db.addReminder(obj, triggerUtc = 200, occurrenceStartUtc = 300, occurrenceEndUtc = 400, plannedAt = 10)
        t.db.addReminder(obj, triggerUtc = 250, occurrenceStartUtc = 350, occurrenceEndUtc = 450, plannedAt = 999)
        val row = t.db.reminderQueries.selectRemindersOfObject(obj).executeAsOne()
        assertEquals(10L, row.planned_at)
        assertEquals(250L, row.trigger_utc)
        assertEquals(350L, row.occurrence_start_utc)
        assertEquals(450L, row.occurrence_end_utc)
        assertEquals(1L, t.count("reminder"))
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
        val rows = t.db.reminderQueries.selectDue(now = now + 30_000, realNow = now).executeAsList()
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
            t.db.reminderQueries.selectDue(now + 30_000, now).executeAsList().map { it.alarm_key }.sorted(),
        )
    }

    @Test
    fun `selectDue stops when the occurrence has ended`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        t.db.addReminder(obj, triggerUtc = now - 3 * HOUR, alarmKey = "over", occurrenceStartUtc = now - 2 * HOUR, occurrenceEndUtc = now - HOUR)
        t.db.addReminder(obj, triggerUtc = now - 3 * HOUR, alarmKey = "ends-now", occurrenceStartUtc = now - 2 * HOUR, occurrenceEndUtc = now)
        t.db.addReminder(obj, triggerUtc = now - 3 * HOUR, alarmKey = "running", occurrenceStartUtc = now - 2 * HOUR, occurrenceEndUtc = now + 1)
        assertEquals(listOf("running"), t.db.reminderQueries.selectDue(now + 30_000, now).executeAsList().map { it.alarm_key })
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
        assertEquals(1, t.db.reminderQueries.selectDue(now, now).executeAsList().size)
        t.markFired("uid-with-text", "20260101T100000Z", "h-0-1", now - HOUR)
        assertEquals(0, t.db.reminderQueries.selectDue(now, now).executeAsList().size)
        assertEquals("uid|rk|ak|42", fireKey("uid", "rk", "ak", 42))
    }
}
