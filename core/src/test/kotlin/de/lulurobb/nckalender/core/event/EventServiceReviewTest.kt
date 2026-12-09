package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ALARM_1H = "BEGIN:VALARM\r\nACTION:DISPLAY\r\nDESCRIPTION:Reminder\r\nTRIGGER:-PT1H\r\nEND:VALARM"

private val NOT_FOUND = ChangeResult.Rejected(ChangeRejection.NOT_FOUND)
private val READ_ONLY = ChangeResult.Rejected(ChangeRejection.READ_ONLY)
private val NOT_ALLOWED = ChangeResult.Rejected(ChangeRejection.SCOPE_NOT_ALLOWED)

/** A weekly series whose second occurrence is an override that has no SUMMARY, DESCRIPTION or LOCATION of its own. */
private fun seriesWithBareOverride(): String =
    "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Test//Test//EN\r\n" +
        "BEGIN:VEVENT\r\nUID:series-1\r\nDTSTAMP:20260101T000000Z\r\nSUMMARY:Weekly\r\nDTSTART;TZID=Europe/Berlin:20260105T100000\r\n" +
        "DTEND;TZID=Europe/Berlin:20260105T110000\r\nRRULE:FREQ=WEEKLY;COUNT=6\r\nEND:VEVENT\r\n" +
        "BEGIN:VEVENT\r\nUID:series-1\r\nDTSTAMP:20260101T000000Z\r\nRECURRENCE-ID;TZID=Europe/Berlin:20260112T100000\r\n" +
        "DTSTART;TZID=Europe/Berlin:20260112T110000\r\nDTEND;TZID=Europe/Berlin:20260112T120000\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"

private suspend fun EventEnv.rename(id: ObjectId, title: String, key: String = "", scope: SeriesScope = SeriesScope.ALL): ChangeResult {
    val form = service.fieldsForEdit(ref(id, key), scope)!!
    return service.updateEvent(ref(id, key), scope, form.copy(title = title))
}

/** M1: a change that arrived while the form was open is not reverted by saving it. */
class EventServiceMergeTest {

