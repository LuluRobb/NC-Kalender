package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.sync.DavClientFactory
import de.lulurobb.nckalender.core.sync.FakeDavServer
import de.lulurobb.nckalender.core.sync.HOME
import de.lulurobb.nckalender.core.sync.RecordingScheduler
import de.lulurobb.nckalender.core.sync.SyncCoordinator
import de.lulurobb.nckalender.core.sync.SyncEnv
import de.lulurobb.nckalender.core.sync.SyncGate
import de.lulurobb.nckalender.core.sync.event
import de.lulurobb.nckalender.core.sync.withSync
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarDeleteInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Calendar management against the server (KA-04, KA-05, KA-06, KA-08) on the fake server and a real database. */
class CalendarAdminServiceTest {

    private val march = Instant.parse("2026-03-01T00:00:00Z") to Instant.parse("2026-04-01T00:00:00Z")

    /** Records that every server call ran inside the gate. */
    private class RecordingGate : SyncGate {
        var inside = false
        var entered = 0
        override suspend fun <T> exclusive(block: suspend () -> T): T {
            entered++
            inside = true
            try {
                return block()
            } finally {
                inside = false
            }
        }
    }

    private class Admin(val env: SyncEnv, val service: CalendarAdminService, val gate: RecordingGate, val scheduler: RecordingScheduler)

    private fun SyncEnv.admin(): Admin {
        val gate = RecordingGate()
        val scheduler = RecordingScheduler()
        server.onCall = { name -> if (name.endsWith("Calendar")) assertTrue(gate.inside, "$name outside the gate") }
        val service = CalendarAdminService(
            store, accounts, auth, DavClientFactory { _, _, _ -> server }, connectivity, reminders, scheduler, gate, clock,
        )
        return Admin(this, service, gate, scheduler)
    }

    private fun SyncEnv.exists(href: String) = db.calendarQueries.selectCalendarByHref(href).executeAsOneOrNull() != null

    private fun SyncEnv.shared(): FakeDavServer.FakeCalendar {
        val team = server.calendar("team", "Team")
        team.ownerPrincipal = "/remote.php/dav/principals/users/other/"
        return team
    }

    // ---- create (KA-04) ----

    @Test
    fun `KA-04 create sends MKCALENDAR into the home and the calendar appears after the server confirmed`() = runTest {
        withSync { s ->
            s.run()
            val a = s.admin()

            val result = a.service.create("  Einkauf & Küche  ", 0xFF0082C9.toInt())

            assertEquals(CalendarActionResult.DONE, result)
            val href = HOME + "einkauf-kueche/"
            assertTrue("createCalendar:$href" in s.server.calls)
            val created = s.server.calendarList.getValue(href)
            assertEquals("Einkauf & Küche", created.displayName)
            assertEquals(0x0082C9, created.color, "alpha is not sent")
            val row = s.db.calendarQueries.selectCalendarByHref(href).executeAsOne()
            assertEquals("Einkauf & Küche", row.display_name)
            assertEquals(CalendarKind.OWN.name, row.kind)
            assertEquals(0xFF0082C9L, row.server_color)
            assertEquals(1, a.gate.entered)
        }
    }

    @Test
    fun `KA-04 a taken address gets a suffix, locally known addresses are skipped without a request`() = runTest {
        withSync { s ->
            s.server.calendar("einkauf", "Einkauf")
            s.run()
            s.server.reservedHrefs += HOME + "einkauf-2/"
            val a = s.admin()

            assertEquals(CalendarActionResult.DONE, a.service.create("Einkauf", 0x112233))

            val tried = s.server.calls.filter { it.startsWith("createCalendar:") }
            assertEquals(listOf("createCalendar:${HOME}einkauf-2/", "createCalendar:${HOME}einkauf-3/"), tried)
            assertTrue(s.exists(HOME + "einkauf-3/"))
        }
    }

    @Test
    fun `KA-04 no local row is written when the server refuses, and the list refresh does not count missing calendars`() = runTest {
        withSync { s ->
            s.run()
            val a = s.admin()
            s.server.failOn("createCalendar", RemoteFailure.Forbidden)

            assertEquals(CalendarActionResult.NO_PERMISSION, a.service.create("Neu", 0))
            assertEquals(1, s.db.calendarQueries.selectAllCalendars().executeAsList().size)

            s.server.hidden += s.work.href
            assertEquals(CalendarActionResult.DONE, a.service.create("Neu", 0))
            assertEquals(0L, s.row().missing_count, "the refresh after create never counts a calendar missing (M7)")
        }
    }

