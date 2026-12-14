@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.store.ConflictKind
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.login.LoginCredentials
import de.lulurobb.nckalender.remote.login.LoginPollResult
import de.lulurobb.nckalender.store.createDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** KO-06, 7.11, with the review fixes B1, B2 and M6. */
class LogoutServiceTest {

    private val derived = ObjectDerived(summary = "X")

    private fun AccountHarness.calendar(): CalendarId {
        env.db.calendarQueries.upsertCalendar("/cal/a/", "A", null, 0, "OWN", "NONE", null, true, true, true, "VEVENT", true)
        return CalendarId(env.db.calendarQueries.selectCalendarByHref("/cal/a/").executeAsOne().id)
    }

    private val fullOrder = listOf(
        "stop-sync", "cancel-sync-work", "revoke", "alarm-cancel", "notifications-cancel", "db-close", "alarm-cancel",
        "wipe-files", "pending-clear", "credentials-clear",
    )

    @Test
    fun `KO-06 nothing to warn about when everything is uploaded`() = runTest {
        harness().use { h ->
            val cal = h.calendar()
            h.env.store.insertServerObject(cal, "/cal/a/1.ics", "u1", ComponentType.VEVENT, "\"e\"", "t", derived, T0)
            assertEquals(PendingChanges(0, 0, 0), h.logoutService.pendingChangesForLogout())
            assertEquals(0, h.logoutService.pendingChangesForLogout().total)
        }
    }

    @Test
    fun `KO-06 the warning counts waiting, rejected and conflicting changes`() = runTest {
        harness().use { h ->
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
    fun `KO-06 logout with a reachable server revokes the app password and removes everything in the agreed order`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.settings.setThemeMode(ThemeMode.DARK)
            val result = h.logoutService.logout()

            assertTrue(result.appPasswordRevoked)
            assertEquals(fullOrder, h.log.events)
            assertEquals(1, h.control.stopAndBlockCount)
            assertEquals(BASE, h.appPassword.created.single().first)
            assertEquals("old-app-password", h.appPassword.created.single().second.appPassword)
            val s = h.settingsStore.settings.value
            assertEquals(ThemeMode.DARK, s.themeMode, "device settings stay")
            assertFalse(s.wipeNoticePending)
            assertFalse(s.revokeFailedNoticePending)
            assertFalse(h.marker.pending, "the marker is removed last")
            assertNull(h.credentials.stored)
            assertNull(h.pendingLogins.load())
        }
    }

    @Test
    fun `B2 the marker is already persisted when the first destructive step runs`() = runTest {
        harness().use { h ->
            h.existingAccount()
            var markerAtFirstAlarmCancel: Boolean? = null
            var markerAtWipe: Boolean? = null
            h.alarms.onSchedule = { if (markerAtFirstAlarmCancel == null) markerAtFirstAlarmCancel = h.marker.pending }
            h.wiper.onWipe = { markerAtWipe = h.marker.pending }
            h.logoutService.logout()
            assertEquals(true, markerAtFirstAlarmCancel)
            assertEquals(true, markerAtWipe)
        }
    }