    @Test
    fun `a server change of the title while the form was open is kept when the user changes the location`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("single-1", "LOCATION:Old place"))
            val ref = e.ref(id)
            val form = e.service.fieldsForEdit(ref, SeriesScope.ALL)!!

            e.downloaded(id, eventIcs("single-1", "SUMMARY:Server title", "DTSTART;TZID=Europe/Berlin:20260210T100000", "DTEND;TZID=Europe/Berlin:20260210T110000", "LOCATION:Old place"))
            val result = e.service.updateEvent(ref, SeriesScope.ALL, form.copy(location = "New place"))

            assertTrue(result is ChangeResult.Saved)
            assertContains(e.text(id), "SUMMARY:Server title")
            assertContains(e.text(id), "LOCATION:New place")
        }
    }

    @Test
    fun `the field the user changed wins over a server change of the same field`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val ref = e.ref(id)
            val form = e.service.fieldsForEdit(ref, SeriesScope.ALL)!!
            e.downloaded(id, eventIcs("single-1", "SUMMARY:Server title", "DTSTART;TZID=Europe/Berlin:20260210T100000", "DTEND;TZID=Europe/Berlin:20260210T110000"))

            e.service.updateEvent(ref, SeriesScope.ALL, form.copy(title = "My title"))

            assertContains(e.text(id), "SUMMARY:My title")
        }
    }

    @Test
    fun `a server change of the time is kept when the user changes only the title`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val ref = e.ref(id)
            val form = e.service.fieldsForEdit(ref, SeriesScope.ALL)!!
            e.downloaded(id, eventIcs("single-1", "SUMMARY:Planning", "DTSTART;TZID=Europe/Berlin:20260210T140000", "DTEND;TZID=Europe/Berlin:20260210T150000"))

            e.service.updateEvent(ref, SeriesScope.ALL, form.copy(title = "Renamed"))

            assertContains(e.text(id), "DTSTART;TZID=Europe/Berlin:20260210T140000")
            assertContains(e.text(id), "SUMMARY:Renamed")
        }
    }

    @Test
    fun `reminders are merged a reminder the user removed is gone and one that arrived through the server stays`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("single-1", ALARM_15))
            val ref = e.ref(id)
            val form = e.service.fieldsForEdit(ref, SeriesScope.ALL)!!
            e.downloaded(id, singleIcs("single-1", ALARM_15, ALARM_1H))

            e.service.updateEvent(ref, SeriesScope.ALL, form.copy(reminders = emptyList()))

            assertFalse("TRIGGER:-PT15M" in e.text(id))
            assertContains(e.text(id), "TRIGGER:-PT1H")
        }
    }

    @Test
    fun `a reminder the user added is written next to the ones that are stored`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("single-1", ALARM_15))
            val ref = e.ref(id)
            val form = e.service.fieldsForEdit(ref, SeriesScope.ALL)!!
            e.downloaded(id, singleIcs("single-1", ALARM_15, ALARM_1H))

            e.service.updateEvent(ref, SeriesScope.ALL, form.copy(reminders = form.reminders + ReminderSpec.BeforeStart(5)))

            assertContains(e.text(id), "TRIGGER:-PT15M")
            assertContains(e.text(id), "TRIGGER:-PT1H")
            assertContains(e.text(id), "TRIGGER:-PT5M")
        }
    }

    @Test
    fun `without a remembered form the saved form counts as a whole`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("single-1", "LOCATION:Old place"))

            e.service.updateEvent(e.ref(id), SeriesScope.ALL, e.fields(title = "From the form", time = e.berlin("2026-02-10T10:00", "2026-02-10T11:00"), location = null))

            assertContains(e.text(id), "SUMMARY:From the form")
            assertFalse("LOCATION" in e.text(id))
        }
    }

    @Test
    fun `an override that inherits its text from the series gets no copy of it when another field changes`() = runTest {
        withEvents { e ->
            val id = e.server(seriesWithBareOverride())
            val ref = e.ref(id, SECOND)
            val form = e.service.fieldsForEdit(ref, SeriesScope.THIS)!!
            assertEquals("Weekly", form.title)

            e.service.updateEvent(ref, SeriesScope.THIS, form.copy(location = "Room 4"))

            val text = e.text(id)
            assertContains(text, "LOCATION:Room 4")
            assertEquals(1, Regex("SUMMARY:").findAll(text).count(), "only the series has a SUMMARY")
        }
    }

    @Test
    fun `forms of different scopes are remembered apart`() = runTest {
        withEvents { e ->
            val id = e.server(seriesIcs())
            val ref = e.ref(id, SECOND)
            val formThis = e.service.fieldsForEdit(ref, SeriesScope.THIS)!!
            e.service.fieldsForEdit(ref, SeriesScope.ALL)

            e.service.updateEvent(ref, SeriesScope.THIS, formThis.copy(title = "Only this"))

            assertContains(e.text(id), "SUMMARY:Only this")
        }
    }
}

/** M2, m3, m4, m7: an undo only goes on if the object is as the change left it. */
class EventServiceUndoGuardTest {

    @Test
    fun `undo after a server change of the object is refused and keeps the server version`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.rename(id, "Renamed").token()
            e.uploaded(id)
            val server = eventIcs("single-1", "SUMMARY:Changed elsewhere", "DTSTART;TZID=Europe/Berlin:20260210T100000", "DTEND;TZID=Europe/Berlin:20260210T110000")
            e.downloaded(id, server)

            assertEquals(NOT_FOUND, e.service.undo(token))

