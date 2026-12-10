package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** AP-16 planner state, housekeeping and the stored update hint. */
class ReminderPlanQueriesTest {

    private fun TestDb.toPlan(after: Long = 0, horizon: Long = 1000, zone: String = "UTC", version: Long = 1, batch: Long = 50): List<Long> =
        db.reminderPlanQueries.selectObjectIdsToPlan(after, horizon, zone, version, batch).executeAsList()

    @Test
    fun `objects are due for planning until their marker is current`() = withDb { t ->
        val cal = t.db.addCalendar()
        val a = t.db.addObject(cal, href = "/a.ics", uid = "a")
        val b = t.db.addObject(cal, href = "/b.ics", uid = "b")
        assertEquals(listOf(a, b), t.toPlan())

        t.db.reminderPlanQueries.upsertPlanned(a, plannedUntil = 1000, plannedZone = "UTC", plannerVersion = 1)
        assertEquals(listOf(b), t.toPlan())
        assertEquals(listOf(a, b), t.toPlan(horizon = 1001), "planned for a shorter horizon")
        assertEquals(listOf(a, b), t.toPlan(zone = "Europe/Berlin"), "planned in another zone")
        assertEquals(listOf(a, b), t.toPlan(version = 2), "planned by older rules")
        t.db.reminderPlanQueries.upsertPlanned(a, plannedUntil = Long.MAX_VALUE, plannedZone = "UTC", plannerVersion = 1)
        assertEquals(listOf(b), t.toPlan(horizon = 5000), "an object without a horizon is never behind")
    }

    @Test
    fun `paging by id and a limit walk through all objects once`() = withDb { t ->
        val cal = t.db.addCalendar()
        val ids = (1..5).map { t.db.addObject(cal, href = "/$it.ics", uid = "u$it") }
        assertEquals(ids.take(2), t.toPlan(batch = 2))
        assertEquals(ids.drop(2).take(2), t.toPlan(after = ids[1], batch = 2))
        assertEquals(ids.drop(4), t.toPlan(after = ids[3], batch = 2))
    }

    @Test
    fun `tombstones are not planned and a deleted object takes its marker with it`() = withDb { t ->
        val cal = t.db.addCalendar()
        val a = t.db.addObject(cal, href = "/a.ics", uid = "a")
        t.db.calendarObjectQueries.setObjectDeletedFlag(true, a)
        assertTrue(t.toPlan().isEmpty())
        t.db.calendarObjectQueries.setObjectDeletedFlag(false, a)
        t.db.reminderPlanQueries.upsertPlanned(a, 1, "UTC", 1)
        t.db.calendarObjectQueries.deleteObject(a)
        assertEquals(0L, t.count("reminder_planned"))
    }

    @Test
    fun `a planned_at in the future is brought to now, an earlier one is kept`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        t.db.addReminder(obj, triggerUtc = 200, plannedAt = 10, alarmKey = "early")
        t.db.addReminder(obj, triggerUtc = 200, plannedAt = 9000, alarmKey = "future")
        t.db.reminderPlanQueries.clampPlannedAt(500, obj)
        val byKey = t.db.reminderQueries.selectRemindersOfObject(obj).executeAsList().associate { it.alarm_key to it.planned_at }
        assertEquals(mapOf("early" to 10L, "future" to 500L), byKey)
    }

    @Test
    fun `housekeeping deletes rows of past occurrences but keeps rows whose trigger is still ahead`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal)
        t.db.addReminder(obj, triggerUtc = 100, occurrenceStartUtc = 200, occurrenceEndUtc = 300, alarmKey = "past")
        t.db.addReminder(obj, triggerUtc = 5000, occurrenceStartUtc = 200, occurrenceEndUtc = 300, alarmKey = "alarm after the end")
        t.db.addReminder(obj, triggerUtc = 100, occurrenceStartUtc = 200, occurrenceEndUtc = 9000, alarmKey = "running")
        t.db.reminderPlanQueries.deleteStaleReminders(endedBefore = 1000, triggerBefore = 1000)
        assertEquals(setOf("alarm after the end", "running"), t.db.reminderQueries.selectRemindersOfObject(obj).executeAsList().map { it.alarm_key }.toSet())
    }

    @Test
    fun `delivered keys are pruned by the trigger time in the key`() = withDb { t ->
        val q = t.db.reminderQueries
        q.insertFiredReminder(fireKey("u|x", "20260101T090000Z", "a1b2.1", 1_000), firedAt = 999_999)
        q.insertFiredReminder(fireKey("u", "", "k", 5_000), firedAt = 0)
        t.db.reminderPlanQueries.deleteFiredByTriggerBefore(2_000)
        assertEquals(1L, q.isReminderFired(fireKey("u", "", "k", 5_000)).executeAsOne())
        assertEquals(0L, q.isReminderFired(fireKey("u|x", "20260101T090000Z", "a1b2.1", 1_000)).executeAsOne())
        assertEquals(1L, t.count("fired_reminder"))
    }

    @Test
    fun `the stored update hint has one row`() = withDb { t ->
        val q = t.db.availableUpdateQueries
        assertNull(q.selectAvailableUpdate().executeAsOneOrNull())
        q.upsertAvailableUpdate("0.2.0", 1234)
        q.upsertAvailableUpdate("0.3.0", null)
        val row = q.selectAvailableUpdate().executeAsOne()
        assertEquals("0.3.0", row.version)
        assertNull(row.size_bytes)
        q.deleteAvailableUpdate()
        assertNull(q.selectAvailableUpdate().executeAsOneOrNull())
    }
}
