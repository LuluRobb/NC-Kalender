package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The queries of the occurrence materializer for the marker "occurrences incomplete", tombstones and file references (5.2, 5.3). */
class OccurrenceMarkerQueriesTest {

    @Test
    fun `the marker is set by a derived update, set by a step and cleared by a text columns update`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, isRecurring = true)
        val q = t.db.calendarObjectQueries
        assertEquals(false, q.selectOccurrencesIncomplete(obj).executeAsOne())
        assertNull(q.selectOccurrencesIncomplete(4711).executeAsOneOrNull())

        q.updateObjectDerived("VEVENT", "S", null, null, true, true, 5L, 6L, true, obj)
        assertEquals(true, q.selectOccurrencesIncomplete(obj).executeAsOne())

        q.updateObjectDerived("VEVENT", "S", null, null, true, true, 5L, 6L, false, obj)
        q.markObjectOccurrencesIncomplete(obj)
        assertEquals(true, q.selectOccurrencesIncomplete(obj).executeAsOne())

        // Not a VEVENT: the event specific columns stay, the marker is cleared.
        q.updateObjectTextColumns("VTODO", "Task", "Here", null, obj)
        val row = q.selectObjectById(obj).executeAsOne()
        assertEquals("VTODO", row.component)
        assertEquals("Task", row.summary)
        assertEquals(true, row.is_recurring)
        assertEquals(true, row.is_invitation)
        assertEquals(5L, row.first_start_utc)
        assertEquals(6L, row.last_end_utc)
        assertEquals(false, q.selectOccurrencesIncomplete(obj).executeAsOne())

        q.setObjectOccurrencesIncomplete(true, obj)
        assertEquals(true, q.selectOccurrencesIncomplete(obj).executeAsOne())
        q.setObjectOccurrencesIncomplete(false, obj)
        assertEquals(false, q.selectOccurrencesIncomplete(obj).executeAsOne())
    }

    @Test
    fun `the object refs for rows include tombstones and carry the calendar id`() = withDb { t ->
        val cal = t.db.addCalendar()
        val live = t.db.addObject(cal, href = "/cal/a.ics", uid = "a", isRecurring = true)
        val tomb = t.db.addObject(cal, href = "/cal/b.ics", uid = "b", isRecurring = true)
        val single = t.db.addObject(cal, href = "/cal/c.ics", uid = "c")
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 5, id = tomb)

        assertEquals(setOf(live, tomb, single), t.db.calendarObjectQueries.selectEventObjectRefs().executeAsList().map { it.id }.toSet())
        val recurring = t.db.calendarObjectQueries.selectRecurringEventObjectRefs().executeAsList()
        assertEquals(setOf(live, tomb), recurring.map { it.id }.toSet())
        assertTrue(recurring.all { it.calendar_id == cal })
    }

    @Test
    fun `the referenced file names come from objects and conflicts in one answer`() = withDb { t ->
        val cal = t.db.addCalendar()
        val q = t.db.calendarObjectQueries
        q.insertObject(cal, "/cal/big.ics", "big", "VEVENT", null, null, "object-file.ics", "PENDING", 1, false, null, null, null, false, false, null, null, 1)
        val withConflict = t.db.addObject(cal, href = "/cal/c.ics", uid = "c", state = "CONFLICT")
        t.db.conflictQueries.upsertConflict(withConflict, "MODIFIED_ON_SERVER", "PUT", null, "server-file.ics", "\"s\"", 1)
        t.db.addObject(cal, href = "/cal/small.ics", uid = "small")

        assertEquals(setOf("object-file.ics", "server-file.ics"), q.selectReferencedFileNames().executeAsList().toSet())
    }
}