            assertEquals(server, e.text(id))
            assertTrue(e.queue().isEmpty())
        }
    }

    @Test
    fun `undo after a later edit is refused`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val first = e.rename(id, "First").token()
            e.rename(id, "Second")

            assertEquals(NOT_FOUND, e.service.undo(first))

            assertContains(e.text(id), "SUMMARY:Second")
        }
    }

    @Test
    fun `undo after a later delete does not revive the event`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.rename(id, "Renamed").token()
            e.service.deleteEvent(e.ref(id), SeriesScope.ALL)

            assertEquals(NOT_FOUND, e.service.undo(token))

            assertTrue(e.obj(id)!!.deleted)
            assertEquals(listOf(id to QueueOp.DELETE), e.queue())
        }
    }

    @Test
    fun `undo after the object was deleted on the server does not revive it`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.rename(id, "Renamed").token()
            e.uploaded(id)
            e.store.removeObject(id)

            assertEquals(NOT_FOUND, e.service.undo(token))

            assertTrue(e.allObjects().isEmpty())
        }
    }

    @Test
    fun `undo of a split is refused and changes nothing when the new series was edited meanwhile`() = runTest {
        withEvents { e ->
            val old = e.server(seriesIcs())
            val token = e.rename(old, "From now on", SECOND, SeriesScope.THIS_AND_FOLLOWING).token()
            val created = e.allObjects().single { it != old }
            e.rename(created, "Edited again", SECOND)
            val oldText = e.text(old)

            assertEquals(NOT_FOUND, e.service.undo(token))

            assertEquals(oldText, e.text(old))
            assertFalse(e.obj(created)!!.deleted)
            assertContains(e.text(created), "SUMMARY:Edited again")
        }
    }

    @Test
    fun `undo of a delete is refused when the tombstone was resolved in the meantime`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.service.deleteEvent(e.ref(id), SeriesScope.ALL).token()
            // The user took the server version: the object is back, with a new version.
            e.store.replaceFromServer(id, "single-1", de.lulurobb.nckalender.model.ComponentType.VEVENT, "\"s\"", singleIcs(), de.lulurobb.nckalender.core.store.ObjectDerived(), e.clock.now(), de.lulurobb.nckalender.core.store.ReplaceGuard.Unconditional)

            assertEquals(NOT_FOUND, e.service.undo(token))

            assertEquals(ObjectState.CLEAN, e.obj(id)!!.state)
            assertTrue(e.queue().isEmpty())
        }
    }

    @Test
    fun `undo of a delete of an object that was recreated at its address meanwhile is refused`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val href = e.obj(id)!!.href
            val token = e.service.deleteEvent(e.ref(id), SeriesScope.ALL).token()
            e.deleteConfirmed(id)
            // Another event now lives at that address.
            e.store.insertServerObject(e.work, href, "other", de.lulurobb.nckalender.model.ComponentType.VEVENT, "\"e\"", singleIcs("other"), de.lulurobb.nckalender.core.store.ObjectDerived(), e.clock.now())

            assertEquals(NOT_FOUND, e.service.undo(token))

            assertEquals(1, e.allObjects().size)
        }
    }

    @Test
    fun `an undo after a right was revoked is refused`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.rename(id, "Renamed").token()
            e.setRights(e.work, canCreate = true, canModify = false, canDelete = true)

            assertEquals(READ_ONLY, e.service.undo(token))

            assertContains(e.text(id), "SUMMARY:Renamed")
        }
    }

    @Test
    fun `undo of a delete is refused when the right to change was revoked`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.service.deleteEvent(e.ref(id), SeriesScope.ALL).token()
            e.setRights(e.work, canCreate = true, canModify = false, canDelete = true)

            assertEquals(READ_ONLY, e.service.undo(token))

            assertTrue(e.obj(id)!!.deleted)
        }
    }

    @Test
    fun `undo of a split is refused when deleting the new series is not allowed any more`() = runTest {
        withEvents { e ->
            val old = e.local(seriesIcs())
            val token = e.rename(old, "From now on", SECOND, SeriesScope.THIS_AND_FOLLOWING).token()
            e.setRights(e.work, canCreate = true, canModify = true, canDelete = false)

            assertEquals(READ_ONLY, e.service.undo(token))

            assertEquals(2, e.allObjects().size)
        }
    }

    @Test
    fun `undo of an uploaded change gives the old text a higher SEQUENCE and a new DTSTAMP`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.service.moveEvent(e.ref(id), SeriesScope.ALL, e.berlin("2026-02-10T15:00", "2026-02-10T16:00")).token()
            assertContains(e.text(id), "SEQUENCE:1")
            e.uploaded(id)
            e.clock.advance(java.time.Duration.ofSeconds(5))

            assertEquals(ChangeResult.Saved(null), e.service.undo(token))

            val text = e.text(id)
            assertContains(text, "DTSTART;TZID=Europe/Berlin:20260210T100000")
            assertContains(text, "SEQUENCE:2")
            assertContains(text, "DTSTAMP:20260115T100005Z")
            assertContains(text, "LAST-MODIFIED:20260115T100005Z")
        }
    }

    @Test
    fun `undo of a change that was not uploaded restores the old text exactly`() = runTest {
        withEvents { e ->
            val original = singleIcs("single-1", "SEQUENCE:4")
            val id = e.server(original)
            val token = e.service.moveEvent(e.ref(id), SeriesScope.ALL, e.berlin("2026-02-10T15:00", "2026-02-10T16:00")).token()
            assertContains(e.text(id), "SEQUENCE:5")

            e.service.undo(token)

            assertEquals(original, e.text(id))
        }
    }

    @Test
    fun `a failing transaction of an undo leaves the token usable`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.rename(id, "Renamed").token()
            e.failWrites = true

            assertFailsWith<IllegalStateException> { e.service.undo(token) }
            e.failWrites = false

            assertContains(e.text(id), "SUMMARY:Renamed")
            assertEquals(ChangeResult.Saved(null), e.service.undo(token))
            assertContains(e.text(id), "SUMMARY:Planning")
        }
    }

    @Test
    fun `a change that failed to commit has no token`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            e.failWrites = true

            assertFailsWith<IllegalStateException> { e.rename(id, "Renamed") }
            e.failWrites = false

            assertContains(e.text(id), "SUMMARY:Planning")
            assertEquals(NOT_FOUND, e.service.undo(UndoToken(1)))
            assertTrue(e.queue().isEmpty())
        }
    }

    @Test
    fun `a refused undo uses the token up`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            val token = e.rename(id, "First").token()
            e.rename(id, "Second")

            assertEquals(NOT_FOUND, e.service.undo(token))
            assertEquals(NOT_FOUND, e.service.undo(token))
        }
    }

    @Test
    fun `a failing reminder hook or sync request does not turn a saved change or an undo into a failure`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            e.failHooks = true

            val saved = e.rename(id, "Renamed")
            val token = saved.token()
            assertEquals(ChangeResult.Saved(null), e.service.undo(token))
            assertContains(e.text(id), "SUMMARY:Planning")
        }
    }

    // ---- delete states ----

    @Test
    fun `undo of a delete whose tombstone was in conflict keeps the conflict and remembers a PUT`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            e.rename(id, "Mine")
            e.makeConflict(id)
            val token = e.service.deleteEvent(e.ref(id), SeriesScope.ALL).token()
            assertTrue(e.obj(id)!!.deleted)
            assertEquals(ObjectState.CONFLICT, e.obj(id)!!.state)

            assertEquals(ChangeResult.Saved(null), e.service.undo(token))

            assertFalse(e.obj(id)!!.deleted)
            assertEquals(ObjectState.CONFLICT, e.obj(id)!!.state)
            assertEquals(QueueOp.PUT, e.store.conflict(id)!!.localOp)
            assertContains(e.text(id), "SUMMARY:Mine")
        }
    }

    @Test
    fun `undo of a delete whose object was rejected by the server makes it pending again`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs())
            e.rename(id, "Mine")
            e.db.calendarObjectQueries.markObjectRejectedIfVersion(400, id.value, e.obj(id)!!.localVersion)
            assertEquals(ObjectState.REJECTED, e.obj(id)!!.state)
            val token = e.service.deleteEvent(e.ref(id), SeriesScope.ALL).token()

            assertEquals(ChangeResult.Saved(null), e.service.undo(token))

            assertFalse(e.obj(id)!!.deleted)
            assertEquals(ObjectState.PENDING, e.obj(id)!!.state)
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertContains(e.text(id), "SUMMARY:Mine")
        }
    }
}

