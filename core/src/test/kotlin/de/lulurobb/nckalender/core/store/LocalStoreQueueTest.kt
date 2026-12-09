package de.lulurobb.nckalender.core.store

import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.TestEnv
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.addOccurrence
import de.lulurobb.nckalender.core.withEnv
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The queue rules of docs 7.6 (SY-04) applied by the local writes of [LocalStore]. */
class LocalStoreQueueTest {

    private val derived = ObjectDerived(summary = "Title")

    private fun TestEnv.calendar(): CalendarId = CalendarId(db.addCalendar())

    private fun TestEnv.newObject(cal: CalendarId, name: String, at: Long = 0): ObjectId =
        store.insertLocalObject(cal, "/cal/$name.ics", "uid-$name", "text $name", derived, T0.plusSeconds(at))

    /** A confirmed object: CLEAN with an ETag, as after a download. */
    private fun TestEnv.cleanObject(cal: CalendarId, name: String): ObjectId =
        store.insertServerObject(cal, "/cal/$name.ics", "uid-$name", de.lulurobb.nckalender.model.ComponentType.VEVENT, "\"$name\"", "text $name", derived, T0)

    private fun TestEnv.order(): List<Long> = db.pendingOpQueries.nextOps().executeAsList().map { it.object_id }

    private fun TestEnv.reject(id: ObjectId) {
        val version = store.storedObject(id)!!.localVersion
        db.calendarObjectQueries.markObjectRejectedIfVersion(rejectStatus = 422, id = id.value, localVersion = version)
    }

