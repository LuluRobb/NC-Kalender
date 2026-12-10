package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.test.runTest
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val SAVED = ChangeResult.Saved(null)

/** GE-03, 9.9, 14.1 Nr. 6: undo is a new local change, before and after the upload. */
class EventServiceUndoTest {

    private suspend fun EventEnv.rename(id: ObjectId, key: String = "", scope: SeriesScope = SeriesScope.ALL, title: String = "Renamed"): ChangeResult {
        val form = service.fieldsForEdit(ref(id, key), scope)!!
        return service.updateEvent(ref(id, key), scope, form.copy(title = title))
    }

    // ---- change ----

    @Test
    fun `undo of a change before the upload writes the old text as a new change`() = runTest {
        withEvents { e ->
            val original = singleIcs("single-1", ALARM_15)
            val id = e.server(original)
            val token = e.rename(id).token()
            assertTrue("SUMMARY:Renamed" in e.text(id))

            assertEquals(SAVED, e.service.undo(token))

            assertEquals(original, e.text(id))
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertEquals(ObjectState.PENDING, e.obj(id)!!.state)
        }
    }

    @Test
    fun `undo of a change after the upload is a new change with the new ETag`() = runTest {
        withEvents { e ->
            val original = singleIcs()
            val id = e.server(original)
            val token = e.rename(id).token()
            e.uploaded(id)
            assertEquals(ObjectState.CLEAN, e.obj(id)!!.state)
            assertTrue(e.queue().isEmpty())

            assertEquals(SAVED, e.service.undo(token))

            assertTrue("SUMMARY:Planning" in e.text(id) && "SEQUENCE:1" in e.text(id) && "DTSTAMP:20260115T100000Z" in e.text(id))
            assertEquals(ObjectState.PENDING, e.obj(id)!!.state)
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertEquals("\"uploaded-1\"", e.store.database.calendarObjectQueries.selectObjectById(id.value).executeAsOne().etag)
            assertEquals(2L, e.obj(id)!!.localVersion)
        }
    }

    @Test
    fun `undo of a move by gesture restores the old time`() = runTest {
        withEvents { e ->
            val original = singleIcs()
            val id = e.server(original)
            val token = e.service.moveEvent(e.ref(id), SeriesScope.ALL, e.berlin("2026-02-10T15:00", "2026-02-10T16:00")).token()
            assertTrue("DTSTART;TZID=Europe/Berlin:20260210T150000" in e.text(id))

            e.service.undo(token)

            assertEquals(original, e.text(id))
        }
    }

    @Test
    fun `undo of a change of one occurrence removes the override again`() = runTest {
        withEvents { e ->
            val original = seriesIcs()
            val id = e.server(original)
            val token = e.rename(id, SECOND, SeriesScope.THIS).token()
            assertTrue("RECURRENCE-ID" in e.text(id))

            e.service.undo(token)

            assertEquals(original, e.text(id))
        }
    }

    // ---- split ----

    @Test
    fun `undo of a split before the upload removes the new series and restores the old one`() = runTest {
        withEvents { e ->
            val original = seriesIcs()
            val old = e.local(original)
            val token = e.rename(old, SECOND, SeriesScope.THIS_AND_FOLLOWING).token()
            assertEquals(2, e.allObjects().size)

            assertEquals(SAVED, e.service.undo(token))

            assertEquals(listOf(old), e.allObjects())
            assertEquals(original, e.text(old))
            assertEquals(listOf(old to QueueOp.PUT), e.queue())
            assertEquals(6, e.visibleKeys(old).size)
        }
    }

