package de.lulurobb.nckalender.core.store

import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.sampleIcs
import de.lulurobb.nckalender.core.withEnv
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ObjectId
import java.io.File
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The raw text of objects: inline, as a file over 1 MB (5.2), and the transaction rules around the file (SY-03). */
class LocalStoreObjectsTest {

    private val href = "/remote.php/dav/calendars/user/work/a.ics"
    private val derived = ObjectDerived(summary = "Derived title", location = "Derived place", isRecurring = true, firstStartUtc = 1_000, lastEndUtc = 2_000)

    @Test
    fun `SY-03 a local object is PENDING with a PUT in the queue, written in one step`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val ics = sampleIcs("Local")
        val id = env.store.insertLocalObject(cal, href, "uid-1", ics, derived, T0)

        val row = assertNotNull(env.store.storedObject(id))
        assertEquals(ObjectState.PENDING, row.state)
        assertEquals(null, row.etag)
        assertEquals(1L, row.localVersion)
        assertEquals(ComponentType.VEVENT, row.component)
        assertFalse(row.deleted)
        assertFalse(row.everSent)
        assertEquals(derived, row.derived)
        assertEquals(T0, row.updatedAt)
        assertEquals(QueueOp.PUT, env.store.queuedOp(id))
        assertEquals(ics, env.store.objectContent(id))
        assertEquals(emptyList(), env.objectFiles())
    }

    @Test
    fun `a downloaded object is CLEAN with its ETag and no queue row`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertServerObject(cal, href, "uid-1", ComponentType.VTODO, "\"etag-1\"", sampleIcs(), derived, T0)
        val row = assertNotNull(env.store.storedObject(id))
        assertEquals(ObjectState.CLEAN, row.state)
        assertEquals("\"etag-1\"", row.etag)
        assertEquals(0L, row.localVersion)
        assertEquals(ComponentType.VTODO, row.component)
        assertNull(env.store.queuedOp(id))
    }

    @Test
    fun `objectContent is null for an unknown object`() = withEnv { env ->
        assertNull(env.store.objectContent(ObjectId(99)))
        assertNull(env.store.storedObject(ObjectId(99)))
    }

    @Test
    fun `5-2 an object over the limit is stored as a file and read back`() = withEnv(largeObjectBytes = 200) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val big = sampleIcs("Big", filler = 500)
        val id = env.store.insertLocalObject(cal, href, "uid-1", big, derived, T0)

        val content = env.db.calendarObjectQueries.objectContent(id.value).executeAsOne()
        assertNull(content.ics)
        assertNotNull(content.ics_file)
        assertEquals(listOf(content.ics_file), env.objectFiles())
        assertTrue(env.store.storedObject(id)!!.largeContent)
        assertEquals(big, env.store.objectContent(id))
    }

    @Test
    fun `an object at exactly the limit stays inline`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val atLimit = "a".repeat(100)
        val id = env.store.insertLocalObject(cal, href, "uid-1", atLimit, derived, T0)
        assertFalse(env.store.storedObject(id)!!.largeContent)
        val over = "a".repeat(101)
        val id2 = env.store.insertLocalObject(cal, "$href-2", "uid-2", over, derived, T0)
        assertTrue(env.store.storedObject(id2)!!.largeContent)
    }

    @Test
    fun `the limit counts UTF-8 bytes, not characters`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val small = "ä".repeat(40) // 80 bytes
        val large = "ä".repeat(60) // 120 bytes, only 60 chars
        val a = env.store.insertLocalObject(cal, "$href-a", "a", small, derived, T0)
        val b = env.store.insertLocalObject(cal, "$href-b", "b", large, derived, T0)
        assertFalse(env.store.storedObject(a)!!.largeContent)
        assertTrue(env.store.storedObject(b)!!.largeContent)
        assertEquals(large, env.store.objectContent(b))
    }

    @Test
    fun `the 1 MB default limit is used by the store`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", "x".repeat(LocalStore.LARGE_OBJECT_BYTES + 1), derived, T0)
        assertTrue(env.store.storedObject(id)!!.largeContent)
        assertEquals(1, env.objectFiles().size)
    }

    @Test
    fun `a local edit switches between inline and file and removes the old file after the commit`() = withEnv(largeObjectBytes = 200) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("S"), derived, T0)
        assertEquals(emptyList(), env.objectFiles())

        val big1 = sampleIcs("B1", 600)
        assertEquals(LocalEditResult.WRITTEN, env.store.applyLocalEdit(id, big1, derived, T0.plusSeconds(1)))
        val firstFile = env.objectFiles().single()
        assertEquals(big1, env.store.objectContent(id))

        val big2 = sampleIcs("B2", 700)
        assertEquals(LocalEditResult.WRITTEN, env.store.applyLocalEdit(id, big2, derived, T0.plusSeconds(2)))
        val secondFile = env.objectFiles().single()
        assertTrue(firstFile != secondFile, "every write uses a new file")
        assertEquals(big2, env.store.objectContent(id))

        val small = sampleIcs("S2")
        assertEquals(LocalEditResult.WRITTEN, env.store.applyLocalEdit(id, small, derived, T0.plusSeconds(3)))
        assertEquals(emptyList(), env.objectFiles())
        assertEquals(small, env.store.objectContent(id))
        assertFalse(env.store.storedObject(id)!!.largeContent)
    }

    @Test
    fun `a rolled back transaction removes the new file and keeps the old one`() = withEnv(largeObjectBytes = 200) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val original = sampleIcs("Original", 600)
        val id = env.store.insertLocalObject(cal, href, "uid-1", original, derived, T0)
        val oldFile = env.objectFiles().single()

        assertFailsWith<IllegalStateException> {
            env.store.transaction {
                env.store.applyLocalEdit(id, sampleIcs("Edited", 900), derived, T0.plusSeconds(5))
                assertEquals(2, env.objectFiles().size, "both files exist while the transaction is open")
                throw IllegalStateException("abort")
            }
        }
        assertEquals(listOf(oldFile), env.objectFiles())
        assertEquals(original, env.store.objectContent(id))
        assertEquals(1L, env.store.storedObject(id)!!.localVersion)
    }

    @Test
    fun `an insert that fails leaves no file behind`() = withEnv(largeObjectBytes = 200) { env ->
        val cal = CalendarId(env.db.addCalendar())
        env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("A", 600), derived, T0)
        assertFailsWith<Exception> {
            env.store.insertLocalObject(cal, href, "uid-2", sampleIcs("B", 600), derived, T0) // same href: UNIQUE fails
        }
        assertEquals(1, env.objectFiles().size)
        assertEquals(1L, env.count("calendar_object"))
    }

    @Test
    fun `a missing file is reported without content`() = withEnv(largeObjectBytes = 200) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("A", 600), derived, T0)
        File(env.objectsDir, env.objectFiles().single()).delete()
        val failure = assertFailsWith<ObjectContentUnavailableException> { env.store.objectContent(id) }
        assertEquals(id, failure.objectId)
        assertFalse("A" in failure.message.orEmpty() && "SUMMARY" in failure.message.orEmpty())
    }

    @Test
    fun `removing an object removes its row, queue row and file`() = withEnv(largeObjectBytes = 200) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("A", 600), derived, T0)
        assertTrue(env.store.removeObject(id))
        assertFalse(env.store.removeObject(id))
        assertEquals(0L, env.count("calendar_object"))
        assertEquals(0L, env.count("pending_op"))
        assertEquals(emptyList(), env.objectFiles())
    }

    @Test
    fun `removing a calendar removes the files of all its objects`() = withEnv(largeObjectBytes = 200) { env ->
        val a = CalendarId(env.db.addCalendar(href = "/cal/a/"))
        val b = CalendarId(env.db.addCalendar(href = "/cal/b/"))
        env.store.insertLocalObject(a, "/cal/a/1.ics", "a1", sampleIcs("A1", 600), derived, T0)
        env.store.insertLocalObject(a, "/cal/a/2.ics", "a2", sampleIcs("A2", 600), derived, T0)
        val keep = env.store.insertLocalObject(b, "/cal/b/1.ics", "b1", sampleIcs("B1", 600), derived, T0)
        assertEquals(3, env.objectFiles().size)

        assertTrue(env.store.removeCalendar(a))
        assertEquals(1, env.objectFiles().size)
        assertEquals(sampleIcs("B1", 600), env.store.objectContent(keep))
        assertFalse(env.store.removeCalendar(a))
    }

    @Test
    fun `orphaned files are removed and referenced ones stay`() = withEnv(largeObjectBytes = 200) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("A", 600), derived, T0)
        env.store.saveConflict(id, ConflictKind.MODIFIED_ON_SERVER, sampleIcs("Server", 700), "\"s\"", T0)
        for (name in listOf("stray.ics", "half.ics.tmp")) {
            env.objectsDir.resolve(name).apply {
                writeText("leftover")
                setLastModified(T0.minusSeconds(3600).toEpochMilli())
            }
        }
        assertEquals(4, env.objectFiles().size)

        assertEquals(2, env.store.removeOrphanedFiles())
        assertEquals(2, env.objectFiles().size)
        assertEquals(sampleIcs("A", 600), env.store.objectContent(id))
        assertEquals(sampleIcs("Server", 700), env.store.conflictServerContent(id))
        assertEquals(0, env.store.removeOrphanedFiles())
    }

    @Test
    fun `removeOrphanedFiles works without an objects folder`() = withEnv { env ->
        assertEquals(0, env.store.removeOrphanedFiles())
    }

    @Test
    fun `replaceFromServer makes the object CLEAN and drops its queue row and conflict`() = withEnv(largeObjectBytes = 200) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("Mine", 600), derived, T0)
        env.store.saveConflict(id, ConflictKind.MODIFIED_ON_SERVER, sampleIcs("Server", 700), "\"s2\"", T0)
        assertEquals(2, env.objectFiles().size)

        val server = sampleIcs("Server", 700)
        assertTrue(env.store.replaceFromServer(id, "uid-1", ComponentType.VEVENT, "\"s2\"", server, derived.copy(summary = "S"), T0.plusSeconds(9), ReplaceGuard.Unconditional))

        val row = env.store.storedObject(id)!!
        assertEquals(ObjectState.CLEAN, row.state)
        assertEquals("\"s2\"", row.etag)
        assertEquals("S", row.derived.summary)
        assertNull(env.store.queuedOp(id))
        assertNull(env.store.conflict(id))
        assertEquals(server, env.store.objectContent(id))
        assertEquals(1, env.objectFiles().size, "old object file and conflict file are gone")
    }

    @Test
    fun `replaceFromServer with a version guard never overwrites a newer local edit`() = withEnv(largeObjectBytes = 200) { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", sampleIcs("v1"), derived, T0)
        env.store.applyLocalEdit(id, sampleIcs("v2"), derived, T0.plusSeconds(1)) // local_version 2

        val staleReload = env.store.replaceFromServer(
            id, "uid-1", ComponentType.VEVENT, "\"e\"", sampleIcs("server", 600), derived, T0.plusSeconds(2), guard = ReplaceGuard.LocalVersion(1),
        )
        assertFalse(staleReload)
        assertEquals(sampleIcs("v2"), env.store.objectContent(id))
        assertEquals(ObjectState.PENDING, env.store.storedObject(id)!!.state)
        assertEquals(QueueOp.PUT, env.store.queuedOp(id))
        assertEquals(emptyList(), env.objectFiles(), "the unused file of the rejected write is removed")

        val currentReload = env.store.replaceFromServer(
            id, "uid-1", ComponentType.VEVENT, "\"e\"", sampleIcs("server"), derived, T0.plusSeconds(3), guard = ReplaceGuard.LocalVersion(2),
        )
        assertTrue(currentReload)
        assertEquals(ObjectState.CLEAN, env.store.storedObject(id)!!.state)
        assertNull(env.store.queuedOp(id))
    }

    @Test
    fun `replaceFromServer on an unknown object writes nothing`() = withEnv(largeObjectBytes = 200) { env ->
        assertFalse(env.store.replaceFromServer(ObjectId(5), "u", ComponentType.VEVENT, null, sampleIcs(filler = 600), derived, T0, ReplaceGuard.Unconditional))
        assertEquals(emptyList(), env.objectFiles())
    }

    @Test
    fun `the write listener sees every write of a raw text inside the transaction`() {
        val seen = mutableListOf<Pair<ObjectId, String>>()
        val rowsSeenInside = mutableListOf<Long>()
        lateinit var env: de.lulurobb.nckalender.core.TestEnv
        val listener = ObjectWriteListener { id, ics ->
            seen += id to ics
            rowsSeenInside += env.count("calendar_object")
        }
        env = de.lulurobb.nckalender.core.TestEnv(listener = listener)
        env.use {
            val cal = CalendarId(env.db.addCalendar())
            val id = env.store.insertLocalObject(cal, href, "uid-1", "one", derived, T0)
            env.store.applyLocalEdit(id, "two", derived, T0.plusSeconds(1))
            env.store.replaceFromServer(id, "uid-1", ComponentType.VEVENT, "\"e\"", "three", derived, T0.plusSeconds(2), ReplaceGuard.Unconditional)
            val other = env.store.insertServerObject(cal, "$href-2", "uid-2", ComponentType.VEVENT, "\"x\"", "four", derived, T0)
            assertEquals(listOf(id to "one", id to "two", id to "three", other to "four"), seen)
            assertTrue(rowsSeenInside.all { it >= 1 })
        }
    }

    @Test
    fun `an exception in the write listener rolls the whole write back`() {
        val env = de.lulurobb.nckalender.core.TestEnv(listener = { _, _ -> throw IllegalStateException("listener failed") })
        env.use {
            val cal = CalendarId(env.db.addCalendar())
            assertFailsWith<IllegalStateException> { env.store.insertLocalObject(cal, href, "uid-1", "one", derived, T0) }
            assertEquals(0L, env.count("calendar_object"))
            assertEquals(0L, env.count("pending_op"))
        }
    }

    @Test
    fun `transactions nest and roll back as one`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        assertFailsWith<IllegalStateException> {
            env.store.transaction {
                env.store.insertLocalObject(cal, href, "uid-1", "one", derived, T0)
                env.store.insertLocalObject(cal, "$href-2", "uid-2", "two", derived, T0)
                throw IllegalStateException("abort")
            }
        }
        assertEquals(0L, env.count("calendar_object"))
        assertEquals(0L, env.count("pending_op"))
        env.store.transaction {
            env.store.insertLocalObject(cal, href, "uid-1", "one", derived, T0)
            env.store.insertLocalObject(cal, "$href-2", "uid-2", "two", derived, T0.plus(Duration.ofSeconds(1)))
        }
        assertEquals(2L, env.count("calendar_object"))
    }

    @Test
    fun `SE-02 the stored object text shows no content or address`() = withEnv { env ->
        val cal = CalendarId(env.db.addCalendar())
        val id = env.store.insertLocalObject(cal, href, "uid-1", "one", derived, T0)
        val text = env.store.storedObject(id).toString() + derived.toString()
        assertFalse("Derived title" in text || "Derived place" in text || "user" in text, text)
    }
}