    @Test
    fun `B1 after the logout the database is really closed and nothing in core reads it`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.logoutService.logout()
            assertFails { h.env.count("account") }
            assertTrue(h.teardown.databaseClosed)
            assertNull(h.accounts.account())
            assertEquals(PendingChanges(0, 0, 0), h.logoutService.pendingChangesForLogout())
            assertNull(h.accounts.observe().first())
            assertFailsWith<IllegalStateException> { h.accounts.setState(AccountState.ACTIVE) }
            // a repeated logout (double tap, retry) returns the same result without touching anything again
            val before = h.log.events.size
            assertTrue(h.logoutService.logout().appPasswordRevoked)
            assertEquals(before, h.log.events.size)
        }
    }

    @Test
    fun `B2 the account row and the files are really gone after a logout, also for a new database at the same place`() = runTest {
        FileDb(MutableClockHolder.clock).use { files ->
            harness(files).use { h ->
                h.existingAccount()
                files.objectsDir.mkdirs()
                files.objectsDir.resolve("large.ics").writeText("x")
                h.wiper.onWipe = { files.deleteFiles() }
                assertTrue(files.dbFile.exists())
                h.logoutService.logout()
                assertFalse(files.dbFile.exists())
                assertFalse(files.objectsDir.exists())
                val reopened = JdbcSqliteDriver("jdbc:sqlite:" + files.dbFile.path, java.util.Properties().apply { put("foreign_keys", "true") })
                val db = createDatabase(reopened, initializeSchema = true)
                assertNull(db.accountQueries.selectAccount().executeAsOneOrNull())
                reopened.close()
            }
        }
    }

    @Test
    fun `KO-06 logout without a connection still wipes everything and leaves a notice for the setup screen`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.appPassword.revokeResult = DavResult.Failed(RemoteFailure.Unreachable)
            val result = h.logoutService.logout()
            assertFalse(result.appPasswordRevoked)
            assertEquals(1, h.appPassword.revokes)
            assertTrue("wipe-files" in h.log.events)
            assertTrue("db-close" in h.log.events)
            assertNull(h.credentials.stored)
            assertTrue(h.settingsStore.settings.value.revokeFailedNoticePending)
            assertFalse(h.marker.pending)
        }
    }

    @Test
    fun `M6 any exception of the revoke is caught and the logout completes`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.appPassword.throwOnRevoke = IllegalStateException("boom")
            val result = h.logoutService.logout()
            assertFalse(result.appPasswordRevoked)
            assertTrue(h.settingsStore.settings.value.revokeFailedNoticePending)
            assertEquals(listOf("wipe-files", "pending-clear", "credentials-clear"), h.log.events.takeLast(3))
        }
    }

    @Test
    fun `a server that does not answer within 5 seconds does not hold up the logout`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.appPassword.hang = true
            val result = h.logoutService.logout()
            assertFalse(result.appPasswordRevoked)
            assertEquals(5_000L, testScheduler.currentTime)
            assertTrue("wipe-files" in h.log.events)
            assertTrue(h.settingsStore.settings.value.revokeFailedNoticePending)
        }
    }

    @Test
    fun `a logout during an unfinished setup uses the stored credentials and clears the running login`() = runTest {
        harness().use { h ->
            h.credentials.save(Credentials(BASE, "alice-login", "pw"))
            h.pendingLogins.save(PendingLogin(BASE, "$BASE/login", "tok", T0, candidate = Credentials(BASE, "x", "cand")))
            val result = h.logoutService.logout()
            assertTrue(result.appPasswordRevoked)
            assertNull(h.pendingLogins.load())
        }
    }

    @Test
    fun `a logout without account and credentials does not call the server and sets no notice`() = runTest {
        harness().use { h ->
            val result = h.logoutService.logout()
            assertFalse(result.appPasswordRevoked)
            assertEquals(0, h.appPassword.revokes)
            assertTrue("wipe-files" in h.log.events)
            assertFalse(h.settingsStore.settings.value.revokeFailedNoticePending)
        }
    }

    @Test
    fun `the app password is not revoked on another server than its own`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.credentials.stored = Credentials("https://other.example.org", "alice-login", "pw")
            val result = h.logoutService.logout()
            assertFalse(result.appPasswordRevoked)
            assertEquals(0, h.appPassword.revokes)
            assertTrue(h.settingsStore.settings.value.revokeFailedNoticePending)
        }
    }

    @Test
    fun `M6 a logout works although the account and the credentials cannot be read`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.env.driver.close() // a corrupt or unusable database: every read throws
            h.credentials.unavailable = true
            val result = h.logoutService.logout()
            assertFalse(result.appPasswordRevoked)
            assertEquals(fullOrder.filter { it != "revoke" }, h.log.events)
            assertNull(h.credentials.stored)
            assertFalse(h.marker.pending)
        }
    }

    @Test
    fun `M6 a throwing stop of the sync does not block the logout`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.control.stopFailure = IllegalStateException("cannot stop")
            val result = h.logoutService.logout()
            assertTrue(result.appPasswordRevoked)
            assertEquals(1, h.control.blockCount, "new runs are refused at least")
            assertTrue("wipe-files" in h.log.events)
            assertNull(h.credentials.stored)
        }
    }

    @Test
    fun `M6 a hanging stop of the sync is given up after the timeout`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.control.stopHangs = true
            h.logoutService.logout()
            assertEquals(10_000L, testScheduler.currentTime)
            assertEquals(1, h.control.blockCount)
            assertTrue("wipe-files" in h.log.events)
            assertNull(h.credentials.stored)
        }
    }

    @Test
    fun `M6 a cancelled caller cannot interrupt the logout between revoke and erase`() = runTest {
        harness().use { h ->
            h.existingAccount()
            lateinit var caller: Job
            caller = launch { h.logoutService.logout() }
            h.scheduler.onCancelAll = { caller.cancel() } // the caller is cancelled in the middle, after the sync was stopped
            advanceUntilIdle()
            assertTrue(caller.isCancelled)
            assertEquals(fullOrder, h.log.events)
            assertNull(h.credentials.stored)
            assertFalse(h.marker.pending)
        }
    }

    @Test
    fun `M6 a caller cancelled while the revoke waits still gets everything erased`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.appPassword.hang = true
            val caller = launch { h.logoutService.logout() }
            runCurrent()
            caller.cancel()
            advanceUntilIdle()
            assertTrue("wipe-files" in h.log.events)
            assertNull(h.credentials.stored)
        }
    }

    @Test
    fun `M6 a double tap runs the logout once`() = runTest {
        harness().use { h ->
            h.existingAccount()
            val results = listOf(async { h.logoutService.logout() }, async { h.logoutService.logout() }).awaitAll()
            assertEquals(1, h.log.events.count { it == "wipe-files" })
            assertEquals(1, h.appPassword.revokes)
            assertEquals(results[0], results[1])
        }
    }

    @Test
    fun `M6 logouts on real threads run once`() = runBlocking {
        AccountHarness(Dispatchers.Default).use { h ->
            h.existingAccount()
            (1..8).map { async(Dispatchers.Default) { h.logoutService.logout() } }.awaitAll()
            assertEquals(1, h.log.events.count { it == "wipe-files" })
            assertEquals(1, h.appPassword.revokes)
        }
    }

    @Test
    fun `M6 a logout stops a running setup so it cannot store credentials afterwards`() = runTest {
        harness().use { h ->
            h.existingAccount(state = AccountState.AUTH_INVALID)
            val flow = h.setupFlow(this)
            flow.start(relogin = true)
            runCurrent()
            assertNotNull(h.pendingLogins.load(), "the re-login waits for the browser")
            val polls = h.loginFlow.polls.size

            h.logoutService.logout()
            h.loginFlow.pollScript += DavResult.Ok(LoginPollResult.Approved(LoginCredentials(BASE, "alice-login", "late-password")))
            advanceTimeBy(60_000)
            advanceUntilIdle()
            assertEquals(polls, h.loginFlow.polls.size, "no polling after the logout")
            assertNull(h.credentials.stored)
            assertNull(h.pendingLogins.load())
            flow.start()
            advanceUntilIdle()
            assertEquals(polls, h.loginFlow.polls.size, "the flow of the old process stays dead")
        }
    }

    @Test
    fun `KO-06 a marker that cannot be written fails the logout before anything is revoked or erased and says so`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.marker.markFailure = IllegalStateException("disk full")

            val failure = assertFailsWith<TeardownIncompleteException> { h.logoutService.logout() }

            assertTrue(failure.markerFailed)
            assertEquals(0, h.appPassword.revokes, "no revoke before the marker is durable")
            assertNotNull(h.credentials.stored)
            assertNotNull(h.accounts.account())
            assertFalse(h.marker.pending)

            // The user may try again; with a working marker the logout goes through.
            h.marker.markFailure = null
            assertTrue(h.logoutService.logout().appPasswordRevoked)
            assertNull(h.credentials.stored)
        }
    }

    @Test
    fun `a failing step after the marker is not a marker failure`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wiper.failWith = IllegalStateException("disk problem")

            val failure = assertFailsWith<TeardownIncompleteException> { h.logoutService.logout() }

            assertFalse(failure.markerFailed)
        }
    }

    @Test
    fun `B2 a failing step is reported, keeps the marker and the credentials, and the logout can be run again`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wiper.failWith = IllegalStateException("disk problem")
            val failure = assertFailsWith<TeardownIncompleteException> { h.logoutService.logout() }
            assertNotNull(failure.cause)
            assertTrue(h.log.events.containsAll(listOf("alarm-cancel", "notifications-cancel", "db-close", "wipe-files", "pending-clear")))
            assertTrue(h.marker.pending)
            assertNotNull(h.credentials.stored, "the credentials go last")

            // in-process retry: the database is closed and must not be touched
            h.wiper.failWith = null
            h.logoutService.logout()
            assertNull(h.credentials.stored)
            assertFalse(h.marker.pending)
            assertEquals(2, h.log.events.count { it == "wipe-files" })
        }
    }
}

/** The file database needs a clock for its store; the tests of this class do not move time. */
private object MutableClockHolder {
    val clock = de.lulurobb.nckalender.core.time.MutableClock(T0)
}