/** M3, m1: two objects with one UID in a calendar, objects in conflict. */
class EventServiceMoveGuardTest {

    @Test
    fun `a calendar change onto a calendar that already holds the UID is refused`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            e.server(singleIcs("single-1"), target)
            val old = e.server(singleIcs("single-1"))
            val form = e.service.fieldsForEdit(e.ref(old), SeriesScope.ALL)!!

            val result = e.service.updateEvent(e.ref(old), SeriesScope.ALL, form.copy(calendarId = target))

            assertEquals(NOT_ALLOWED, result)
            assertEquals(2, e.allObjects().size)
            assertTrue(e.queue().isEmpty())
        }
    }

    @Test
    fun `a calendar change onto a calendar that holds the UID as a tombstone is refused`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            val gone = e.server(singleIcs("single-1"), target)
            e.service.deleteEvent(e.ref(gone), SeriesScope.ALL)
            val old = e.server(singleIcs("single-1"))
            val form = e.service.fieldsForEdit(e.ref(old), SeriesScope.ALL)!!

            assertEquals(NOT_ALLOWED, e.service.updateEvent(e.ref(old), SeriesScope.ALL, form.copy(calendarId = target)))
            assertEquals(listOf(gone to QueueOp.DELETE), e.queue())
        }
    }

    @Test
    fun `moving an event there and back while offline is refused on the way back`() = runTest {
        withEvents { e ->
            val other = e.calendar("private")
            val first = e.server(singleIcs("single-1"))
            val form = e.service.fieldsForEdit(e.ref(first), SeriesScope.ALL)!!
            e.service.updateEvent(e.ref(first), SeriesScope.ALL, form.copy(calendarId = other))
            val copy = e.allObjects().single { it != first }
            val back = e.service.fieldsForEdit(e.ref(copy), SeriesScope.ALL)!!

            // The first object is still a tombstone in the work calendar: a second object with the UID would block both.
            assertEquals(NOT_ALLOWED, e.service.updateEvent(e.ref(copy), SeriesScope.ALL, back.copy(calendarId = e.work)))
            assertEquals(2, e.allObjects().size)
        }
    }

    @Test
    fun `a calendar change into a hidden calendar is refused`() = runTest {
        withEvents { e ->
            val hidden = e.calendar("hidden")
            e.hide(hidden)
            val old = e.server(singleIcs())
            val form = e.service.fieldsForEdit(e.ref(old), SeriesScope.ALL)!!

            assertEquals(READ_ONLY, e.service.updateEvent(e.ref(old), SeriesScope.ALL, form.copy(calendarId = hidden)))
            assertEquals(listOf(old), e.allObjects())
        }
    }

    @Test
    fun `a split while the old object is in conflict is refused`() = runTest {
        withEvents { e ->
            val old = e.server(seriesIcs())
            e.rename(old, "Edited", SECOND)
            e.makeConflict(old)
            val form = e.service.fieldsForEdit(e.ref(old, SECOND), SeriesScope.THIS_AND_FOLLOWING)!!

            val result = e.service.updateEvent(e.ref(old, SECOND), SeriesScope.THIS_AND_FOLLOWING, form.copy(title = "From now on"))

            assertEquals(NOT_ALLOWED, result)
            assertEquals(listOf(old), e.allObjects())
        }
    }

    @Test
    fun `a calendar change while the old object is in conflict is refused`() = runTest {
        withEvents { e ->
            val target = e.calendar("private")
            val old = e.server(singleIcs())
            e.rename(old, "Edited")
            e.makeConflict(old)
            val form = e.service.fieldsForEdit(e.ref(old), SeriesScope.ALL)!!

            assertEquals(NOT_ALLOWED, e.service.updateEvent(e.ref(old), SeriesScope.ALL, form.copy(calendarId = target)))
            assertEquals(listOf(old), e.allObjects())
        }
    }

    @Test
    fun `an ordinary change while the object is in conflict is still stored`() = runTest {
        withEvents { e ->
            val old = e.server(singleIcs())
            e.rename(old, "Edited")
            e.makeConflict(old)

            assertTrue(e.rename(old, "Edited again") is ChangeResult.Saved)

            assertEquals(ObjectState.CONFLICT, e.obj(old)!!.state)
        }
    }
}

