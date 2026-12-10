package de.lulurobb.nckalender.core.importing

import de.lulurobb.nckalender.core.event.ALARM_15
import de.lulurobb.nckalender.core.event.ME
import de.lulurobb.nckalender.core.event.EventEnv
import de.lulurobb.nckalender.core.event.berlinInstant
import de.lulurobb.nckalender.core.event.eventIcs
import de.lulurobb.nckalender.core.event.withEvents
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.importing.ImportProblem
import de.lulurobb.nckalender.model.importing.ImportResult
import de.lulurobb.nckalender.model.importing.ImportTarget
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A VEVENT block of an import file. */
private fun fileEvent(uid: String, vararg lines: String): String =
    "BEGIN:VEVENT\r\nUID:$uid\r\nDTSTAMP:20260101T000000Z\r\n" + lines.joinToString("\r\n", postfix = "\r\n") + "END:VEVENT\r\n"

/** An .ics file as another program writes it. */
private fun file(vararg blocks: String, method: String? = null): String =
    "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Other//Other//EN\r\n" + method?.let { "METHOD:$it\r\n" }.orEmpty() + blocks.joinToString("") + "END:VCALENDAR\r\n"

private fun party(uid: String = "party-1", vararg extra: String): String =
    fileEvent(uid, "SUMMARY:Party", "DTSTART;TZID=Europe/Berlin:20260310T090000", "DTEND;TZID=Europe/Berlin:20260310T100000", *extra)

/** IM-01 to IM-05, 6.11, 10.1: import sessions, preview, the target rule and commit. */
class ImportServiceTest {

    private fun EventEnv.copies(uid: String) = store.database.calendarObjectQueries.objectsByUid(uid).executeAsList()

    @Test
    fun `a new event is shown as new and imported into the chosen calendar with a PUT`() = runTest {
        withEvents { e ->
            val chosen = e.calendar("private")

            val preview = e.importer.preview(file(party()), "party.ics", chosen)

            assertNull(preview.problem)
            assertEquals("party.ics", preview.fileName)
            val item = preview.items.single()
            assertEquals(0, item.index)
            assertEquals("Party", item.title)
            assertEquals(EventTime.Timed(berlinInstant("2026-03-10T09:00"), berlinInstant("2026-03-10T10:00"), "Europe/Berlin"), item.time)
            assertEquals(ImportTarget.New, item.target)
            assertTrue(e.allObjects().isEmpty())

            val result = e.importer.commit(preview.sessionId, chosen)

            assertEquals(ImportResult(created = 1, updated = 0), result)
            val id = e.allObjects().single()
            val row = e.store.database.calendarObjectQueries.selectObjectById(id.value).executeAsOne()
            assertEquals(chosen.value, row.calendar_id)
            assertEquals("party-1", row.uid)
            assertEquals("/cal/private/imported-1.ics", row.href)
            assertContains(e.text(id), "SUMMARY:Party")
            assertEquals(ObjectState.PENDING, e.obj(id)!!.state)
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertEquals(listOf(""), e.visibleKeys(id))
            assertEquals(listOf(id), e.reminders.changedObjects.flatten())
            assertEquals(listOf(SyncTrigger.LOCAL_CHANGE), e.syncRequests)
        }
    }

    @Test
    fun `an event without alarms stays without alarms because an import gets no default reminder`() = runTest {
        withEvents { e ->
            // The default reminder of ES-05 is on (15 minutes); only events the user creates get it (8.7).
            assertFalse(e.service.defaultReminders(allDay = false).isEmpty())
            val preview = e.importer.preview(file(party()), null, e.work)

            e.importer.commit(preview.sessionId, e.work)

            assertFalse("VALARM" in e.text(e.allObjects().single()))
        }
    }

