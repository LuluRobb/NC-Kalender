package de.lulurobb.nckalender.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull

/** SY-04, 7.6: queue coalescing and order. */
class PendingOpQueriesTest {

    private fun TestDb.pendingObject(calendarId: Long, name: String, state: String = "PENDING", etag: String? = null): Long =
        db.addObject(calendarId, href = "/cal/$name.ics", uid = name, state = state, etag = etag)

    private fun TestDb.order(): List<String> =
        db.pendingOpQueries.nextOps().executeAsList().map { it.uid }

    @Test
    fun `operations are listed in enqueue order`() = withDb { t ->
        val cal = t.db.addCalendar()
        for ((i, name) in listOf("a", "b", "c").withIndex()) {
            t.db.pendingOpQueries.insertOp(t.pendingObject(cal, name), "PUT", enqueuedAt = 100L + i)
        }
        assertEquals(listOf("a", "b", "c"), t.order())
        assertEquals(3L, t.db.pendingOpQueries.pendingCount().executeAsOne())
        assertEquals(100L, t.db.pendingOpQueries.oldestPendingEnqueuedAt().executeAsOne().MIN)
    }

    @Test
    fun `a second row for the same object violates the unique constraint`() = withDb { t ->
        val cal = t.db.addCalendar()
        val a = t.pendingObject(cal, "a")
        t.db.pendingOpQueries.insertOp(a, "PUT", 1)
        assertFails { t.db.pendingOpQueries.insertOp(a, "DELETE", 2) }
        assertEquals(1L, t.count("pending_op"))
    }

    @Test
    fun `delete then insert moves the object to the end of the queue`() = withDb { t ->
        val cal = t.db.addCalendar()
        val a = t.pendingObject(cal, "a")
        val b = t.pendingObject(cal, "b")
        t.db.pendingOpQueries.insertOp(a, "PUT", 1)
        t.db.pendingOpQueries.insertOp(b, "PUT", 2)
        t.db.transaction {
            t.db.pendingOpQueries.deleteOpOfObject(a)
            t.db.pendingOpQueries.insertOp(a, "PUT", 3)
        }
        assertEquals(listOf("b", "a"), t.order())
    }

    @Test
    fun `replaceOp coalesces to one row at the end with attempts reset`() = withDb { t ->
        val cal = t.db.addCalendar()
        val a = t.pendingObject(cal, "a")
        val b = t.pendingObject(cal, "b")
        val c = t.pendingObject(cal, "c")
        t.db.pendingOpQueries.insertOp(a, "PUT", 1)
        t.db.pendingOpQueries.insertOp(b, "PUT", 2)
        t.db.pendingOpQueries.insertOp(c, "PUT", 3)
        t.db.pendingOpQueries.recordOpFailure(lastFailure = "ServerError", objectId = a)
        t.db.pendingOpQueries.recordOpFailure(lastFailure = "ServerError", objectId = a)
        assertEquals(2L, t.db.pendingOpQueries.selectOpOfObject(a).executeAsOne().attempts)
        val seqBefore = t.db.pendingOpQueries.selectOpOfObject(a).executeAsOne().seq

        t.db.pendingOpQueries.replaceOp(objectId = a, op = "DELETE", enqueuedAt = 4)

        assertEquals(listOf("b", "c", "a"), t.order())
        assertEquals(3L, t.count("pending_op"))
        val row = t.db.pendingOpQueries.selectOpOfObject(a).executeAsOne()
        assertEquals("DELETE", row.op)
        assertEquals(0L, row.attempts)
        assertNull(row.last_failure)
        assertEquals(true, row.seq > seqBefore)
    }

    @Test
    fun `seq numbers are never reused`() = withDb { t ->
        val cal = t.db.addCalendar()
        val a = t.pendingObject(cal, "a")
        t.db.pendingOpQueries.insertOp(a, "PUT", 1)
        val first = t.db.pendingOpQueries.selectOpOfObject(a).executeAsOne().seq
        t.db.pendingOpQueries.deleteOpOfObject(a)
        t.db.pendingOpQueries.insertOp(a, "PUT", 2)
        assertEquals(true, t.db.pendingOpQueries.selectOpOfObject(a).executeAsOne().seq > first)
    }

    @Test
    fun `blocked objects are not listed nor counted`() = withDb { t ->
        val cal = t.db.addCalendar()
        val ok = t.pendingObject(cal, "ok")
        val conflict = t.pendingObject(cal, "conflict", state = "CONFLICT")
        val rejected = t.pendingObject(cal, "rejected", state = "REJECTED")
        for ((i, id) in listOf(conflict, ok, rejected).withIndex()) t.db.pendingOpQueries.insertOp(id, "PUT", i.toLong())
        assertEquals(listOf("ok"), t.order())
        assertEquals(1L, t.db.pendingOpQueries.pendingCount().executeAsOne())
        assertEquals(3L, t.count("pending_op"))
    }

    @Test
    fun `the queue row carries what the upload needs`() = withDb { t ->
        val cal = t.db.addCalendar()
        val id = t.db.addObject(cal, href = "/cal/t.ics", uid = "t", state = "PENDING", etag = "\"e\"", localVersion = 4)
        t.db.calendarObjectQueries.markObjectDeleted(updatedAt = 5, id = id)
        t.db.calendarObjectQueries.setObjectEverSent(id)
        t.db.pendingOpQueries.insertOp(id, "DELETE", 5)
        val row = t.db.pendingOpQueries.nextOps().executeAsOne()
        assertEquals("DELETE", row.op)
        assertEquals(cal, row.calendar_id)
        assertEquals("/cal/t.ics", row.href)
        assertEquals("\"e\"", row.etag)
        assertEquals(true, row.deleted)
        assertEquals(true, row.ever_sent)
        assertEquals(5L, row.local_version)
        assertEquals(false, row.suppress_scheduling)
    }

    @Test
    fun `operations of one calendar can be dropped`() = withDb { t ->
        val a = t.db.addCalendar(href = "/cal/a/")
        val b = t.db.addCalendar(href = "/cal/b/")
        t.db.pendingOpQueries.insertOp(t.db.addObject(a, href = "/cal/a/1.ics", uid = "1", state = "PENDING"), "PUT", 1)
        t.db.pendingOpQueries.insertOp(t.db.addObject(b, href = "/cal/b/1.ics", uid = "2", state = "PENDING"), "PUT", 2)
        t.db.pendingOpQueries.deleteOpsOfCalendar(a)
        assertEquals(listOf("2"), t.order())
    }

    @Test
    fun `nothing pending gives a null oldest timestamp`() = withDb { t ->
        assertNull(t.db.pendingOpQueries.oldestPendingEnqueuedAt().executeAsOne().MIN)
        assertEquals(0L, t.db.pendingOpQueries.pendingCount().executeAsOne())
    }
}