/** m13: scopes for the purpose, unknown addresses. */
class EventServiceScopeIntentTest {

    @Test
    fun `a calendar that allows deleting but not changing offers no scope for a change and all for a delete`() = runTest {
        withEvents { e ->
            val deleteOnly = e.calendar("deleteonly", canModify = false)
            val id = e.server(seriesIcs(), deleteOnly)
            val ref = e.ref(id, SECOND)

            assertTrue(e.service.allowedScopes(ref, dayShift = false, intent = ScopeIntent.EDIT).isEmpty())
            // A partial delete of a series is a change: only the whole object can be deleted here.
            assertEquals(setOf(SeriesScope.ALL), e.service.allowedScopes(ref, dayShift = false, intent = ScopeIntent.DELETE))
        }
    }

    @Test
    fun `a calendar that allows changing but not deleting offers no scope for a delete`() = runTest {
        withEvents { e ->
            val noDelete = e.calendar("nodelete", canDelete = false)
            val id = e.server(seriesIcs(), noDelete)
            val ref = e.ref(id, SECOND)

            assertTrue(e.service.allowedScopes(ref, dayShift = false, intent = ScopeIntent.DELETE).isEmpty())
            assertEquals(SeriesScope.entries.toSet(), e.service.allowedScopes(ref, dayShift = false, intent = ScopeIntent.EDIT))
        }
    }