    @Test
    fun `an event with an alarm of its own keeps it`() = runTest {
        withEvents { e ->
            val alarm = "BEGIN:VALARM\r\nACTION:DISPLAY\r\nDESCRIPTION:x\r\nTRIGGER:-PT30M\r\nEND:VALARM"
            val preview = e.importer.preview(file(party("party-1", alarm)), null, e.work)

            e.importer.commit(preview.sessionId, e.work)

            assertContains(e.text(e.allObjects().single()), "TRIGGER:-PT30M")
        }
    }

    // ---- target rule ----

    @Test
    fun `an event that exists in the chosen calendar is shown as update and replaced there`() = runTest {
        withEvents { e ->
            val stored = e.server(eventIcs("party-1", "SUMMARY:Old title", "DTSTART;TZID=Europe/Berlin:20260310T080000", "DTEND;TZID=Europe/Berlin:20260310T090000", ALARM_15))

            val preview = e.importer.preview(file(party()), null, e.work)
            assertEquals(ImportTarget.Update(stored, e.work), preview.items.single().target)
            val result = e.importer.commit(preview.sessionId, e.work)

            assertEquals(ImportResult(created = 0, updated = 1), result)
            assertEquals(listOf(stored), e.allObjects())
            assertContains(e.text(stored), "SUMMARY:Party")
            assertContains(e.text(stored), "DTSTART;TZID=Europe/Berlin:20260310T090000")
            // The local alarm stays because the file has none.
            assertContains(e.text(stored), "TRIGGER:-PT15M")
            assertEquals(listOf(stored to QueueOp.PUT), e.queue())
            assertEquals(listOf(stored), e.reminders.changedObjects.flatten())
        }
    }

    @Test
    fun `an event that exists in another writable calendar is updated there and not created again`() = runTest {
        withEvents { e ->
            val chosen = e.calendar("private")
            val stored = e.server(eventIcs("party-1", "SUMMARY:Old title", "DTSTART;TZID=Europe/Berlin:20260310T080000", "DTEND;TZID=Europe/Berlin:20260310T090000"), e.work)

            val preview = e.importer.preview(file(party()), null, chosen)
            assertEquals(ImportTarget.Update(stored, e.work), preview.items.single().target)
            val result = e.importer.commit(preview.sessionId, chosen)

            assertEquals(ImportResult(created = 0, updated = 1), result)
            assertEquals(1, e.copies("party-1").size)
            assertContains(e.text(stored), "SUMMARY:Party")
            assertEquals(e.work, e.obj(stored)!!.calendarId)
        }
    }

    @Test
    fun `an event that exists only in a read-only calendar is created new in the chosen calendar`() = runTest {
        withEvents { e ->
            val readOnly = e.readOnlyCalendar("shared")
            val chosen = e.calendar("private")
            val copy = e.server(eventIcs("party-1", "SUMMARY:Shared copy", "DTSTART;TZID=Europe/Berlin:20260310T080000", "DTEND;TZID=Europe/Berlin:20260310T090000"), readOnly)
            val before = e.text(copy)

            val preview = e.importer.preview(file(party()), null, chosen)
            assertEquals(ImportTarget.New, preview.items.single().target)
            val result = e.importer.commit(preview.sessionId, chosen)

            assertEquals(ImportResult(created = 1, updated = 0), result)
            assertEquals(2, e.copies("party-1").size)
            assertEquals(before, e.text(copy))
            assertEquals(listOf(e.allObjects().single { it != copy } to QueueOp.PUT), e.queue())
        }
    }

    @Test
    fun `the copy in the chosen calendar wins over copies in other calendars`() = runTest {
        withEvents { e ->
            val chosen = e.calendar("private")
            val inWork = e.server(party().toIcs("Work copy"), e.work)
            val inChosen = e.server(party().toIcs("Private copy"), chosen)

            val preview = e.importer.preview(file(party()), null, chosen)

            assertEquals(ImportTarget.Update(inChosen, chosen), preview.items.single().target)
            assertNotNull(inWork)
        }
    }

