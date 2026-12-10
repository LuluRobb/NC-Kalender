package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals

/** Deleting a calendar or an object removes everything that hangs on it (5.2, 7.5 step 2). */
class CascadeTest {

    private fun TestDb.fill(calendarId: Long, name: String): Long {
        val id = db.addObject(calendarId, href = "/cal/$name.ics", uid = name, state = "PENDING")
        db.addOccurrence(id, calendarId, 10 * HOUR, 11 * HOUR)
        db.pendingOpQueries.insertOp(id, "PUT", 1)
        db.conflictQueries.upsertConflict(
            objectId = id, kind = "MODIFIED_ON_SERVER", localOp = "PUT", serverIcs = "S", serverIcsFile = null, serverEtag = "\"s\"", detectedAt = 1,
        )
        db.addReminder(id, triggerUtc = 5 * HOUR)
        return id
    }

    private fun TestDb.counts(): List<Long> =
        listOf("calendar_object", "occurrence", "pending_op", "conflict", "reminder").map { count(it) }

    @Test
    fun `deleting an object removes its rows in all child tables`() = withDb { t ->
        val cal = t.db.addCalendar()
        val a = t.fill(cal, "a")
        t.fill(cal, "b")
        assertEquals(listOf(2L, 2L, 2L, 2L, 2L), t.counts())
        t.db.calendarObjectQueries.deleteObject(a)
        assertEquals(listOf(1L, 1L, 1L, 1L, 1L), t.counts())
    }

    @Test
    fun `deleting a calendar removes objects and everything below`() = withDb { t ->
        val a = t.db.addCalendar(href = "/cal/a/")
        val b = t.db.addCalendar(href = "/cal/b/")
        t.fill(a, "a1")
        t.fill(a, "a2")
        val kept = t.db.addObject(b, href = "/cal/b/1.ics", uid = "b1")
        t.db.addOccurrence(kept, b, 10 * HOUR, 11 * HOUR)
        t.db.calendarQueries.deleteCalendar(a)
        assertEquals(listOf(1L, 1L, 0L, 0L, 0L), t.counts())
        assertEquals(1L, t.count("calendar"))
    }

    @Test
    fun `a notice outlives the calendar it names`() = withDb { t ->
        val cal = t.db.addCalendar(name = "Gone")
        t.db.noticeQueries.insertNotice(kind = "CALENDAR_GONE", calendarName = "Gone", eventTitle = null, count = 2, createdAt = 1)
        t.db.calendarQueries.deleteCalendar(cal)
        assertEquals(1L, t.db.noticeQueries.openNoticeCount().executeAsOne())
    }
}