    @Test
    fun `KA-04 all attempts taken fails, a blank name fails without a request`() = runTest {
        withSync { s ->
            s.run()
            val a = s.admin()
            for (i in 1..CalendarAdminService.MAX_CREATE_ATTEMPTS) {
                s.server.reservedHrefs += HOME + (if (i == 1) "x" else "x-$i") + "/"
            }

            assertEquals(CalendarActionResult.FAILED, a.service.create("x", 0))
            assertEquals(CalendarAdminService.MAX_CREATE_ATTEMPTS, s.server.callCount("createCalendar"))
            assertEquals(CalendarActionResult.FAILED, a.service.create(" \t\n ", 0))
            assertEquals(CalendarAdminService.MAX_CREATE_ATTEMPTS, s.server.callCount("createCalendar"))
        }
    }

    @Test
    fun `KA-04 a failing list refresh after a created calendar is still DONE and asks for a sync`() = runTest {
        withSync { s ->
            s.run()
            val a = s.admin()
            s.server.failOn("calendars", RemoteFailure.ServerError(503))

            assertEquals(CalendarActionResult.DONE, a.service.create("Neu", 0))
            assertEquals(listOf(SyncTrigger.MANUAL), a.scheduler.requests)
            assertFalse(s.exists(HOME + "neu/"), "the next sync brings it")
        }
    }

    // ---- KA-06 ----

    @Test
    fun `KA-06 offline nothing is sent and nothing is queued`() = runTest {
        withSync { s ->
            s.run()
            val a = s.admin()
            s.connectivity.set(false)
            val id = s.calendarId()

            assertEquals(CalendarActionResult.OFFLINE, a.service.create("Neu", 0))
            assertEquals(CalendarActionResult.OFFLINE, a.service.rename(id, "Anders"))
            assertEquals(CalendarActionResult.OFFLINE, a.service.setServerColor(id, 0x123456))
            assertEquals(CalendarActionResult.OFFLINE, a.service.delete(id))

            assertTrue(s.server.calls.none { it.contains("Calendar") })
            assertEquals("Work", s.row().display_name)
            assertEquals(0L, s.db.pendingOpQueries.pendingCount().executeAsOne())
        }
    }

    @Test
    fun `KA-06 failures map to offline, no permission, not found and failed, a 401 asks the sync to handle it`() = runTest {
        withSync { s ->
            s.run()
            val a = s.admin()
            val id = s.calendarId()
            val cases = listOf(
                RemoteFailure.Unreachable to CalendarActionResult.OFFLINE,
                RemoteFailure.Forbidden to CalendarActionResult.NO_PERMISSION,
                RemoteFailure.NotFound to CalendarActionResult.NOT_FOUND,
                RemoteFailure.ServerError(500) to CalendarActionResult.FAILED,
                RemoteFailure.Certificate to CalendarActionResult.FAILED,
                RemoteFailure.AuthInvalid to CalendarActionResult.FAILED,
            )
            for ((failure, expected) in cases) {
                s.server.failOn("updateCalendar", failure)
                assertEquals(expected, a.service.rename(id, "Anders"), failure.toString())
            }
            assertEquals("Work", s.row().display_name)
            assertEquals(listOf(SyncTrigger.MANUAL), a.scheduler.requests)
        }
    }

    @Test
    fun `no credentials or an invalid account fail without a request`() = runTest {
        withSync { s ->
            s.run()
            val a = s.admin()
            s.auth.credentials = null
            assertEquals(CalendarActionResult.FAILED, a.service.create("Neu", 0))
            s.auth.credentials = de.lulurobb.nckalender.core.sync.CREDENTIALS
            s.auth.unavailable = true
            assertEquals(CalendarActionResult.FAILED, a.service.create("Neu", 0))
            assertEquals(0, s.server.callCount("createCalendar"))
        }
    }

    // ---- rename and server colour (KA-04, KA-08) ----

