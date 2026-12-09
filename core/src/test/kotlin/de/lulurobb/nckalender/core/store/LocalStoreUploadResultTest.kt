package de.lulurobb.nckalender.core.store

import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.sampleIcs
import de.lulurobb.nckalender.core.withEnv
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ObjectId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The result of an upload and of "take the server version" must never overwrite a newer local state (7.5 step 3, 7.7). */
class LocalStoreUploadResultTest {

    private val href = "/remote.php/dav/calendars/user/work/a.ics"
    private val derived = ObjectDerived(summary = "Title")

    @Test
    fun `7-7 taking the server version raises the local version and keeps the new ETag`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("Mine"), derived, T0)
        val sent = env.store.storedObject(id)!!.localVersion

        val replaced = env.store.replaceFromServer(id, "uid-1", ComponentType.VEVENT, "\"server\"", sampleIcs("Server"), derived, T0, ReplaceGuard.Unconditional)

        assertTrue(replaced)
        val row = env.store.storedObject(id)!!
        assertEquals(sent + 1, row.localVersion)
        assertEquals("\"server\"", row.etag)
        assertEquals(ObjectState.CLEAN, row.state)
        assertNull(env.store.queuedOp(id))
        // The upload that was in flight reports back with the old version: nothing is applied.
        assertFalse(env.store.confirmUpload(id, sent, "\"late\""))
        assertEquals("\"server\"", env.store.storedObject(id)!!.etag)
    }

    @Test
    fun `a download and the reload after an upload keep the local version`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("Mine"), derived, T0)
        val sent = env.store.storedObject(id)!!.localVersion
        assertTrue(env.store.replaceFromServer(id, "uid-1", ComponentType.VEVENT, "\"s\"", sampleIcs("S"), derived, T0, ReplaceGuard.LocalVersion(sent)))
        assertEquals(sent, env.store.storedObject(id)!!.localVersion)
    }

    @Test
    fun `7-5 a confirmed upload marks the object clean and removes its queue row`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("Mine"), derived, T0)
        val sent = env.store.storedObject(id)!!.localVersion

        assertTrue(env.store.confirmUpload(id, sent, "\"e1\""))

        val row = env.store.storedObject(id)!!
        assertEquals(ObjectState.CLEAN, row.state)
        assertEquals("\"e1\"", row.etag)
        assertEquals(sent, row.localVersion)
        assertNull(env.store.queuedOp(id))
    }

    @Test
    fun `7-5 an edit made during the upload keeps its queue row and stays pending`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("First"), derived, T0)
        val sent = env.store.storedObject(id)!!.localVersion
        // The user edits while the PUT of the first version is running.
        env.store.applyLocalEdit(id, sampleIcs("Second"), derived, T0.plusSeconds(5))

        assertFalse(env.store.confirmUpload(id, sent, "\"e1\""))

        val row = env.store.storedObject(id)!!
        assertEquals(ObjectState.PENDING, row.state)
        assertNull(row.etag)
        assertEquals(sent + 1, row.localVersion)
        assertEquals(QueueOp.PUT, env.store.queuedOp(id))
        assertEquals(sampleIcs("Second"), env.store.objectContent(id))
    }

    @Test
    fun `a confirmed upload does not touch conflicts, rejections or tombstones`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val conflict = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("C"), derived, T0)
        env.db.calendarObjectQueries.setObjectState("CONFLICT", conflict.value)
        val rejected = env.store.insertLocalObject(cal, "$href.2", "uid-2", sampleIcs("R"), derived, T0)
        env.db.calendarObjectQueries.setObjectState("REJECTED", rejected.value)

        assertFalse(env.store.confirmUpload(conflict, 1, "\"e\""))
        assertFalse(env.store.confirmUpload(rejected, 1, "\"e\""))
        assertEquals(ObjectState.CONFLICT, env.store.storedObject(conflict)!!.state)
        assertEquals(ObjectState.REJECTED, env.store.storedObject(rejected)!!.state)
        assertNotNull(env.store.queuedOp(conflict))
        assertFalse(env.store.confirmUpload(ObjectId(999), 1, "\"e\""))
    }

    @Test
    fun `a confirmed delete removes the tombstone and its queue row`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertServerObject(cal, href, "uid-1", ComponentType.VEVENT, "\"e0\"", sampleIcs(), derived, T0)
        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(id, T0))
        val sent = env.store.storedObject(id)!!.localVersion

        assertTrue(env.store.confirmDelete(id, sent))

        assertNull(env.store.storedObject(id))
        assertNull(env.store.queuedOp(id))
        assertEquals(0L, env.count("pending_op"))
    }

    @Test
    fun `a confirmed delete is not applied after the user took the server version`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertServerObject(cal, href, "uid-1", ComponentType.VEVENT, "\"e0\"", sampleIcs(), derived, T0)
        env.store.deleteLocally(id, T0)
        val sent = env.store.storedObject(id)!!.localVersion
        env.store.replaceFromServer(id, "uid-1", ComponentType.VEVENT, "\"e1\"", sampleIcs("Back"), derived, T0, ReplaceGuard.Unconditional)

        assertFalse(env.store.confirmDelete(id, sent))

        val row = assertNotNull(env.store.storedObject(id))
        assertFalse(row.deleted)
        assertEquals(ObjectState.CLEAN, row.state)
    }

    @Test
    fun `a confirmed delete needs a tombstone`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertServerObject(cal, href, "uid-1", ComponentType.VEVENT, "\"e0\"", sampleIcs(), derived, T0)
        assertFalse(env.store.confirmDelete(id, 0))
        assertNotNull(env.store.storedObject(id))
        assertFalse(env.store.confirmDelete(ObjectId(999), 0))
    }


    @Test
    fun `7-5 resetToServer gives up the local change, raises the version and keeps the ETag empty`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertServerObject(cal, href, "uid-1", ComponentType.VEVENT, "\"e0\"", sampleIcs("Server"), derived, T0)
        env.store.applyLocalEdit(id, sampleIcs("Mine"), derived, T0)
        env.store.saveConflict(id, ConflictKind.MODIFIED_ON_SERVER, sampleIcs("Theirs"), "\"e1\"", T0)
        val version = env.store.storedObject(id)!!.localVersion

        assertTrue(env.store.resetToServer(id))

        val row = env.store.storedObject(id)!!
        assertEquals(ObjectState.CLEAN, row.state)
        assertNull(row.etag)
        assertEquals(version + 1, row.localVersion)
        assertNull(env.store.queuedOp(id))
        assertNull(env.store.conflict(id))
        assertFalse(env.store.resetToServer(ObjectId(999)))
    }

    @Test
    fun `orphan removal keeps referenced files and removes unreferenced old ones`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("Big", filler = 300), derived, T0)
        env.objectsDir.resolve("orphan.ics").writeText("x")
        env.clock.set(T0.plusSeconds(3600))
        env.objectsDir.listFiles()!!.forEach { it.setLastModified(T0.toEpochMilli()) }

        assertEquals(1, env.store.removeOrphanedFiles())
        assertEquals(sampleIcs("Big", filler = 300), env.store.objectContent(id))
        assertEquals(1, env.objectFiles().size)
    }
}