    @Test
    fun `without a copy in the chosen calendar the first writable copy in calendar order is updated`() = runTest {
        withEvents { e ->
            val chosen = e.calendar("private", sortOrder = 9)
            val second = e.calendar("second", sortOrder = 5)
            val first = e.calendar("first", sortOrder = 2)
            // Created in the opposite order of the calendars.
            e.server(party().toIcs("In second"), second)
            val inFirst = e.server(party().toIcs("In first"), first)

            val preview = e.importer.preview(file(party()), null, chosen)

            assertEquals(ImportTarget.Update(inFirst, first), preview.items.single().target)
        }
    }

    @Test
    fun `choosing another calendar chip computes the targets again`() = runTest {
        withEvents { e ->
            val other = e.calendar("private")
            val inWork = e.server(party().toIcs("Work copy"), e.work)
            val inOther = e.server(party().toIcs("Other copy"), other)

            val first = e.importer.preview(file(party()), "p.ics", e.work)
            assertEquals(ImportTarget.Update(inWork, e.work), first.items.single().target)

            val second = e.importer.retarget(first.sessionId, other)

            assertEquals(first.sessionId, second.sessionId)
            assertEquals("p.ics", second.fileName)
            assertEquals(ImportTarget.Update(inOther, other), second.items.single().target)
            assertTrue(e.queue().isEmpty())
        }
    }

    @Test
    fun `without a chosen calendar the preselected one of the form is used`() = runTest {
        withEvents { e ->
            e.calendar("private")
            val inWork = e.server(party().toIcs("Work copy"), e.work)

            val preview = e.importer.preview(file(party()), null, null)

            assertEquals(ImportTarget.Update(inWork, e.work), preview.items.single().target)
        }
    }

    // ---- versions ----

    @Test
    fun `an older version of the event does not replace the stored one`() = runTest {
        withEvents { e ->
            val stored = e.server(eventIcs("party-1", "SUMMARY:Newer", "SEQUENCE:3", "DTSTART;TZID=Europe/Berlin:20260310T080000", "DTEND;TZID=Europe/Berlin:20260310T090000"))
            val before = e.text(stored)

            val preview = e.importer.preview(file(party("party-1", "SEQUENCE:1")), null, e.work)
            val result = e.importer.commit(preview.sessionId, e.work)

            assertEquals(1, preview.olderSkipped)
            assertEquals(ImportResult(created = 0, updated = 0, olderSkipped = 1), result)
            assertEquals(before, e.text(stored))
            assertTrue(e.queue().isEmpty())
            assertTrue(e.syncRequests.isEmpty())
        }
    }

    @Test
    fun `the same content writes nothing and queues nothing`() = runTest {
        withEvents { e ->
            val first = e.importer.preview(file(party()), null, e.work)
            e.importer.commit(first.sessionId, e.work)
            val id = e.allObjects().single()
            e.uploaded(id)
            e.syncRequests.clear()

            val again = e.importer.preview(file(party()), null, e.work)
            assertEquals(ImportTarget.Update(id, e.work), again.items.single().target)
            val result = e.importer.commit(again.sessionId, e.work)

            assertEquals(ImportResult(created = 0, updated = 1), result)
            assertTrue(e.queue().isEmpty())
            assertEquals(ObjectState.CLEAN, e.obj(id)!!.state)
            assertTrue(e.syncRequests.isEmpty())
        }
    }

    // ---- invitations ----

