package de.lulurobb.nckalender.core.store

import de.lulurobb.nckalender.core.HOUR_MS
import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.TestEnv
import de.lulurobb.nckalender.core.addCalendar
import de.lulurobb.nckalender.core.addOccurrence
import de.lulurobb.nckalender.core.sampleIcs
import de.lulurobb.nckalender.core.withEnv
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests added after the review of the local store: queue positions, guards, conflict operations, files, zones, flows. */
class LocalStoreReviewTest {

    private val derived = ObjectDerived(summary = "Title")

    private fun TestEnv.calendar(): CalendarId = CalendarId(db.addCalendar())

    private fun TestEnv.newObject(cal: CalendarId, name: String): ObjectId =
        store.insertLocalObject(cal, "/cal/$name.ics", "uid-$name", "text $name", derived, T0)

    private fun TestEnv.cleanObject(cal: CalendarId, name: String, etag: String? = "\"$name\""): ObjectId =
        store.insertServerObject(cal, "/cal/$name.ics", "uid-$name", ComponentType.VEVENT, etag, "text $name", derived, T0)

    private fun TestEnv.order(): List<Long> = db.pendingOpQueries.nextOps().executeAsList().map { it.object_id }

    private fun TestEnv.edit(id: ObjectId, text: String = "edited", position: QueuePosition = QueuePosition.KEEP) =
        store.applyLocalEdit(id, text, derived, T0.plusSeconds(5), position)

    // ---- M1 queue position ----

    @Test
    fun `M1 an old series that was already queued goes behind its new split-off series with END`() = withEnv { env ->
        val cal = env.calendar()
        val oldSeries = env.newObject(cal, "a") // position 1
        val splitOff = env.newObject(cal, "b") // the split inserts the new series
        assertEquals(LocalEditResult.WRITTEN, env.edit(oldSeries, "trimmed", QueuePosition.END))
        assertEquals(listOf(splitOff.value, oldSeries.value), env.order())
    }

    @Test
    fun `M1 an ordinary edit of either object of a pair keeps the order`() = withEnv { env ->
        val cal = env.calendar()
        val new = env.newObject(cal, "n")
        val old = env.cleanObject(cal, "o")
        env.edit(old, "trimmed", QueuePosition.END)
        assertEquals(listOf(new.value, old.value), env.order())
        env.edit(new)
        assertEquals(listOf(new.value, old.value), env.order())
        env.edit(old)
        assertEquals(listOf(new.value, old.value), env.order())
    }