    @Test
    fun `undo of a split after the upload restores the old series first and then deletes the new one`() = runTest {
        withEvents { e ->
            val original = seriesIcs()
            val old = e.server(original)
            val token = e.rename(old, SECOND, SeriesScope.THIS_AND_FOLLOWING).token()
            val created = e.allObjects().single { it != old }
            e.uploaded(created)
            e.uploaded(old)
            assertTrue(e.queue().isEmpty())

            assertEquals(SAVED, e.service.undo(token))

            assertTrue("RRULE:FREQ=WEEKLY;COUNT=6" in e.text(old) && "SUMMARY:Weekly" in e.text(old) && "UNTIL" !in e.text(old))
            assertTrue(e.obj(created)!!.deleted)
            assertEquals(listOf(old to QueueOp.PUT, created to QueueOp.DELETE), e.queue())
            assertEquals(emptyList(), e.visibleKeys(created))
            assertEquals(6, e.visibleKeys(old).size)
        }
    }

    // ---- change of the calendar ----

    @Test
    fun `undo of a calendar change before the upload lifts the tombstone and removes the copy`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            val original = singleIcs()
            val old = e.server(original)
            val form = e.service.fieldsForEdit(e.ref(old), SeriesScope.ALL)!!
            val token = e.service.updateEvent(e.ref(old), SeriesScope.ALL, form.copy(calendarId = target)).token()
            assertEquals(2, e.allObjects().size)

            assertEquals(SAVED, e.service.undo(token))

