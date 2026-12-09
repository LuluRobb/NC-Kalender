package de.lulurobb.nckalender.core.store

import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.TestEnv
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ObjectId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Lifting a tombstone and the scheduling flag (undo of a delete, import onto a deleted copy, 7.6, 10.1). */
class LocalStoreRestoreTest {

    private val derived = ObjectDerived(summary = "Title")

    private fun TestEnv.calendar(): CalendarId = CalendarId(db.addCalendar())

    private fun TestEnv.clean(cal: CalendarId, name: String): ObjectId =
        store.insertServerObject(cal, "/cal/$name.ics", "uid-$name", ComponentType.VEVENT, "\"$name\"", "text $name", derived, T0)

    private fun TestEnv.order(): List<Pair<Long, String>> = db.pendingOpQueries.nextOps().executeAsList().map { it.object_id to it.op }

    @Test
    fun `a tombstone comes back with its text, a new version and a PUT that keeps the place of the row`() {
        val written = mutableListOf<Pair<ObjectId, String>>()
        TestEnv(listener = { id, ics -> written += id to ics }).use { env ->
            val cal = env.calendar()
            val a = env.clean(cal, "a")
            val b = env.clean(cal, "b")
            env.store.deleteLocally(a, T0.plusSeconds(1))
            env.store.applyLocalEdit(b, "text b2", derived, T0.plusSeconds(2))
            val tombstone = env.store.storedObject(a)!!
            assertTrue(tombstone.deleted)
            written.clear()

            assertTrue(env.store.restoreTombstone(a, T0.plusSeconds(3)))

            val restored = env.store.storedObject(a)!!
            assertFalse(restored.deleted)
            assertEquals(ObjectState.PENDING, restored.state)
            assertEquals(tombstone.localVersion + 1, restored.localVersion)
            assertEquals("\"a\"", env.db.calendarObjectQueries.selectObjectById(a.value).executeAsOne().etag)
            assertEquals("text a", env.store.objectContent(a))
            assertEquals(listOf(a.value to "PUT", b.value to "PUT"), env.order())
            assertEquals(listOf(a to "text a"), written, "the listener got the text, so the occurrences are right")
        }
    }

    @Test
    fun `an object that is not a tombstone or does not exist is not changed`() {
        TestEnv().use { env ->
            val cal = env.calendar()
            val a = env.clean(cal, "a")

            assertFalse(env.store.restoreTombstone(a, T0))
            assertFalse(env.store.restoreTombstone(ObjectId(99), T0))

            assertEquals(0L, env.store.storedObject(a)!!.localVersion)
            assertTrue(env.order().isEmpty())
        }
    }

    @Test
    fun `a tombstone in conflict stays in conflict and remembers a PUT`() {
        TestEnv().use { env ->
            val cal = env.calendar()
            val a = env.clean(cal, "a")
            env.store.applyLocalEdit(a, "text a2", derived, T0.plusSeconds(1))
            assertTrue(env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "server text", "\"s\"", T0.plusSeconds(2)))
            env.store.deleteLocally(a, T0.plusSeconds(3))
            assertEquals(QueueOp.DELETE, env.store.conflict(a)!!.localOp)

            assertTrue(env.store.restoreTombstone(a, T0.plusSeconds(4)))

            assertEquals(ObjectState.CONFLICT, env.store.storedObject(a)!!.state)
            assertFalse(env.store.storedObject(a)!!.deleted)
            assertEquals(QueueOp.PUT, env.store.conflict(a)!!.localOp)
            assertEquals(QueueOp.PUT, env.store.queuedOp(a))
        }
    }

    @Test
    fun `the scheduling flag is set and cleared without a new version or a queue change`() {
        TestEnv().use { env ->
            val cal = env.calendar()
            val a = env.clean(cal, "a")

            env.store.setSuppressScheduling(a, true)
            assertTrue(env.store.storedObject(a)!!.suppressScheduling)
            assertEquals(0L, env.store.storedObject(a)!!.localVersion)
            assertTrue(env.order().isEmpty())

            env.store.setSuppressScheduling(a, false)
            assertFalse(env.store.storedObject(a)!!.suppressScheduling)
        }
    }
}
