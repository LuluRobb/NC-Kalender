@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.store.ConflictKind
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** KO-06, 7.11. */
class LogoutServiceTest {

    private val derived = ObjectDerived(summary = "X")

    private fun AccountHarness.calendar(): CalendarId {
        env.db.calendarQueries.upsertCalendar("/cal/a/", "A", null, 0, "OWN", "NONE", null, true, true, true, "VEVENT", true)
        return CalendarId(env.db.calendarQueries.selectCalendarByHref("/cal/a/").executeAsOne().id)
    }

    @Test
    fun `KO-06 nothing to warn about when everything is uploaded`() = runTest {
        AccountHarness().use { h ->
            val cal = h.calendar()
            h.env.store.insertServerObject(cal, "/cal/a/1.ics", "u1", ComponentType.VEVENT, "\"e\"", "t", derived, T0)
            assertEquals(PendingChanges(0, 0, 0), h.logoutService.pendingChangesForLogout())
            assertEquals(0, h.logoutService.pendingChangesForLogout().total)
        }
    }

    @Test
    fun `KO-06 the warning counts waiting, rejected and conflicting changes`() = runTest {
        AccountHarness().use { h ->
            val cal = h.calendar()
            val store = h.env.store
            store.insertLocalObject(cal, "/cal/a/1.ics", "u1", "t", derived, T0) // waiting
            val tombstone = store.insertServerObject(cal, "/cal/a/2.ics", "u2", ComponentType.VEVENT, "\"e\"", "t", derived, T0)
            store.deleteLocally(tombstone, T0) // a waiting delete counts too
            val rejected = store.insertLocalObject(cal, "/cal/a/3.ics", "u3", "t", derived, T0)
            h.env.db.calendarObjectQueries.markObjectRejectedIfVersion(422, rejected.value, 1)
            val conflicted = store.insertLocalObject(cal, "/cal/a/4.ics", "u4", "t", derived, T0)
            store.saveConflict(conflicted, ConflictKind.MODIFIED_ON_SERVER, "s", "\"s\"", T0)
            store.insertServerObject(cal, "/cal/a/5.ics", "u5", ComponentType.VEVENT, "\"e\"", "t", derived, T0) // clean

            val changes = h.logoutService.pendingChangesForLogout()
            assertEquals(PendingChanges(waiting = 2, rejected = 1, conflicts = 1), changes)
            assertEquals(4, changes.total)
        }
    }

    @Test
    fun `KO-06 logout with a reachable server revokes the app password and removes everything in order`() = runTest {
        AccountHarness().use { h ->
            h.existingAccount()
            h.settings.setThemeMode(ThemeMode.DARK)
            val result = h.logoutService.logout()

            assertTrue(result.appPasswordRevoked)
            assertEquals(
                listOf("stop-sync", "cancel-sync-work", "revoke", "alarm-cancel", "notifications-cancel", "credentials-clear", "db-close", "wipe-files"),
                h.log.events,
            )
            assertEquals(1, h.control.stopAndBlockCount)
            assertEquals(BASE, h.appPassword.created.single().first)
            assertEquals("old-app-password", h.appPassword.created.single().second.appPassword)
            assertEquals(ThemeMode.DARK, h.settings.settings.value.themeMode, "device settings stay")
            assertFalse(h.settings.settings.value.wipeNoticePending)
            assertNull(h.credentials.stored)
            assertNull(h.pendingLogins.load())
        }
    }

    @Test
    fun `KO-06 logout without a connection still wipes everything`() = runTest {
        AccountHarness().use { h ->
            h.existingAccount()
            h.appPassword.revokeResult = DavResult.Failed(RemoteFailure.Unreachable)
            val result = h.logoutService.logout()
            assertFalse(result.appPasswordRevoked)
            assertEquals(1, h.appPassword.revokes)
            assertTrue("wipe-files" in h.log.events)
            assertTrue("db-close" in h.log.events)
            assertNull(h.credentials.stored)
        }
    }

    @Test
    fun `a server that does not answer within 5 seconds does not hold up the logout`() = runTest {
        AccountHarness().use { h ->
            h.existingAccount()
            h.appPassword.hang = true
            val result = h.logoutService.logout()
            assertFalse(result.appPasswordRevoked)
            assertEquals(5_000L, testScheduler.currentTime)
            assertTrue("wipe-files" in h.log.events)
        }
    }

    @Test
    fun `a logout during an unfinished setup uses the stored credentials and clears the running login`() = runTest {
        AccountHarness().use { h ->
            h.credentials.save(Credentials(BASE, "alice-login", "pw"))
            h.pendingLogins.save(PendingLogin(BASE, "$BASE/login", "tok", T0))
            val result = h.logoutService.logout()
            assertTrue(result.appPasswordRevoked)
            assertNull(h.pendingLogins.load())
        }
    }

    @Test
    fun `a logout without account and credentials does not call the server`() = runTest {
        AccountHarness().use { h ->
            val result = h.logoutService.logout()
            assertFalse(result.appPasswordRevoked)
            assertEquals(0, h.appPassword.revokes)
            assertTrue("wipe-files" in h.log.events)
        }
    }

    @Test
    fun `a failing step does not stop the others and is reported`() = runTest {
        AccountHarness().use { h ->
            h.existingAccount()
            h.wiper.failWith = IllegalStateException("disk problem")
            assertFailsWith<IllegalStateException> { h.logoutService.logout() }
            assertTrue(h.log.events.containsAll(listOf("alarm-cancel", "notifications-cancel", "credentials-clear", "db-close", "wipe-files")))
        }
    }
}