            assertEquals(listOf(old), e.allObjects())
            assertFalse(e.obj(old)!!.deleted)
            assertEquals(e.work, e.obj(old)!!.calendarId)
            assertEquals(original, e.text(old))
            assertEquals(listOf(old to QueueOp.PUT), e.queue())
            assertEquals(listOf(""), e.visibleKeys(old))
        }
    }

    @Test
    fun `undo of a calendar change after the upload creates the old object again and deletes the copy`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            val original = singleIcs()
            val old = e.server(original)
            val oldHref = e.obj(old)!!.href
            val form = e.service.fieldsForEdit(e.ref(old), SeriesScope.ALL)!!
            val token = e.service.updateEvent(e.ref(old), SeriesScope.ALL, form.copy(calendarId = target)).token()
            val copy = e.allObjects().single { it != old }
            e.uploaded(copy)
            e.deleteConfirmed(old)
            assertNull(e.obj(old))

            assertEquals(SAVED, e.service.undo(token))

            val again = e.store.database.calendarObjectQueries.selectObjectByHref(e.work.value, oldHref).executeAsOne().id.let(::ObjectId)
            assertEquals(original, e.text(again))
            assertEquals("single-1", e.obj(again)!!.uid)
            assertNull(e.store.database.calendarObjectQueries.selectObjectById(again.value).executeAsOne().etag)
            assertTrue(e.obj(copy)!!.deleted)
            assertEquals(listOf(again to QueueOp.PUT, copy to QueueOp.DELETE), e.queue())
            assertEquals(listOf(""), e.visibleKeys(again))
        }
    }

    // ---- delete ----

    @Test
    fun `undo of a delete whose tombstone was not sent lifts the tombstone`() = runTest {
        withEvents { e ->
            val original = singleIcs("single-1", ALARM_15)
            val id = e.server(original)
            val token = e.service.deleteEvent(e.ref(id), SeriesScope.ALL).token()
            assertTrue(e.obj(id)!!.deleted)

            assertEquals(SAVED, e.service.undo(token))

            assertFalse(e.obj(id)!!.deleted)
            assertEquals(original, e.text(id))
            assertEquals(ObjectState.PENDING, e.obj(id)!!.state)
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertEquals(listOf(""), e.visibleKeys(id))
        }
    }

    @Test
    fun `undo of a delete the server already has creates the event again with the same UID and address`() = runTest {
        withEvents { e ->
            val original = singleIcs("single-1", ALARM_15)
            val id = e.server(original)
            val href = e.obj(id)!!.href
            val token = e.service.deleteEvent(e.ref(id), SeriesScope.ALL).token()
            e.deleteConfirmed(id)
            assertNull(e.obj(id))

            assertEquals(SAVED, e.service.undo(token))

            val again = ObjectId(e.store.database.calendarObjectQueries.selectObjectByHref(e.work.value, href).executeAsOne().id)
            val row = e.store.database.calendarObjectQueries.selectObjectById(again.value).executeAsOne()
            assertEquals("single-1", row.uid)
            assertNull(row.etag)
            assertEquals(ObjectState.PENDING.name, row.state)
            assertEquals(original, e.text(again))
            assertEquals(listOf(again to QueueOp.PUT), e.queue())
            assertEquals(listOf(""), e.visibleKeys(again))
        }
    }

    @Test
    fun `undo of the delete of an object that was never sent creates it again at the same address`() = runTest {
        withEvents { e ->
            val original = singleIcs()
            val id = e.local(original)
            val href = e.obj(id)!!.href
            val token = e.service.deleteEvent(e.ref(id), SeriesScope.ALL).token()
            assertNull(e.obj(id))

            assertEquals(SAVED, e.service.undo(token))

            val again = ObjectId(e.store.database.calendarObjectQueries.selectObjectByHref(e.work.value, href).executeAsOne().id)
            assertEquals(original, e.text(again))
            assertEquals(listOf(again to QueueOp.PUT), e.queue())
        }
    }

    @Test
    fun `undo of the delete of one occurrence or of the following ones restores the series text`() = runTest {
        withEvents { e ->
            val original = seriesIcs()
            val one = e.server(original)
            val following = e.server(seriesIcs("s2"))
            val originalFollowing = e.text(following)

            val oneToken = e.service.deleteEvent(e.ref(one, SECOND), SeriesScope.THIS).token()
            val followingToken = e.service.deleteEvent(e.ref(following, SECOND), SeriesScope.THIS_AND_FOLLOWING).token()
            e.service.undo(followingToken)
            e.service.undo(oneToken)

            assertEquals(original, e.text(one))
            assertEquals(originalFollowing, e.text(following))
            assertEquals(6, e.visibleKeys(one).size)
            assertEquals(6, e.visibleKeys(following).size)
        }
    }

    // ---- tokens ----

    @Test
    fun `a token works once`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.rename(id).token()

            assertEquals(SAVED, e.service.undo(token))
            assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), e.service.undo(token))
        }
    }

    @Test
    fun `an unknown token and an expired token are refused and change nothing`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.rename(id).token()
            val renamed = e.text(id)
            e.clock.advance(EventService.UNDO_TTL.plusSeconds(1))

            assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), e.service.undo(UndoToken(9999)))
            assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), e.service.undo(token))
            assertEquals(renamed, e.text(id))
        }
    }

    @Test
    fun `an undo that cannot restore the old state is refused and changes nothing`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.service.deleteEvent(e.ref(id), SeriesScope.ALL).token()
            e.deleteConfirmed(id)
            e.store.removeCalendar(e.work)

            assertEquals(ChangeResult.Rejected(ChangeRejection.NOT_FOUND), e.service.undo(token))

            assertTrue(e.allObjects().isEmpty())
        }
    }

    @Test
    fun `an undo tells the reminders and requests a sync`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.rename(id).token()
            e.reminders.changedObjects.clear()
            e.syncRequests.clear()

            e.service.undo(token)

            assertEquals(listOf(id), e.reminders.changedObjects.flatten())
            assertEquals(listOf(SyncTrigger.LOCAL_CHANGE), e.syncRequests)
        }
    }

    @Test
    fun `a change without effect gives no token to undo`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val form = e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL)!!
            assertNull((e.service.updateEvent(e.ref(id), SeriesScope.ALL, form) as ChangeResult.Saved).undo)
        }
    }

    @Test
    fun `the registry keeps the newest tokens only and drops old ones`() {
        val registry = UndoRegistry(Duration.ofSeconds(8), maxEntries = 2)
        val t0 = Instant.parse("2026-01-15T10:00:00Z")
        val first = registry.add(emptyList(), t0)
        val second = registry.add(emptyList(), t0)
        val third = registry.add(emptyList(), t0)

        assertNull(registry.take(first, t0))
        assertNotNull(registry.take(second, t0.plusSeconds(8)))
        assertNull(registry.take(third, t0.plusSeconds(9)))
    }
}
