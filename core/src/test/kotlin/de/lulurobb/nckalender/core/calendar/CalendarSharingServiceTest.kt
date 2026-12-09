package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.sync.DavClientFactory
import de.lulurobb.nckalender.core.sync.RecordingScheduler
import de.lulurobb.nckalender.core.sync.SyncEnv
import de.lulurobb.nckalender.core.sync.withSync
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarShare
import de.lulurobb.nckalender.model.ShareeCandidate
import de.lulurobb.nckalender.model.ShareeType
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.dav.PrincipalMatch
import de.lulurobb.nckalender.remote.dav.PrincipalType
import de.lulurobb.nckalender.remote.dav.RemoteShare
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FR-01, FR-02, KA-06: sharing own calendars on the fake server, the re-read of `oc:invite` after every change. */
class CalendarSharingServiceTest {

    private val bob = "principal:principals/users/bob"
    private val family = "principal:principals/groups/Familie%20M"
    private val me = "principal:principals/users/user"

    private fun SyncEnv.sharing(scheduler: RecordingScheduler = RecordingScheduler()) =
        CalendarSharingService(store, accounts, auth, DavClientFactory { _, _, _ -> server }, connectivity, scheduler)

    private fun SyncEnv.people() {
        server.principals += PrincipalMatch(bob, "Ben Beispiel", PrincipalType.USER, "ben@example.org")
        server.principals += PrincipalMatch(family, "Familie M", PrincipalType.GROUP, null)
        server.principals += PrincipalMatch(me, "Bert Ich", PrincipalType.USER, null)
        server.knownPrincipals += listOf(bob, family, me)
    }

    @Test
    fun `FR-02 the shares of an own calendar come from oc invite, other kinds are listed as OTHER`() = runTest {
        withSync { s ->
            s.run()
            s.server.sharesOf[s.work.href] = linkedMapOf(
                bob to RemoteShare(bob, "Ben Beispiel", readWrite = true),
                family to RemoteShare(family, null, readWrite = false),
                "principal:principals/circles/x" to RemoteShare("principal:principals/circles/x", "Team", readWrite = false),
            )

            val result = s.sharing().shares(s.calendarId())

            assertEquals(CalendarActionResult.DONE, result.result)
            assertEquals(
                listOf(
                    CalendarShare(bob, "Ben Beispiel", ShareeType.USER, true),
                    CalendarShare(family, "Familie M", ShareeType.GROUP, false),
                    CalendarShare("principal:principals/circles/x", "Team", ShareeType.OTHER, false),
                ),
                result.shares,
            )
            assertFalse(result.notApplied)
        }
    }

    @Test
    fun `FR-01 only own calendars can be shared, offline is OFFLINE, all without a request`() = runTest {
        withSync { s ->
            val team = s.server.calendar("team", "Team")
            team.ownerPrincipal = "/remote.php/dav/principals/users/other/"
            val holidays = s.server.subscription("ferien", "Ferien")
            s.run()
            val service = s.sharing()
            val before = s.server.calls.size

            assertEquals(CalendarActionResult.NO_PERMISSION, service.shares(s.calendarId(team)).result)
            assertEquals(CalendarActionResult.NO_PERMISSION, service.share(s.calendarId(holidays), ShareeCandidate(bob, "Ben", ShareeType.USER)).result)
            assertEquals(CalendarActionResult.NOT_FOUND, service.shares(CalendarId(999)).result)
            s.connectivity.set(false)
            assertEquals(CalendarActionResult.OFFLINE, service.shares(s.calendarId()).result)
            assertEquals(CalendarActionResult.OFFLINE, service.search(s.calendarId(), "Ben").result)
            assertEquals(before, s.server.calls.size)
        }
    }

    @Test
    fun `FR-01 the search needs two characters, leaves the own principal out and maps types`() = runTest {
        withSync { s ->
            s.run()
            s.people()
            val service = s.sharing()

            val short = service.search(s.calendarId(), " B ")
            assertEquals(CalendarActionResult.DONE, short.result)
            assertTrue(short.candidates.isEmpty())
            assertEquals(0, s.server.callCount("searchPrincipals"))

            val hits = service.search(s.calendarId(), " Be ").candidates
            assertEquals(listOf(ShareeCandidate(bob, "Ben Beispiel", ShareeType.USER, "ben@example.org")), hits, "Bert Ich is the user himself")
            assertTrue("term:Be" in s.server.calls)

            assertEquals(listOf(ShareeType.GROUP), service.search(s.calendarId(), "famil").candidates.map { it.type })
        }
    }

    @Test
    fun `FR-01 search failures map like the calendar management`() = runTest {
        withSync { s ->
            s.run()
            val scheduler = RecordingScheduler()
            val service = s.sharing(scheduler)
            s.server.failOn("searchPrincipals", RemoteFailure.Unreachable)
            s.server.failOn("searchPrincipals", RemoteFailure.AuthInvalid)
            s.server.failOn("searchPrincipals", RemoteFailure.Protocol("unsupported-report"))

            assertEquals(CalendarActionResult.OFFLINE, service.search(s.calendarId(), "Ben").result)
            assertEquals(CalendarActionResult.FAILED, service.search(s.calendarId(), "Ben").result)
            assertEquals(listOf(SyncTrigger.MANUAL), scheduler.requests)
            assertEquals(CalendarActionResult.FAILED, service.search(s.calendarId(), "Ben").result)
        }
    }

