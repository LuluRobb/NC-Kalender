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
        assertEquals(UploadConfirmation.NOT_APPLIED, env.store.confirmUpload(id, sent, "\"late\""))
        // The object is CLEAN again: the late ETag is not taken over (it would make the next download skip the object as an echo).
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

        assertEquals(UploadConfirmation.APPLIED, env.store.confirmUpload(id, sent, "\"e1\""))

        val row = env.store.storedObject(id)!!
        assertEquals(ObjectState.CLEAN, row.state)
        assertEquals("\"e1\"", row.etag)
        assertEquals(sent, row.localVersion)
        assertNull(env.store.queuedOp(id))
    }

    @Test
    fun `7-5 an edit made during the upload keeps its queue row, stays pending and takes the new ETag`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("First"), derived, T0)
        val sent = env.store.storedObject(id)!!.localVersion
        // The user edits while the PUT of the first version is running.
        env.store.applyLocalEdit(id, sampleIcs("Second"), derived, T0.plusSeconds(5))

        assertEquals(UploadConfirmation.NOT_APPLIED, env.store.confirmUpload(id, sent, "\"e1\""))

        val row = env.store.storedObject(id)!!
        assertEquals(ObjectState.PENDING, row.state)
        // The next PUT must carry this ETag, otherwise the server answers 412 and the user's own edit becomes a conflict.
        assertEquals("\"e1\"", row.etag)
        assertEquals(sent + 1, row.localVersion)
        assertEquals(QueueOp.PUT, env.store.queuedOp(id))
        assertEquals(sampleIcs("Second"), env.store.objectContent(id))
    }

    @Test
    fun `7-5 an edit during the upload replaces an ETag that was already there`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertServerObject(cal, href, "uid-1", ComponentType.VEVENT, "\"e0\"", sampleIcs("Server"), derived, T0)
        env.store.applyLocalEdit(id, sampleIcs("First"), derived, T0.plusSeconds(1))
        val sent = env.store.storedObject(id)!!.localVersion
        env.store.applyLocalEdit(id, sampleIcs("Second"), derived, T0.plusSeconds(2))

        assertEquals(UploadConfirmation.NOT_APPLIED, env.store.confirmUpload(id, sent, "\"e1\""))

        assertEquals("\"e1\"", env.store.storedObject(id)!!.etag)
        assertEquals(ObjectState.PENDING, env.store.storedObject(id)!!.state)
        assertEquals(QueueOp.PUT, env.store.queuedOp(id))
    }

    @Test
    fun `7-5 a tombstone made during the upload keeps its DELETE row and takes the new ETag`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("Mine"), derived, T0)
        val sent = env.store.storedObject(id)!!.localVersion
        env.db.calendarObjectQueries.setObjectEverSent(id.value)
        // The user deletes the object while the PUT is running: never confirmed but ever sent, so a tombstone.
        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(id, T0.plusSeconds(1)))

        assertEquals(UploadConfirmation.NOT_APPLIED, env.store.confirmUpload(id, sent, "\"e1\""))

        val row = env.store.storedObject(id)!!
        assertTrue(row.deleted)
        assertEquals(ObjectState.PENDING, row.state)
        assertEquals("\"e1\"", row.etag) // the DELETE runs with this ETag
        assertEquals(QueueOp.DELETE, env.store.queuedOp(id))
    }

    @Test
    fun `a confirmed upload does not touch conflicts and the object is reported gone when it is missing`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val conflict = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("C"), derived, T0)
        env.db.calendarObjectQueries.setObjectState("CONFLICT", conflict.value)

        assertEquals(UploadConfirmation.NOT_APPLIED, env.store.confirmUpload(conflict, 1, "\"e\""))
        assertEquals(ObjectState.CONFLICT, env.store.storedObject(conflict)!!.state)
        assertNull(env.store.storedObject(conflict)!!.etag)
        assertNotNull(env.store.queuedOp(conflict))
        assertEquals(UploadConfirmation.GONE, env.store.confirmUpload(ObjectId(999), 1, "\"e\""))
    }

    @Test
    fun `a rejected object takes the ETag of a late confirmation but stays rejected`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val rejected = env.store.insertLocalObject(cal, href, "uid-2", sampleIcs("R"), derived, T0)
        env.db.calendarObjectQueries.setObjectState("REJECTED", rejected.value)

        assertEquals(UploadConfirmation.NOT_APPLIED, env.store.confirmUpload(rejected, 1, "\"e\""))
        assertEquals(ObjectState.REJECTED, env.store.storedObject(rejected)!!.state)
        assertNotNull(env.store.queuedOp(rejected))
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

    @Test
    fun `orphan removal keeps the server text file of an open conflict`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("Mine"), derived, T0)
        assertTrue(env.store.saveConflict(id, ConflictKind.MODIFIED_ON_SERVER, sampleIcs("Theirs", filler = 300), "\"s\"", T0))
        env.objectsDir.resolve("orphan.ics").writeText("x")
        env.clock.set(T0.plusSeconds(3600))
        env.objectsDir.listFiles()!!.forEach { it.setLastModified(T0.toEpochMilli()) }
        assertEquals(3, env.objectFiles().size) // the text of the object (over 100 bytes), the server text, the orphan

        assertEquals(1, env.store.removeOrphanedFiles())

        assertEquals(2, env.objectFiles().size)
        assertEquals(sampleIcs("Theirs", filler = 300), env.store.conflictServerContent(id))
        assertEquals(sampleIcs("Mine"), env.store.objectContent(id))
    }
}