    @Test
    fun `SY-04 queued objects are listed in the order they were changed`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        val b = env.newObject(cal, "b")
        val c = env.newObject(cal, "c")
        assertEquals(listOf(a.value, b.value, c.value), env.order())
    }

    @Test
    fun `editing a PENDING object keeps one queue row and its place`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        val b = env.newObject(cal, "b")
        assertEquals(LocalEditResult.WRITTEN, env.store.applyLocalEdit(a, "text a2", derived, T0.plusSeconds(10)))
        assertEquals(listOf(a.value, b.value), env.order())
        assertEquals(2L, env.count("pending_op"))
        val row = env.store.storedObject(a)!!
        assertEquals(ObjectState.PENDING, row.state)
        assertEquals(2L, row.localVersion)
        assertEquals("text a2", env.store.objectContent(a))
    }

    @Test
    fun `editing a CLEAN object queues a PUT at the end`() = withEnv { env ->
        val cal = env.calendar()
        val queued = env.newObject(cal, "queued")
        val clean = env.cleanObject(cal, "clean")
        assertNull(env.store.queuedOp(clean))
        assertEquals(LocalEditResult.WRITTEN, env.store.applyLocalEdit(clean, "changed", derived, T0.plusSeconds(5)))
        assertEquals(ObjectState.PENDING, env.store.storedObject(clean)!!.state)
        assertEquals(QueueOp.PUT, env.store.queuedOp(clean))
        assertEquals(listOf(queued.value, clean.value), env.order())
        assertEquals("\"clean\"", env.store.storedObject(clean)!!.etag, "the ETag stays for the If-Match of the upload")
    }

    @Test
    fun `deleting an object that was never sent removes it with its queue row`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        assertEquals(DeleteOutcome.REMOVED, env.store.deleteLocally(a, T0))
        assertNull(env.store.storedObject(a))
        assertEquals(0L, env.count("pending_op"))
    }

    @Test
    fun `M4 deleting an object whose PUT was started leaves a tombstone with a DELETE`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        env.db.calendarObjectQueries.setObjectEverSent(a.value)
        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(a, T0.plusSeconds(3)))
        val row = env.store.storedObject(a)!!
        assertTrue(row.deleted)
        assertEquals(ObjectState.PENDING, row.state)
        assertEquals(QueueOp.DELETE, env.store.queuedOp(a))
    }

    @Test
    fun `deleting a confirmed object leaves a tombstone, hidden from the views`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.db.addOccurrence(a.value, cal.value, T0.toEpochMilli(), T0.toEpochMilli() + 3_600_000)
        assertEquals(1, env.store.occurrences(T0.minusSeconds(60), T0.plusSeconds(7200)).size)

        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(a, T0))
        assertEquals(QueueOp.DELETE, env.store.queuedOp(a))
        assertEquals(emptyList(), env.store.occurrences(T0.minusSeconds(60), T0.plusSeconds(7200)))
        assertEquals("\"a\"", env.store.storedObject(a)!!.etag)
    }

    @Test
    fun `deleting a changed object replaces its PUT by a DELETE in the same place`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        val b = env.newObject(cal, "b")
        env.store.applyLocalEdit(a, "changed", derived, T0.plusSeconds(1))
        val before = env.order()
        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(a, T0.plusSeconds(2)))
        assertEquals(QueueOp.DELETE, env.store.queuedOp(a))
        assertEquals(listOf(b.value, a.value), before)
        assertEquals(before, env.order())
        assertEquals(2L, env.count("pending_op"))
    }

    @Test
    fun `a tombstone cannot be edited and deleting twice changes nothing`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.store.deleteLocally(a, T0)
        val version = env.store.storedObject(a)!!.localVersion
        assertEquals(LocalEditResult.TOMBSTONE, env.store.applyLocalEdit(a, "late edit", derived, T0.plusSeconds(1)))
        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(a, T0.plusSeconds(2)))
        assertEquals(version, env.store.storedObject(a)!!.localVersion)
        assertEquals("text a", env.store.objectContent(a))
    }

    @Test
    fun `unknown objects are reported`() = withEnv { env ->
        assertEquals(DeleteOutcome.NOT_FOUND, env.store.deleteLocally(ObjectId(42), T0))
        assertEquals(LocalEditResult.NOT_FOUND, env.store.applyLocalEdit(ObjectId(42), "x", derived, T0))
    }

    @Test
    fun `SY-08 editing a CONFLICT object keeps it blocked and records a PUT`() = withEnv { env ->
        val cal = env.calendar()
        // a conflicted live object (not deleted) is edited again
        val b = env.cleanObject(cal, "b")
        env.store.applyLocalEdit(b, "mine", derived, T0)
        env.store.saveConflict(b, ConflictKind.MODIFIED_ON_SERVER, "server b", "\"sb\"", T0)

        assertEquals(LocalEditResult.WRITTEN, env.store.applyLocalEdit(b, "mine again", derived, T0.plusSeconds(4)))
        val row = env.store.storedObject(b)!!
        assertEquals(ObjectState.CONFLICT, row.state)
        assertEquals("mine again", env.store.objectContent(b))
        assertEquals(QueueOp.PUT, env.store.conflict(b)!!.localOp)
        assertFalse(env.order().contains(b.value), "blocked rows are not uploaded")
    }

    @Test
    fun `deleting a CONFLICT object makes a blocked tombstone that remembers the DELETE`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.store.applyLocalEdit(a, "mine", derived, T0)
        env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "server", "\"s\"", T0)

        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(a, T0.plusSeconds(1)))
        val row = env.store.storedObject(a)!!
        assertEquals(ObjectState.CONFLICT, row.state)
        assertTrue(row.deleted)
        assertEquals(QueueOp.DELETE, env.store.conflict(a)!!.localOp)
        assertEquals(QueueOp.DELETE, env.store.queuedOp(a))
        assertEquals(emptyList(), env.order())
    }

    @Test
    fun `M6 editing a REJECTED object queues a new attempt at the end`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        val b = env.newObject(cal, "b")
        env.reject(a)
        env.db.pendingOpQueries.recordOpFailure("SERVER_ERROR", a.value, 1)
        assertEquals(ObjectState.REJECTED, env.store.storedObject(a)!!.state)
        assertEquals(listOf(b.value), env.order())

        assertEquals(LocalEditResult.WRITTEN, env.store.applyLocalEdit(a, "fixed", derived, T0.plusSeconds(60)))
        val row = env.store.storedObject(a)!!
        assertEquals(ObjectState.PENDING, row.state)
        assertNull(row.rejectStatus)
        assertEquals(listOf(b.value, a.value), env.order())
        assertEquals(0L, env.db.pendingOpQueries.selectOpOfObject(a.value).executeAsOne().attempts)
    }

    @Test
    fun `deleting a REJECTED object that was never sent removes it`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        env.reject(a)
        assertEquals(DeleteOutcome.REMOVED, env.store.deleteLocally(a, T0))
        assertEquals(0L, env.count("pending_op"))
    }

    @Test
    fun `deleting a REJECTED object the server knows queues a DELETE at the end`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.store.applyLocalEdit(a, "changed", derived, T0)
        val b = env.newObject(cal, "b")
        env.reject(a)
        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(a, T0.plusSeconds(2)))
        assertEquals(ObjectState.PENDING, env.store.storedObject(a)!!.state)
        assertEquals(QueueOp.DELETE, env.store.queuedOp(a))
        assertEquals(listOf(b.value, a.value), env.order())
    }

    @Test
    fun `SY-04 the queue survives a new store over the same database`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        val reopened = LocalStore(env.db, env.objectsDir, env.clock, ObjectWriteListener.None, env.store.ioDispatcher)
        assertEquals(QueueOp.PUT, reopened.queuedOp(a))
        assertEquals(1, env.db.pendingOpQueries.pendingCount().executeAsOne().toInt())
    }

    @Test
    fun `a conflict is recorded once and keeps its detection time when updated`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.store.applyLocalEdit(a, "mine", derived, T0)
        env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "server 1", "\"s1\"", T0.plusSeconds(10))
        env.store.saveConflict(a, ConflictKind.DELETED_ON_SERVER, null, null, T0.plusSeconds(99))

        val conflict = env.store.conflict(a)!!
        assertEquals(ConflictKind.DELETED_ON_SERVER, conflict.kind)
        assertEquals(T0.plusSeconds(10), conflict.detectedAt)
        assertNull(env.store.conflictServerContent(a))
        assertEquals(ObjectState.CONFLICT, env.store.storedObject(a)!!.state)
        assertTrue(env.store.resolveKeepMine(a, T0.plusSeconds(100)))
        assertNull(env.store.conflict(a))
        assertEquals(ObjectState.PENDING, env.store.storedObject(a)!!.state)
        assertNull(env.store.storedObject(a)!!.etag, "the server deleted it: the next PUT creates")
        assertEquals(QueueOp.PUT, env.store.queuedOp(a))
    }

    @Test
    fun `a large server version of a conflict goes into a file that is removed with the conflict`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.store.applyLocalEdit(a, "mine", derived, T0)
        val server = "s".repeat(400)
        env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, server, "\"s\"", T0)
        assertEquals(1, env.objectFiles().size)
        assertEquals(server, env.store.conflictServerContent(a))

        val newer = "n".repeat(500)
        env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, newer, "\"s2\"", T0.plusSeconds(1))
        assertEquals(1, env.objectFiles().size)
        assertEquals(newer, env.store.conflictServerContent(a))

        assertTrue(env.store.resolveKeepMine(a, T0.plusSeconds(2)))
        assertEquals(emptyList(), env.objectFiles())
    }
}