    @Test
    fun `FR-01 FR-02 share read only, change to read and write, remove - each time the list is read again`() = runTest {
        withSync { s ->
            s.run()
            s.people()
            val service = s.sharing()
            val id = s.calendarId()

            val shared = service.share(id, ShareeCandidate(bob, "Ben Beispiel", ShareeType.USER))
            assertEquals(CalendarActionResult.DONE, shared.result)
            assertFalse(shared.notApplied)
            assertEquals(listOf(CalendarShare(bob, "Ben Beispiel", ShareeType.USER, false)), shared.shares)
            assertTrue("shareBody:$bob=r|" in s.server.calls, "new shares start read only (DESIGN 12.3)")

            val changed = service.setAccess(id, bob, readWrite = true)
            assertEquals(listOf(true), changed.shares.map { it.readWrite })
            assertFalse(changed.notApplied)
            assertTrue("shareBody:$bob=rw|" in s.server.calls)

            val removed = service.unshare(id, bob)
            assertEquals(CalendarActionResult.DONE, removed.result)
            assertTrue(removed.shares.isEmpty())
            assertFalse(removed.notApplied)
            assertTrue("shareBody:|$bob" in s.server.calls)
            assertEquals(4, s.server.callCount("shares"), "share reads first (M1), then once after every change")
        }
    }

    @Test
    fun `FR-01 a share the server skipped silently is reported as not applied with the real list`() = runTest {
        withSync { s ->
            s.run()
            val result = s.sharing().share(s.calendarId(), ShareeCandidate("principal:principals/users/ghost", "Ghost", ShareeType.USER))

            assertEquals(CalendarActionResult.DONE, result.result)
            assertTrue(result.notApplied)
            assertTrue(result.shares.isEmpty())
        }
    }

    @Test
    fun `FR-02 a refused change and a failed re-read report their failure`() = runTest {
        withSync { s ->
            s.run()
            s.people()
            val service = s.sharing()
            s.server.failOn("updateShares", RemoteFailure.Forbidden)
            assertEquals(CalendarActionResult.NO_PERMISSION, service.share(s.calendarId(), ShareeCandidate(bob, "Ben", ShareeType.USER)).result)
            assertEquals(1, s.server.callCount("shares"), "only the read before the change")

            s.server.failOn("shares", RemoteFailure.ServerError(500))
            assertEquals(CalendarActionResult.FAILED, service.share(s.calendarId(), ShareeCandidate(bob, "Ben", ShareeType.USER)).result)
            assertEquals(1, s.server.callCount("updateShares"), "a failed first read sends nothing")

            s.server.failOn("shares:${s.work.href}", RemoteFailure.ServerError(500))
            assertEquals(CalendarActionResult.FAILED, service.setAccess(s.calendarId(), bob, readWrite = true).result)
        }
    }

    @Test
    fun `S2-5 m1 principals compare like the server decodes them, plus and %20 are a space`() {
        assertTrue(CalendarSharingService.samePrincipal(family, "principal:principals/groups/Familie M"))
        assertTrue(CalendarSharingService.samePrincipal(family, "principal:principals/groups/Familie+M"))
        assertTrue(CalendarSharingService.samePrincipal("principal:principals/users/a%2Bb", "principal:principals/users/a%2bb"))
        assertFalse(CalendarSharingService.samePrincipal("principal:principals/users/a+b", "principal:principals/users/a%2Bb"))
        assertFalse(CalendarSharingService.samePrincipal(bob, family))
        assertEquals("Familie M", CalendarSharingService.nameOf(family))
        assertEquals("Familie M", CalendarSharingService.nameOf("principal:principals/groups/Familie+M"))
        assertEquals("ben@example.org", CalendarSharingService.nameOf("mailto:ben@example.org"))
    }

    @Test
    fun `S2-5 M1 sharing someone who already has a share sends nothing and keeps read and write`() = runTest {
        withSync { s ->
            s.run()
            s.people()
            s.server.sharesOf[s.work.href] = linkedMapOf(family to RemoteShare("principal:principals/groups/Familie M", "Familie M", readWrite = true))

            val result = s.sharing().share(s.calendarId(), ShareeCandidate(family, "Familie M", ShareeType.GROUP))

            assertEquals(CalendarActionResult.DONE, result.result)
            assertFalse(result.notApplied)
            assertEquals(listOf(true), result.shares.map { it.readWrite })
            assertEquals(0, s.server.callCount("updateShares"), "no second set that would downgrade to read only")
            assertEquals(1, s.server.callCount("shares"))
        }
    }

    @Test
    fun `S2-3 S2-5 m4 an own calendar without write rights (birthdays) cannot be shared`() = runTest {
        withSync { s ->
            val birthdays = s.server.calendar("contact_birthdays", "Geburtstage")
            birthdays.rights = de.lulurobb.nckalender.remote.dav.RemoteRights.NONE
            s.run()
            val before = s.server.calls.size

            assertEquals(CalendarActionResult.NO_PERMISSION, s.sharing().shares(s.calendarId(birthdays)).result)
            assertEquals(before, s.server.calls.size)
        }
    }
}