    @Test
    fun `a day shift does not limit the scopes of a delete`() = runTest {
        withEvents { e ->
            val custom = e.server(seriesIcs("custom-1", "FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=1;COUNT=6"))
            val ref = e.ref(custom, "20260105T100000")

            assertEquals(setOf(SeriesScope.THIS), e.service.allowedScopes(ref, dayShift = true))
            assertEquals(SeriesScope.entries.toSet(), e.service.allowedScopes(ref, dayShift = true, intent = ScopeIntent.DELETE))
        }
    }

    @Test
    fun `while the account has no addresses an event with an organizer and attendees is read-only`() = runTest {
        withEvents { e ->
            e.account()
            val invited = e.server(singleIcs("inv-1", "ORGANIZER:mailto:boss@example.org", "ATTENDEE:mailto:guest@example.org"))
            val ref = e.ref(invited)

            assertNull(e.service.fieldsForEdit(ref, SeriesScope.ALL))
            assertEquals(READ_ONLY, e.service.updateEvent(ref, SeriesScope.ALL, e.fields(title = "X")))
            assertEquals(READ_ONLY, e.service.moveEvent(ref, SeriesScope.ALL, e.berlin("2026-02-10T12:00", "2026-02-10T13:00")))
            assertEquals(READ_ONLY, e.service.deleteEvent(ref, SeriesScope.ALL))
            assertTrue(e.service.allowedScopes(ref, dayShift = false).isEmpty())
            assertFalse(e.obj(invited)!!.deleted)
        }
    }

    @Test
    fun `while the account has no addresses an event without attendees can be changed`() = runTest {
        withEvents { e ->
            e.account()
            val plain = e.server(singleIcs("plain-1", "ORGANIZER:mailto:me@example.org"))

            assertNotNull(e.service.fieldsForEdit(e.ref(plain), SeriesScope.ALL))
            assertTrue(e.rename(plain, "Renamed") is ChangeResult.Saved)
        }
    }

    @Test
    fun `with the addresses known an event of the user with attendees stays editable`() = runTest {
        withEvents { e ->
            val own = e.server(singleIcs("own-1", "ORGANIZER:$ME", "ATTENDEE:mailto:guest@example.org"))

            assertTrue(e.rename(own, "Renamed") is ChangeResult.Saved)
        }
    }

    @Test
    fun `a time of an all-day event is moved without a default reminder`() = runTest {
        withEvents { e ->
            val allDay = eventIcs("day-1", "SUMMARY:Holiday", "DTSTART;VALUE=DATE:20260210", "DTEND;VALUE=DATE:20260211")
            val id = e.server(allDay)

            e.service.moveEvent(e.ref(id), SeriesScope.ALL, EventTime.AllDay(java.time.LocalDate.of(2026, 2, 12), java.time.LocalDate.of(2026, 2, 12)))

            assertContains(e.text(id), "DTSTART;VALUE=DATE:20260212")
            assertFalse("VALARM" in e.text(id))
        }
    }
}