    @Test
    fun `M1 END also applies to a delete and a REJECTED object always goes to the end`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.edit(a)
        val b = env.newObject(cal, "b")
        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(a, T0.plusSeconds(6), QueuePosition.END))
        assertEquals(listOf(b.value, a.value), env.order())

        val c = env.newObject(cal, "c")
        env.db.calendarObjectQueries.markObjectRejectedIfVersion(500, b.value, 1)
        env.edit(b, "again", QueuePosition.KEEP)
        assertEquals(listOf(a.value, c.value, b.value), env.order())
    }

    // ---- M2 replace guard ----

    @Test
    fun `M2 a download never replaces an object with a local change`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.edit(a, "my change")
        assertFalse(env.store.replaceFromServer(a, "uid-a", ComponentType.VEVENT, "\"new\"", "server text", derived, T0, ReplaceGuard.CleanOnly))
        assertEquals("my change", env.store.objectContent(a))
        assertEquals(ObjectState.PENDING, env.store.storedObject(a)!!.state)
        assertEquals(QueueOp.PUT, env.store.queuedOp(a))
    }

    @Test
    fun `M2 a download replaces a CLEAN object but not a REJECTED or CONFLICT one`() = withEnv { env ->
        val cal = env.calendar()
        val clean = env.cleanObject(cal, "clean")
        assertTrue(env.store.replaceFromServer(clean, "uid-clean", ComponentType.VEVENT, "\"n\"", "server", derived, T0, ReplaceGuard.CleanOnly))
        assertEquals("server", env.store.objectContent(clean))
        assertEquals("\"n\"", env.store.storedObject(clean)!!.etag)

        val rejected = env.newObject(cal, "rej")
        env.db.calendarObjectQueries.markObjectRejectedIfVersion(500, rejected.value, 1)
        val conflicted = env.cleanObject(cal, "conf")
        env.edit(conflicted)
        env.store.saveConflict(conflicted, ConflictKind.MODIFIED_ON_SERVER, "s", "\"s\"", T0)
        for (id in listOf(rejected, conflicted)) {
            assertFalse(env.store.replaceFromServer(id, "u", ComponentType.VEVENT, null, "server", derived, T0, ReplaceGuard.CleanOnly))
        }
        assertEquals(ObjectState.REJECTED, env.store.storedObject(rejected)!!.state)
        assertEquals(ObjectState.CONFLICT, env.store.storedObject(conflicted)!!.state)
    }

    @Test
    fun `M2 the unconditional replace discards the local change and ends the conflict`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.edit(a)
        env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "s", "\"s\"", T0)
        assertTrue(env.store.replaceFromServer(a, "uid-a", ComponentType.VEVENT, "\"s\"", "s", derived, T0, ReplaceGuard.Unconditional))
        assertEquals(ObjectState.CLEAN, env.store.storedObject(a)!!.state)
        assertNull(env.store.conflict(a))
        assertNull(env.store.queuedOp(a))
    }

    // ---- M3 conflict operations ----

    @Test
    fun `M3 a CLEAN object cannot conflict`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        assertFalse(env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "s", "\"s\"", T0))
        assertEquals(ObjectState.CLEAN, env.store.storedObject(a)!!.state)
        assertNull(env.store.conflict(a))
        assertFalse(env.store.saveConflict(ObjectId(99), ConflictKind.MODIFIED_ON_SERVER, "s", "\"s\"", T0))
    }

    @Test
    fun `M3 a conflict remembers the waiting operation and keeps it when the server version is updated`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.edit(a)
        assertTrue(env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "server 1", "\"s1\"", T0))
        assertEquals(QueueOp.PUT, env.store.conflict(a)!!.localOp)

        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(a, T0.plusSeconds(1)))
        assertTrue(env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "server 2", "\"s2\"", T0.plusSeconds(2)))
        val conflict = env.store.conflict(a)!!
        assertEquals(QueueOp.DELETE, conflict.localOp, "the local delete made in between stays a delete")
        assertEquals("\"s2\"", conflict.serverEtag)
        assertEquals("server 2", env.store.conflictServerContent(a))
        assertEquals(QueueOp.DELETE, env.store.queuedOp(a))
    }

    @Test
    fun `M3 a conflict blocks the object and creates a missing queue row`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        env.db.pendingOpQueries.deleteOpOfObject(a.value) // an interrupted write left no row
        assertTrue(env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "s", "\"s\"", T0))
        assertEquals(QueueOp.PUT, env.store.queuedOp(a))
        assertEquals(ObjectState.CONFLICT, env.store.storedObject(a)!!.state)
        assertEquals(emptyList(), env.order())
    }

    @Test
    fun `M3 an upload result for an outdated version does not make a conflict`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.edit(a) // local_version 1
        val sent = env.store.objectSnapshot(a)!!.localVersion
        env.edit(a, "edited during the upload")
        assertFalse(env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "s", "\"s\"", T0, onlyIfLocalVersion = sent))
        assertEquals(ObjectState.PENDING, env.store.storedObject(a)!!.state)
        assertTrue(env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "s", "\"s\"", T0, onlyIfLocalVersion = sent + 1))
    }

    @Test
    fun `M3 keep mine sets the ETag of the server version and queues the waiting operation`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.edit(a, "mine")
        env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "theirs", "\"theirs\"", T0)
        assertTrue(env.store.resolveKeepMine(a, T0.plusSeconds(9)))
        val row = env.store.storedObject(a)!!
        assertEquals(ObjectState.PENDING, row.state)
        assertEquals("\"theirs\"", row.etag)
        assertEquals("mine", env.store.objectContent(a))
        assertNull(env.store.conflict(a))
        assertEquals(listOf(a.value), env.order())
        assertFalse(env.store.resolveKeepMine(a, T0), "no open conflict any more")
    }

    @Test
    fun `M3 keep mine of a local delete queues the DELETE against the server version`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.store.deleteLocally(a, T0)
        env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "theirs", "\"theirs\"", T0)
        assertTrue(env.store.resolveKeepMine(a, T0.plusSeconds(1)))
        assertEquals(QueueOp.DELETE, env.store.queuedOp(a))
        assertEquals("\"theirs\"", env.store.storedObject(a)!!.etag)
        assertTrue(env.store.storedObject(a)!!.deleted)
    }

    @Test
    fun `M3 keeping a delete that meets a server deletion removes the object`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.store.deleteLocally(a, T0)
        env.store.saveConflict(a, ConflictKind.DELETED_ON_SERVER, null, null, T0)
        assertTrue(env.store.resolveKeepMine(a, T0.plusSeconds(1)))
        assertNull(env.store.storedObject(a))
        assertEquals(0L, env.count("pending_op"))
        assertEquals(0L, env.count("conflict"))
    }

    @Test
    fun `M3 or 11 saving a conflict under a rolled back transaction leaves nothing behind`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.edit(a)
        assertFailsWith<IllegalStateException> {
            env.store.transaction {
                env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "s".repeat(400), "\"s\"", T0)
                assertEquals(1, env.objectFiles().size)
                throw IllegalStateException("abort")
            }
        }
        assertEquals(emptyList(), env.objectFiles())
        assertNull(env.store.conflict(a))
        assertEquals(ObjectState.PENDING, env.store.storedObject(a)!!.state)
    }

    // ---- M4 orphan cleanup ----

    @Test
    fun `M4 young files are never removed as orphans`() = withEnv(largeObjectBytes = 100) { env ->
        env.objectsDir.mkdirs()
        val young = env.objectsDir.resolve("young.tmp").apply { writeText("being written") }
        young.setLastModified(T0.minusSeconds(60).toEpochMilli())
        val old = env.objectsDir.resolve("old.ics").apply { writeText("leftover") }
        old.setLastModified(T0.minus(LocalStore.ORPHAN_MIN_AGE).minusSeconds(1).toEpochMilli())
        assertEquals(1, env.store.removeOrphanedFiles())
        assertEquals(listOf("young.tmp"), env.objectFiles())
    }

    @Test
    fun `M4 referenced old files stay and a file of an open conflict counts as referenced`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        env.edit(a, "x".repeat(300))
        env.store.saveConflict(a, ConflictKind.MODIFIED_ON_SERVER, "y".repeat(300), "\"s\"", T0)
        val longAgo = T0.minusSeconds(86_400).toEpochMilli()
        env.objectsDir.listFiles()!!.forEach { it.setLastModified(longAgo) }
        assertEquals(2, env.objectFiles().size)
        assertEquals(0, env.store.removeOrphanedFiles())
        assertEquals(2, env.objectFiles().size)
    }

    // ---- M5 zone ----

    @Test
    fun `M5 the zone of a timed occurrence is the zone of the row, null for floating`() = withEnv { env ->
        val cal = env.db.addCalendar()
        val london = env.cleanObject(CalendarId(cal), "london")
        val floating = env.cleanObject(CalendarId(cal), "floating")
        val start = T0.toEpochMilli()
        env.db.addOccurrence(london.value, cal, start, start + HOUR_MS, zoneId = "Europe/London")
        env.db.addOccurrence(floating.value, cal, start + 1, start + HOUR_MS, zoneId = null)
        env.clock.setZone(java.time.ZoneId.of("Asia/Tokyo"))
        val zones = env.store.occurrences(T0.minusSeconds(60), T0.plusSeconds(7200))
            .associate { it.ref.objectId to (it.time as EventTime.Timed).zoneId }
        assertEquals("Europe/London", zones.getValue(london))
        assertNull(zones.getValue(floating))
    }

    // ---- minor findings ----

    @Test
    fun `minor 1 a CLEAN object without an ETag exists on the server and is deleted with a DELETE`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a", etag = null)
        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(a, T0))
        assertEquals(QueueOp.DELETE, env.store.queuedOp(a))
        val reset = env.cleanObject(cal, "b")
        env.db.calendarObjectQueries.resetObjectToServer(reset.value)
        assertEquals(DeleteOutcome.TOMBSTONED, env.store.deleteLocally(reset, T0))
    }

    @Test
    fun `minor 10 deleting an object in conflict with a deletion on the server removes it`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.cleanObject(cal, "a")
        env.edit(a)
        env.store.saveConflict(a, ConflictKind.DELETED_ON_SERVER, null, null, T0)
        assertEquals(DeleteOutcome.REMOVED, env.store.deleteLocally(a, T0.plusSeconds(1)))
        assertNull(env.store.storedObject(a))
        assertEquals(0L, env.count("pending_op"))
        assertEquals(0L, env.count("conflict"))
    }

    @Test
    fun `minor 2 a snapshot gives the text together with its version`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        assertEquals(1L, env.store.objectSnapshot(a)!!.localVersion)
        env.edit(a, "z".repeat(300))
        val snapshot = env.store.objectSnapshot(a)!!
        assertEquals("z".repeat(300), snapshot.content)
        assertEquals(2L, snapshot.localVersion)
        assertFalse("zzz" in snapshot.toString())
        assertNull(env.store.objectSnapshot(ObjectId(99)))
    }

    @Test
    fun `minor 2 a file that was switched during the read is read again, a missing file is reported`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        env.edit(a, "z".repeat(300))
        val file = env.objectsDir.listFiles()!!.single()
        val saved = file.readText()
        file.delete()
        assertFailsWith<ObjectContentUnavailableException> { env.store.objectContent(a) }
        file.writeText(saved)
        assertEquals("z".repeat(300), env.store.objectContent(a))
    }

    @Test
    fun `minor 5 unknown queue operations and conflict kinds fail loudly`() = withEnv { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        env.db.pendingOpQueries.deleteOpOfObject(a.value)
        env.db.pendingOpQueries.insertOp(a.value, "WEIRD", 1)
        assertFailsWith<IllegalStateException> { env.store.queuedOp(a) }
        val b = env.cleanObject(cal, "b")
        env.db.conflictQueries.upsertConflict(b.value, "WEIRD", "PUT", null, null, null, 1)
        assertFailsWith<IllegalStateException> { env.store.conflict(b) }
    }

    // ---- minor 11 file handling ----

    @Test
    fun `two writes to one large object in a committed transaction leave only the last file`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        env.edit(a, "1".repeat(300))
        assertEquals(1, env.objectFiles().size)
        env.store.transaction {
            env.edit(a, "2".repeat(300))
            env.edit(a, "3".repeat(300))
            assertEquals(3, env.objectFiles().size, "old files stay until the outermost commit")
        }
        assertEquals(1, env.objectFiles().size)
        assertEquals("3".repeat(300), env.store.objectContent(a))
    }

    @Test
    fun `a nested commit deletes the old file only after the outer commit`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        env.edit(a, "1".repeat(300))
        env.store.transaction {
            env.store.transaction { env.edit(a, "2".repeat(300)) }
            assertEquals(2, env.objectFiles().size)
        }
        assertEquals(listOf("2".repeat(300)), env.objectsDir.listFiles()!!.map { it.readText() })
    }

    @Test
    fun `an edit that switches a CONFLICT or REJECTED object between file and inline removes the old file`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = env.calendar()
        val conflicted = env.newObject(cal, "c")
        env.edit(conflicted, "1".repeat(300))
        env.store.saveConflict(conflicted, ConflictKind.MODIFIED_ON_SERVER, "small server text", "\"s\"", T0)
        assertEquals(1, env.objectFiles().size)
        env.edit(conflicted, "small")
        assertEquals(emptyList(), env.objectFiles())
        assertEquals("small", env.store.objectContent(conflicted))
        assertEquals(ObjectState.CONFLICT, env.store.storedObject(conflicted)!!.state)

        val rejected = env.newObject(cal, "r")
        env.edit(rejected, "1".repeat(300))
        val version = env.store.storedObject(rejected)!!.localVersion
        env.db.calendarObjectQueries.markObjectRejectedIfVersion(422, rejected.value, version)
        env.edit(rejected, "2".repeat(300))
        assertEquals(listOf("2".repeat(300)), env.objectsDir.listFiles()!!.map { it.readText() })
        assertEquals(ObjectState.PENDING, env.store.storedObject(rejected)!!.state)
    }

    @Test
    fun `deleting a large object that was never sent removes its file`() = withEnv(largeObjectBytes = 100) { env ->
        val cal = env.calendar()
        val a = env.newObject(cal, "a")
        env.edit(a, "1".repeat(300))
        assertEquals(1, env.objectFiles().size)
        assertEquals(DeleteOutcome.REMOVED, env.store.deleteLocally(a, T0))
        assertEquals(emptyList(), env.objectFiles())
    }

    // ---- minor 4 flows ----

    @Test
    fun `minor 4 flows emit only when the result changed`() = runTest {
        withEnv { env ->
            val cal = env.db.addCalendar()
            val obj = env.cleanObject(CalendarId(cal), "a")
            env.db.addOccurrence(obj.value, cal, T0.toEpochMilli(), T0.toEpochMilli() + HOUR_MS)
            val occurrences = mutableListOf<Int>()
            val calendars = mutableListOf<Int>()
            val overviews = mutableListOf<Int>()
            val jobs = listOf(
                backgroundScope.launch(Dispatchers.Unconfined) { env.store.observeOccurrences(T0.minusSeconds(60), T0.plusSeconds(7200)).collect { occurrences += it.size } },
                backgroundScope.launch(Dispatchers.Unconfined) { env.store.observeCalendars().collect { calendars += it.size } },
                backgroundScope.launch(Dispatchers.Unconfined) { env.store.observeSyncOverview().collect { overviews += it.pendingCount } },
            )
            // Writes that change none of the three results.
            env.db.calendarObjectQueries.setObjectEtag("\"other\"", obj.value)
            env.db.accountQueries.updateServerVersion("1.0")
            env.db.noticeQueries.insertNotice("CALENDAR_GONE", "x", null, 1, 1)
            assertEquals(listOf(1), occurrences)
            assertEquals(listOf(1), calendars)
            assertEquals(listOf(0), overviews)
            jobs.forEach { it.cancel() }
        }
    }

    @Test
    fun `minor 4 queries of the flows run on the IO dispatcher, not on the collector thread`() {
        val executor = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "nck-io-test") }
        val dispatcher = executor.asCoroutineDispatcher()
        try {
            TestEnv(dispatcher = dispatcher).use { env ->
                val cal = env.db.addCalendar()
                val obj = env.cleanObject(CalendarId(cal), "a")
                env.db.addOccurrence(obj.value, cal, T0.toEpochMilli(), T0.toEpochMilli() + HOUR_MS)
                env.queryThreads.clear()
                runBlocking {
                    env.store.observeOccurrences(T0.minusSeconds(60), T0.plusSeconds(7200)).first()
                    env.store.observeCalendars().first()
                    env.store.observeSyncOverview().first()
                    env.store.observeOpenNotices().first()
                }
                assertTrue(env.queryThreads.isNotEmpty())
                assertEquals(setOf("nck-io-test"), env.queryThreads.map { it.substringBefore(" ") }.toSet())
            }
        } finally {
            dispatcher.close()
        }
    }

    @Test
    fun `flows follow the removal of a calendar`() = runTest {
        withEnv { env ->
            val cal = env.db.addCalendar()
            val obj = env.cleanObject(CalendarId(cal), "a")
            env.db.addOccurrence(obj.value, cal, T0.toEpochMilli(), T0.toEpochMilli() + HOUR_MS)
            val occurrences = mutableListOf<Int>()
            val calendars = mutableListOf<Int>()
            val jobs = listOf(
                backgroundScope.launch(Dispatchers.Unconfined) { env.store.observeOccurrences(T0.minusSeconds(60), T0.plusSeconds(7200)).collect { occurrences += it.size } },
                backgroundScope.launch(Dispatchers.Unconfined) { env.store.observeCalendars().collect { calendars += it.size } },
            )
            assertTrue(env.store.removeCalendar(CalendarId(cal)))
            assertEquals(listOf(1, 0), occurrences)
            assertEquals(listOf(1, 0), calendars)
            jobs.forEach { it.cancel() }
        }
    }
}