    @Test
    fun `KA-04 rename sends PROPPATCH and updates the name, the same name sends nothing`() = runTest {
        withSync { s ->
            s.run()
            val a = s.admin()
            val id = s.calendarId()

            assertEquals(CalendarActionResult.DONE, a.service.rename(id, " Arbeit "))
            assertEquals("Arbeit", s.row().display_name)
            assertEquals("Arbeit", s.work.displayName)

            assertEquals(CalendarActionResult.DONE, a.service.rename(id, "Arbeit"))
            assertEquals(1, s.server.callCount("updateCalendar"))

            s.run()
            assertEquals("Arbeit", s.row().display_name, "the next list keeps it")
        }
    }

    @Test
    fun `KA-08 the server colour is sent and clears a legacy device colour`() = runTest {
        withSync { s ->
            s.run()
            val a = s.admin()
            val id = s.calendarId()
            s.db.calendarQueries.updateCalendarColorOverride(0xFFAA0000L, id.value)

            assertEquals(CalendarActionResult.DONE, a.service.setServerColor(id, 0x00AA55))

            assertEquals(0x00AA55, s.work.color)
            assertEquals(0xFF00AA55L, s.row().server_color)
            assertNull(s.row().color_override)
        }
    }

    @Test
    fun `KA-04 KA-05 shared calendars cannot be renamed or deleted, unknown ones are not found`() = runTest {
        withSync { s ->
            val team = s.shared()
            s.run()
            val a = s.admin()
            val teamId = s.calendarId(team)

            assertEquals(CalendarActionResult.NO_PERMISSION, a.service.rename(teamId, "Mine"))
            assertEquals(CalendarActionResult.NO_PERMISSION, a.service.delete(teamId))
            assertEquals(CalendarActionResult.NOT_FOUND, a.service.delete(de.lulurobb.nckalender.model.CalendarId(9999)))
            assertEquals(CalendarActionResult.NOT_FOUND, a.service.setServerColor(de.lulurobb.nckalender.model.CalendarId(9999), 1))
            assertTrue(s.server.calls.none { it.contains("Calendar") })
        }
    }

    @Test
    fun `KA-03 the colour of a shared calendar goes to the copy of the user and the owner colour is not touched`() = runTest {
        withSync { s ->
            val team = s.shared()
            s.run()
            val a = s.admin()
            val teamId = s.calendarId(team)
            val ownColor = s.work.color

            assertEquals(CalendarActionResult.DONE, a.service.setServerColor(teamId, 0x7733AA))

            assertEquals(listOf("updateCalendar:${team.href}"), s.server.calls.filter { it.startsWith("updateCalendar") })
            assertEquals(0x7733AA, team.color)
            assertEquals(ownColor, s.work.color)
            assertEquals(0xFF7733AAL, s.row(team).server_color)
        }
    }

    @Test
    fun `KA-03 the colour of a subscription is set with the request of its own address`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            s.run()
            val a = s.admin()

            assertEquals(CalendarActionResult.DONE, a.service.setServerColor(s.calendarId(holidays), 0x2266BB))