    @Test
    fun `an invitation from someone else sets suppress scheduling and is read-only afterwards`() = runTest {
        withEvents { e ->
            val invite = party("invite-1", "ORGANIZER:mailto:boss@example.org", "ATTENDEE;PARTSTAT=NEEDS-ACTION:$ME")
            val own = party("own-1", "ORGANIZER:$ME", "ATTENDEE:mailto:guest@example.org")
            val plain = party("plain-1")

            val preview = e.importer.preview(file(invite, own, plain), null, e.work)
            e.importer.commit(preview.sessionId, e.work)

            val flags = listOf("invite-1", "own-1", "plain-1").associateWith { uid -> e.obj(ObjectId(e.copies(uid).single().id))!!.suppressScheduling }
            assertEquals(mapOf("invite-1" to true, "own-1" to false, "plain-1" to false), flags)
            val inviteId = ObjectId(e.copies("invite-1").single().id)
            assertTrue(e.obj(inviteId)!!.derived.isInvitation)
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.deleteEvent(e.ref(inviteId), SeriesScope.ALL))
        }
    }

    // ---- file ----

    @Test
    fun `several events are imported in the order of the file`() = runTest {
        withEvents { e ->
            val preview = e.importer.preview(file(party("a"), party("b"), party("c")), null, e.work)
            assertEquals(listOf(0, 1, 2), preview.items.map { it.index })

            val result = e.importer.commit(preview.sessionId, e.work)

            assertEquals(ImportResult(created = 3, updated = 0), result)
            val order = e.queue().map { e.obj(it.first)!!.uid }
            assertEquals(listOf("a", "b", "c"), order)
        }
    }

    @Test
    fun `a file with tasks counts them and a file without events gives a problem`() = runTest {
        withEvents { e ->
            val todo = "BEGIN:VTODO\r\nUID:t1\r\nSUMMARY:Task\r\nEND:VTODO\r\n"
            val mixed = e.importer.preview(file(party(), todo), null, e.work)
            assertEquals(1, mixed.items.size)
            assertEquals(1, mixed.skippedTasks)

            val none = e.importer.preview(file(todo), null, e.work)
            assertTrue(none.items.isEmpty())
            assertEquals(ImportProblem.NO_EVENTS, none.problem)
            assertEquals(1, none.skippedTasks)

            val reply = e.importer.preview(file(party(), method = "REPLY"), null, e.work)
            assertEquals(ImportProblem.NO_EVENTS, reply.problem)
        }
    }

    @Test
    fun `a file that is not a calendar gives a problem and imports nothing`() = runTest {
        withEvents { e ->
            val preview = e.importer.preview("this is not a calendar", null, e.work)
            assertTrue(preview.items.isEmpty())
            assertNotNull(preview.problem)
            assertEquals(0L, preview.sessionId, "a file with a problem gets no session")
            assertEquals(ImportResult(0, 0), e.importer.commit(preview.sessionId, e.work))
            assertTrue(e.allObjects().isEmpty())
        }
    }

    @Test
    fun `the bytes of a file are read as UTF-8`() = runTest {
        withEvents { e ->
            val text = file(fileEvent("b-1", "SUMMARY:Büro", "DTSTART;VALUE=DATE:20260310"))
            val preview = e.importer.preview(text.toByteArray(Charsets.UTF_8), null, e.work)

            assertEquals("Büro", preview.items.single().title)
            assertEquals(EventTime.AllDay(java.time.LocalDate.of(2026, 3, 10), java.time.LocalDate.of(2026, 3, 10)), preview.items.single().time)
        }
    }

    // ---- sessions and rights ----

    @Test
    fun `a session ends with the import and an unknown session imports nothing`() = runTest {
        withEvents { e ->
            val preview = e.importer.preview(file(party()), null, e.work)
            assertEquals(ImportResult(0, 0), e.importer.commit(preview.sessionId + 100, e.work))

            assertEquals(ImportResult(1, 0), e.importer.commit(preview.sessionId, e.work))
            assertEquals(ImportResult(1, 0), e.importer.commit(preview.sessionId, e.work))
            assertEquals(ImportProblem.SESSION_GONE, e.importer.retarget(preview.sessionId, e.work).problem)
            assertEquals(1, e.allObjects().size)
        }
    }

    @Test
    fun `cancel drops the session and the oldest session goes when too many are open`() = runTest {
        withEvents { e ->
            val cancelled = e.importer.preview(file(party("c")), null, e.work)
            e.importer.cancel(cancelled.sessionId)
            assertEquals(ImportResult(0, 0), e.importer.commit(cancelled.sessionId, e.work))

            val sessions = (1..5).map { e.importer.preview(file(party("s$it")), null, e.work).sessionId }
            assertEquals(ImportProblem.SESSION_GONE, e.importer.retarget(sessions.first(), e.work).problem)
            assertNull(e.importer.retarget(sessions.last(), e.work).problem)
        }
    }

    @Test
    fun `a calendar that does not take new events gets nothing`() = runTest {
        withEvents { e ->
            val readOnly = e.readOnlyCalendar("shared")
            val preview = e.importer.preview(file(party()), null, e.work)

            assertEquals(ImportResult(0, 0), e.importer.commit(preview.sessionId, readOnly))
            assertEquals(ImportResult(0, 0), e.importer.commit(preview.sessionId, CalendarId(999)))
            assertTrue(e.allObjects().isEmpty())
            assertTrue(e.syncRequests.isEmpty())
            // The session is still there: another calendar works.
            assertEquals(ImportResult(1, 0), e.importer.commit(preview.sessionId, e.work))
        }
    }

    @Test
    fun `the import does not change the calendar that is remembered as last used`() = runTest {
        withEvents { e ->
            val chosen = e.calendar("private")
            val preview = e.importer.preview(file(party()), null, chosen)
            e.importer.commit(preview.sessionId, chosen)

            assertNull(e.store.lastUsedCalendarHref())
        }
    }

    // ---- M3: a tombstone or a copy in the chosen calendar is never answered with a second object ----

    @Test
    fun `a tombstone in the chosen calendar is an update target and comes back as the same object`() = runTest {
        withEvents { e ->
            val stored = e.server(party().toIcs("Deleted copy"), e.work)
            e.service.deleteEvent(e.ref(stored), SeriesScope.ALL)
            assertTrue(e.obj(stored)!!.deleted)
            e.reminders.changedObjects.clear()

            val preview = e.importer.preview(file(party()), null, e.work)
            assertEquals(ImportTarget.Update(stored, e.work), preview.items.single().target)
            val result = e.importer.commit(preview.sessionId, e.work)

            assertEquals(ImportResult(created = 0, updated = 1), result)
            assertEquals(listOf(stored), e.allObjects())
            assertFalse(e.obj(stored)!!.deleted)
            assertContains(e.text(stored), "SUMMARY:Party")
            assertEquals(listOf(stored to QueueOp.PUT), e.queue())
            assertEquals(ObjectState.PENDING, e.obj(stored)!!.state)
            // The PUT goes out with the ETag of the object (If-Match), not as a create.
            assertEquals("\"etag-1\"", e.store.database.calendarObjectQueries.selectObjectById(stored.value).executeAsOne().etag)
            assertEquals(listOf(stored), e.reminders.changedObjects.flatten())
        }
    }

    @Test
    fun `a tombstone with the same content is lifted all the same`() = runTest {
        withEvents { e ->
            val first = e.importer.preview(file(party()), null, e.work)
            e.importer.commit(first.sessionId, e.work)
            val id = e.allObjects().single()
            e.uploaded(id)
            e.service.deleteEvent(e.ref(id), SeriesScope.ALL)
            assertTrue(e.obj(id)!!.deleted)

            val again = e.importer.preview(file(party()), null, e.work)
            val result = e.importer.commit(again.sessionId, e.work)

            assertEquals(ImportResult(created = 0, updated = 1), result)
            assertFalse(e.obj(id)!!.deleted)
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertEquals(1, e.allObjects().size)
        }
    }

    @Test
    fun `a tombstone in another calendar does not count`() = runTest {
        withEvents { e ->
            val chosen = e.calendar("private")
            val stored = e.server(party().toIcs("Deleted copy"), e.work)
            e.service.deleteEvent(e.ref(stored), SeriesScope.ALL)

            val preview = e.importer.preview(file(party()), null, chosen)

            assertEquals(ImportTarget.New, preview.items.single().target)
        }
    }

    @Test
    fun `a copy in the chosen calendar that cannot be changed is shown as update and never answered with a second object`() = runTest {
        withEvents { e ->
            val addOnly = e.calendar("addonly", canModify = false)
            val copy = e.server(party().toIcs("Locked copy"), addOnly)
            val before = e.text(copy)

            val preview = e.importer.preview(file(party()), null, addOnly)
            assertEquals(ImportTarget.Update(copy, addOnly), preview.items.single().target)
            val result = e.importer.commit(preview.sessionId, addOnly)

            assertEquals(ImportResult(0, 0), result)
            assertEquals(listOf(copy), e.allObjects())
            assertEquals(before, e.text(copy))
        }
    }

    // ---- m5, m12 ----

    @Test
    fun `an update with an invitation from someone else sets suppress scheduling on the stored object`() = runTest {
        withEvents { e ->
            val stored = e.server(eventIcs("invite-1", "SUMMARY:Old", "DTSTART;TZID=Europe/Berlin:20260310T080000", "DTEND;TZID=Europe/Berlin:20260310T090000"))
            assertFalse(e.obj(stored)!!.suppressScheduling)

            val invite = party("invite-1", "ORGANIZER:mailto:boss@example.org", "ATTENDEE;PARTSTAT=NEEDS-ACTION:$ME")
            val preview = e.importer.preview(file(invite), null, e.work)
            e.importer.commit(preview.sessionId, e.work)

            assertTrue(e.obj(stored)!!.suppressScheduling)
            assertContains(e.text(stored), "SUMMARY:Party")
        }
    }

    @Test
    fun `an update of an own event does not set suppress scheduling`() = runTest {
        withEvents { e ->
            val stored = e.server(eventIcs("own-1", "SUMMARY:Old", "DTSTART;TZID=Europe/Berlin:20260310T080000", "DTEND;TZID=Europe/Berlin:20260310T090000"))

            val own = party("own-1", "ORGANIZER:$ME", "ATTENDEE:mailto:guest@example.org")
            e.importer.commit(e.importer.preview(file(own), null, e.work).sessionId, e.work)

            assertFalse(e.obj(stored)!!.suppressScheduling)
        }
    }

    @Test
    fun `while the account has no addresses an imported event with attendees counts as an invitation`() = runTest {
        withEvents { e ->
            e.account()
            val withGuests = party("guests-1", "ORGANIZER:mailto:someone@example.org", "ATTENDEE:mailto:guest@example.org")
            val plain = party("plain-1")

            e.importer.commit(e.importer.preview(file(withGuests, plain), null, e.work).sessionId, e.work)

            assertTrue(e.obj(ObjectId(e.copies("guests-1").single().id))!!.suppressScheduling)
            assertFalse(e.obj(ObjectId(e.copies("plain-1").single().id))!!.suppressScheduling)
        }
    }

    @Test
    fun `a lost session gives its own problem and a file with a problem gets no session`() = runTest {
        withEvents { e ->
            assertEquals(ImportProblem.SESSION_GONE, e.importer.retarget(77, e.work).problem)

            val none = e.importer.preview(file(), null, e.work)
            assertEquals(ImportProblem.NO_EVENTS, none.problem)
            assertEquals(0L, none.sessionId)
        }
    }

    @Test
    fun `only two sessions are kept`() = runTest {
        withEvents { e ->
            val ids = (1..3).map { e.importer.preview(file(party("s$it")), null, e.work).sessionId }

            assertEquals(ImportProblem.SESSION_GONE, e.importer.retarget(ids[0], e.work).problem)
            assertNull(e.importer.retarget(ids[1], e.work).problem)
            assertNull(e.importer.retarget(ids[2], e.work).problem)
        }
    }

    @Test
    fun `a second commit of a session returns the first result and imports once`() = runTest {
        withEvents { e ->
            val preview = e.importer.preview(file(party("a"), party("b")), null, e.work)

            val first = e.importer.commit(preview.sessionId, e.work)
            val second = e.importer.commit(preview.sessionId, e.work)

            assertEquals(ImportResult(2, 0), first)
            assertEquals(first, second)
            assertEquals(2, e.allObjects().size)
            assertEquals(2, e.queue().size)
        }
    }

    @Test
    fun `two commits at the same time import once`() = runTest {
        withEvents { e ->
            val preview = e.importer.preview(file(party("a"), party("b")), null, e.work)

            val results = coroutineScope {
                listOf(async { e.importer.commit(preview.sessionId, e.work) }, async { e.importer.commit(preview.sessionId, e.work) }).awaitAll()
            }

            assertEquals(listOf(ImportResult(2, 0), ImportResult(2, 0)), results)
            assertEquals(2, e.allObjects().size)
        }
    }

    @Test
    fun `a commit that fails leaves nothing behind and the session stays`() = runTest {
        withEvents { e ->
            val preview = e.importer.preview(file(party("a"), party("b")), null, e.work)
            e.failWrites = true

            assertFailsWith<IllegalStateException> { e.importer.commit(preview.sessionId, e.work) }

            assertTrue(e.allObjects().isEmpty())
            assertTrue(e.queue().isEmpty())
            assertTrue(e.syncRequests.isEmpty())
            e.failWrites = false
            assertEquals(ImportResult(2, 0), e.importer.commit(preview.sessionId, e.work))
        }
    }

    @Test
    fun `a failing reminder hook or sync request does not turn a finished import into a failure`() = runTest {
        withEvents { e ->
            val preview = e.importer.preview(file(party()), null, e.work)
            e.failHooks = true

            assertEquals(ImportResult(1, 0), e.importer.commit(preview.sessionId, e.work))
            assertEquals(1, e.allObjects().size)
        }
    }

    @Test
    fun `the limit of the file size counts bytes`() = runTest {
        withEvents { e ->
            // 6 million characters are 12 million bytes in UTF-8.
            val text = "BEGIN:VCALENDAR\r\nX-FILL:" + "ä".repeat(6_000_000) + "\r\nEND:VCALENDAR\r\n"

            val preview = e.importer.preview(text, null, e.work)

            assertEquals(ImportProblem.TOO_LARGE, preview.problem)
            assertEquals(0L, preview.sessionId)
        }
    }

    @Test
    fun `updates need no calendar that takes new events`() = runTest {
        withEvents { e ->
            val stored = e.server(party().toIcs("Old title"), e.work)
            val readOnly = e.readOnlyCalendar("shared")

            val preview = e.importer.preview(file(party()), null, readOnly)
            // The copy lives in work, which allows changing: the read-only chip does not matter for an update.
            assertEquals(ImportTarget.Update(stored, e.work), preview.items.single().target)
            val result = e.importer.commit(preview.sessionId, readOnly)

            assertEquals(ImportResult(0, 1), result)
            assertContains(e.text(stored), "SUMMARY:Party")
        }
    }

    @Test
    fun `the preview counts the events whose stored copy is newer`() = runTest {
        withEvents { e ->
            e.server(eventIcs("old-1", "SUMMARY:Newer", "SEQUENCE:3", "DTSTART;TZID=Europe/Berlin:20260310T080000", "DTEND;TZID=Europe/Berlin:20260310T090000"))

            val preview = e.importer.preview(file(party("old-1", "SEQUENCE:1"), party("fresh-1")), null, e.work)

            assertEquals(1, preview.olderSkipped)
            assertEquals(2, preview.items.size)
        }
    }

    /** The event block [this] (written by [party]) again, with another title. */
    private fun String.toIcs(title: String): String {
        val uid = Regex("UID:(.*)\r\n").find(this)!!.groupValues[1]
        return eventIcs(uid, "SUMMARY:$title", "DTSTART;TZID=Europe/Berlin:20260310T080000", "DTEND;TZID=Europe/Berlin:20260310T090000")
    }
}