            assertEquals(listOf("updateCalendar:${holidays.href}"), s.server.calls.filter { it.startsWith("updateCalendar") })
            assertEquals(0x2266BB, holidays.color)
            assertEquals(0xFF2266BBL, s.row(holidays).server_color)
        }
    }

    @Test
    fun `KA-03 a system calendar gets no colour change and no request`() = runTest {
        withSync { s ->
            val birthdays = s.server.calendar("contact_birthdays", "Geburtstage")
            birthdays.rights = de.lulurobb.nckalender.remote.dav.RemoteRights.NONE
            s.run()
            val a = s.admin()
            val id = s.calendarId(birthdays)
            assertEquals(CalendarKind.OWN.name, s.row(birthdays).kind)

            assertEquals(CalendarActionResult.NO_PERMISSION, a.service.setServerColor(id, 0x112233))

            assertTrue(s.server.calls.none { it.startsWith("updateCalendar") })
            assertEquals(CalendarActionResult.NO_PERMISSION, a.service.rename(id, "Mine"))
        }
    }

    // ---- delete (KA-05) ----

    @Test
    fun `KA-05 delete info counts the changes that were not uploaded`() = runTest {
        withSync { s ->
            s.work.put("seed.ics", event("seed", "Seed", "20260301"))
            s.run()
            val a = s.admin()
            val id = s.calendarId()
            assertEquals(CalendarDeleteInfo("Work", 0), a.service.deleteInfo(id))

            s.store.insertLocalObject(id, s.work.hrefOf("n.ics"), "n", event("n", "Neu"), ObjectDerived(), s.clock.now())

            assertEquals(CalendarDeleteInfo("Work", 1), a.service.deleteInfo(id))
            assertNull(a.service.deleteInfo(de.lulurobb.nckalender.model.CalendarId(9999)))
        }
    }

    @Test
    fun `KA-05 delete removes the calendar on the server and here with objects, occurrences and queue rows`() = runTest {
        withSync { s ->
            val other = s.server.calendar("privat", "Privat")
            s.work.put("seed.ics", event("seed", "Seed", "20260310"))
            other.put("p.ics", event("p", "Privat", "20260311"))
            s.run()
            val a = s.admin()
            val id = s.calendarId()
            s.store.insertLocalObject(id, s.work.hrefOf("n.ics"), "n", event("n", "Neu"), ObjectDerived(), s.clock.now())
            val remindersBefore = s.reminders.allChangedCount

            assertEquals(CalendarActionResult.DONE, a.service.delete(id))

            assertFalse(s.work.href in s.server.calendarList)
            assertFalse(s.exists(s.work.href))
            assertEquals(0L, s.db.pendingOpQueries.pendingCount().executeAsOne())
            val titles = s.store.occurrences(march.first, march.second).map { it.title }
            assertEquals(listOf("Privat"), titles)
            assertEquals(remindersBefore + 1, s.reminders.allChangedCount)

            s.run()
            assertFalse(s.exists(s.work.href), "the next run does not bring it back")
            assertTrue(s.exists(other.href))
        }
    }

    @Test
    fun `KA-05 a calendar already gone on the server is removed here too, a refused delete keeps everything`() = runTest {
        withSync { s ->
            val other = s.server.calendar("privat", "Privat")
            s.run()
            val a = s.admin()

            s.server.failOn("deleteCalendar", RemoteFailure.Forbidden)
            assertEquals(CalendarActionResult.NO_PERMISSION, a.service.delete(s.calendarId(other)))
            assertTrue(s.exists(other.href))

            s.server.calendarList.remove(other.href)
            assertEquals(CalendarActionResult.DONE, a.service.delete(s.calendarId(other)))
            assertFalse(s.exists(other.href))
        }
    }

    // ---- gate ----

    @Test
    fun `7-1 the coordinator gate waits for an active run and holds new runs back`() = runTest {
        withSync { s ->
            val coordinator = SyncCoordinator(s.engine, s.store, s.connectivity, s.clock, backgroundScope)
            val release = CompletableDeferred<Unit>()
            var held = false
            s.server.onCall = { call ->
                if (call == "calendars" && !held) {
                    held = true
                    release.await()
                }
            }
            val run = async { coordinator.runUntilIdle(SyncTrigger.MANUAL) }
            runCurrent()
            var entered = false
            val admin = launch { coordinator.exclusive { entered = true } }
            runCurrent()
            assertFalse(entered, "waits for the active run")

            release.complete(Unit)
            run.await()
            admin.join()
            assertTrue(entered)
        }
    }

    // ---- S2-3 review ----

    private fun SyncEnv.serviceWith(gate: SyncGate, reminderRefresher: de.lulurobb.nckalender.core.reminder.ReminderRefresher = reminders, scheduler: RecordingScheduler = RecordingScheduler()) =
        CalendarAdminService(store, accounts, auth, DavClientFactory { _, _, _ -> server }, connectivity, reminderRefresher, scheduler, gate, clock)

    @Test
    fun `S2-3 review 1 a sync run that does not end within the waiting time gives BUSY without a request`() = runTest {
        withSync { s ->
            s.run()
            // The waiting time is short here; the poll runs on the store dispatcher, so this is real time.
            val coordinator = SyncCoordinator(s.engine, s.store, s.connectivity, s.clock, backgroundScope, exclusiveWaitMillis = 300)
            val release = CompletableDeferred<Unit>()
            s.server.onCall = { call -> if (call == "calendars") release.await() }
            val run = async { coordinator.runUntilIdle(SyncTrigger.MANUAL) }
            runCurrent()
            val service = s.serviceWith(coordinator)

            assertEquals(CalendarActionResult.BUSY, service.rename(s.calendarId(), "Neu"))
            assertEquals(0, s.server.callCount("updateCalendar"))

            release.complete(Unit)
            run.await()
        }
    }

    @Test
    fun `S2-3 review 2 a blocked coordinator refuses, stopAndBlock cancels a running action`() = runTest {
        withSync { s ->
            s.run()
            val coordinator = SyncCoordinator(s.engine, s.store, s.connectivity, s.clock, backgroundScope)
            val service = s.serviceWith(coordinator)
            coordinator.block()
            assertEquals(CalendarActionResult.FAILED, service.rename(s.calendarId(), "Neu"))
            assertEquals(0, s.server.callCount("updateCalendar"))

            coordinator.unblock()
            val hold = CompletableDeferred<Unit>()
            s.server.onCall = { call -> if (call == "updateCalendar") hold.await() }
            val result = async { service.rename(s.calendarId(), "Neu") }
            runCurrent()
            assertFalse(result.isCompleted)
            val stop = launch { coordinator.stopAndBlock() }
            runCurrent()
            assertEquals(CalendarActionResult.FAILED, result.await())
            stop.join()
            assertEquals("Work", s.row().display_name, "the cancelled rename changed nothing here")
        }
    }

    @Test
    fun `S2-3 review 3 a delete the server did is DONE even when the local removal fails, and a sync is requested`() = runTest {
        withSync { s ->
            s.run()
            val scheduler = RecordingScheduler()
            val failing = object : de.lulurobb.nckalender.core.reminder.ReminderRefresher {
                override fun objectsChanged(ids: Collection<de.lulurobb.nckalender.model.ObjectId>) = Unit
                override fun allChanged() = throw IllegalStateException("database closed")
            }
            val service = s.serviceWith(de.lulurobb.nckalender.core.sync.NoSyncGate, failing, scheduler)

            assertEquals(CalendarActionResult.DONE, service.delete(s.calendarId()))
            assertEquals(listOf(SyncTrigger.MANUAL), scheduler.requests)
        }
    }

    @Test
    fun `S2-3 review 5 system calendars without owner (birthdays, app calendars) are read only and not managed`() = runTest {
        withSync { s ->
            val birthdays = s.server.calendar("contact_birthdays", "Geburtstage von Kontakten")
            val deck = s.server.calendar("app-generated--deck--board-1", "Deck")
            s.run()
            val a = s.admin()

            for (calendar in listOf(birthdays, deck)) {
                val row = s.row(calendar)
                assertEquals(CalendarKind.OWN.name, row.kind)
                assertFalse(row.can_create || row.can_modify || row.can_delete, calendar.href)
                assertEquals(CalendarActionResult.NO_PERMISSION, a.service.rename(s.calendarId(calendar), "X"))
                assertEquals(CalendarActionResult.NO_PERMISSION, a.service.setServerColor(s.calendarId(calendar), 0x112233))
                assertEquals(CalendarActionResult.NO_PERMISSION, a.service.delete(s.calendarId(calendar)))
            }
            assertTrue(s.row().can_modify, "an ordinary calendar without owner principal keeps its rights")
            assertEquals(0, s.server.callCount("updateCalendar") + s.server.callCount("deleteCalendar"))
        }
    }

    @Test
    fun `slug spells out umlauts, drops other marks and symbols and falls back for empty names`() {
        assertEquals("einkauf-kueche", CalendarSlug.of("Einkauf & Küche"))
        assertEquals("strasse-oel-uebung", CalendarSlug.of("Straße Öl Übung"))
        assertEquals("cafe-creme", CalendarSlug.of("Café Crème"))
        assertEquals("kalender", CalendarSlug.of("\uD83C\uDF89 !!"))
        assertEquals(CalendarSlug.MAX_LENGTH, CalendarSlug.of("a".repeat(100)).length)
        assertEquals(listOf("a", "a-3", "a-4"), CalendarSlug.candidates("a", 3) { it != "a-2" })
        assertNotNull(CalendarAdminService.cleanName("x\u0000y"))
        assertEquals("xy", CalendarAdminService.cleanName("x\u0000y"))
    }
}
