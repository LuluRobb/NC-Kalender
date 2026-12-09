@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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

/** KO-04 and the remote wipe of 7.2 (7.8 row 401), with the review fixes B1, B2, M4, M5 and the unavailable-credentials rule. */
class AccountServiceTest {

    private val rejected = Credentials(BASE, "alice-login", "old-app-password")

    private suspend fun AccountHarness.localChange() {
        env.db.calendarQueries.upsertCalendar("/cal/a/", "A", null, 0, "OWN", "NONE", null, true, true, true, "VEVENT", true)
        val cal = env.db.calendarQueries.selectCalendarByHref("/cal/a/").executeAsOne().id
        env.store.insertLocalObject(
            de.lulurobb.nckalender.model.CalendarId(cal), "/cal/a/1.ics", "uid-1", "text",
            de.lulurobb.nckalender.core.store.ObjectDerived(summary = "Mine"), T0,
        )
    }

    @Test
    fun `KO-04 a rejected login makes the account invalid and keeps all local data`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.localChange()
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected(rejected))
            assertEquals(AccountState.AUTH_INVALID, h.accounts.account()!!.state)
            assertEquals(1L, h.env.count("calendar_object"))
            assertEquals(1L, h.env.count("pending_op"))
            assertEquals(listOf(BASE to "old-app-password"), h.wipe.checks)
            assertEquals(0, h.databaseClosed)
            assertEquals(0, h.control.stopAndBlockCount + h.control.blockCount)
            assertEquals("old-app-password", h.credentials.stored!!.appPassword)
            assertFalse(h.settingsStore.settings.value.teardownPending)
        }
    }

    @Test
    fun `7-2 a wipe request deletes everything local in the agreed order and the database is really closed`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.localChange()
            h.settings.setThemeMode(ThemeMode.DARK)
            h.wipe.checkResult = DavResult.Ok(true)

            assertEquals(AuthRejectionOutcome.WIPED, h.accountService.authenticationRejected(rejected))

            assertEquals(
                listOf(
                    "block-sync", "cancel-sync-work", "alarm-cancel", "notifications-cancel", "db-close", "alarm-cancel",
                    "wipe-files", "wipe-success", "pending-clear", "credentials-clear",
                ),
                h.log.events,
            )
            assertEquals(1, h.control.blockCount, "called from inside a run: the run is not waited for")
            assertEquals(0, h.control.stopAndBlockCount)
            assertNull(h.credentials.stored)
            assertEquals(listOf(BASE to "old-app-password"), h.wipe.successes)
            val settings = h.settingsStore.settings.value
            assertTrue(settings.wipeNoticePending)
            assertFalse(settings.teardownPending, "the marker is removed last")
            assertEquals(ThemeMode.DARK, settings.themeMode, "device settings stay")
            // B1: the database is unusable and nothing in :core touches it any more
            assertFails { h.env.count("account") }
            assertTrue(h.teardown.databaseClosed)
            assertNull(h.accounts.account())
            assertEquals(AuthRejectionOutcome.WIPED, h.accountService.authenticationRejected(rejected), "a late call does not read the database")
            assertNull(h.accountService.credentialsForRun())
            assertEquals(AuthRejectionOutcome.WIPED, h.accountService.recheckRemoteWipe())
        }
    }

    @Test
    fun `M4 the confirmation of a wipe is sent although the scheduler cancels the calling worker`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Ok(true)
            var outcome: AuthRejectionOutcome? = null
            val worker = launch { outcome = h.accountService.authenticationRejected(rejected) }
            h.scheduler.onCancelAll = { worker.cancel() }
            advanceUntilIdle()
            assertEquals(listOf(BASE to "old-app-password"), h.wipe.successes, "the confirmation was not cancelled with the worker")
            assertTrue(h.settingsStore.settings.value.wipeNoticePending)
            assertNull(h.credentials.stored)
            assertFalse(h.settingsStore.settings.value.teardownPending)
            assertTrue(worker.isCancelled || outcome == AuthRejectionOutcome.WIPED)
        }
    }

    @Test
    fun `M4 a hanging confirmation is bounded and does not keep the data`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Ok(true)
            h.wipe.successHangs = true
            assertEquals(AuthRejectionOutcome.WIPED, h.accountService.authenticationRejected(rejected))
            assertNull(h.credentials.stored)
            assertFalse(h.settingsStore.settings.value.teardownPending)
        }
    }

    @Test
    fun `an answer without a wipe request leaves the data alone`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Ok(false)
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected(rejected))
            assertEquals(emptyList(), h.log.events)
            assertFalse(h.settingsStore.settings.value.wipeNoticePending)
        }
    }

    @Test
    fun `an unreachable server is not a wipe and can be asked again later`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Failed(RemoteFailure.Unreachable)
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected(rejected))
            assertEquals(AccountState.AUTH_INVALID, h.accounts.account()!!.state)

            h.wipe.checkResult = DavResult.Ok(true)
            assertEquals(AuthRejectionOutcome.WIPED, h.accountService.recheckRemoteWipe())
            assertEquals(1, h.control.stopAndBlockCount, "at app start nothing runs inside a run, so it is waited for")
            assertTrue(h.settingsStore.settings.value.wipeNoticePending)
        }
    }

    @Test
    fun `a stop of the sync that hangs does not block the wipe re-check at app start`() = runTest {
        harness().use { h ->
            h.existingAccount(state = AccountState.AUTH_INVALID)
            h.control.stopHangs = true
            h.wipe.checkResult = DavResult.Ok(true)
            assertEquals(AuthRejectionOutcome.WIPED, h.accountService.recheckRemoteWipe())
            assertEquals(1, h.control.blockCount, "after the timeout at least new runs are refused")
            assertNull(h.credentials.stored)
        }
    }

    @Test
    fun `recheck does nothing for an active account or without an account`() = runTest {
        harness().use { h ->
            assertEquals(AuthRejectionOutcome.NO_ACCOUNT, h.accountService.recheckRemoteWipe())
            assertEquals(AuthRejectionOutcome.NO_ACCOUNT, h.accountService.authenticationRejected(rejected))
            h.existingAccount()
            assertEquals(AuthRejectionOutcome.NOT_INVALID, h.accountService.recheckRemoteWipe())
            assertEquals(emptyList(), h.wipe.checks)
        }
    }

    @Test
    fun `without stored credentials the account becomes invalid and there is nothing to ask the server with`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.credentials.stored = null
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected(rejected))
            assertEquals(AccountState.AUTH_INVALID, h.accounts.account()!!.state)
            assertEquals(emptyList(), h.wipe.checks)
        }
    }

    // ---- M5 ----

    @Test
    fun `M5 a stale failure of credentials that are not the stored ones has no effect`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.credentials.stored = Credentials(BASE, "alice-login", "fresh-password-after-relogin")
            h.wipe.checkResult = DavResult.Ok(true)
            assertEquals(AuthRejectionOutcome.ALREADY_HANDLED, h.accountService.authenticationRejected(rejected))
            assertEquals(AccountState.ACTIVE, h.accounts.account()!!.state)
            assertEquals(emptyList(), h.wipe.checks, "the wipe check is not made with the wrong password")
            assertEquals(0, h.databaseClosed)
        }
    }

    @Test
    fun `M5 a second call after the first one handled the failure is already handled`() = runTest {
        harness().use { h ->
            h.existingAccount()
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected(rejected))
            assertEquals(AuthRejectionOutcome.ALREADY_HANDLED, h.accountService.authenticationRejected(rejected))
            assertEquals(1, h.wipe.checks.size)
        }
    }

    @Test
    fun `M5 two parallel failures run the state change and the wipe check once`() = runTest {
        harness().use { h ->
            h.existingAccount()
            val gate = CompletableDeferred<Unit>()
            h.wipe.onCheck = { gate.await() }
            h.wipe.checkResult = DavResult.Ok(true)
            val first = async { h.accountService.authenticationRejected(rejected) }
            val second = async { h.accountService.authenticationRejected(rejected) }
            runCurrent()
            gate.complete(Unit)
            val results = listOf(first, second).awaitAll()
            assertEquals(1, h.wipe.checks.size)
            assertEquals(1, h.log.events.count { it == "db-close" }, "the teardown ran once")
            assertTrue(results.all { it == AuthRejectionOutcome.WIPED }, "the late caller is told to stop using the closed database too")
        }
    }

    @Test
    fun `M5 many failures on real threads run the wipe check and the teardown exactly once`() = runBlocking {
        AccountHarness(Dispatchers.Default).use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Ok(true)
            val results = (1..12).map { async(Dispatchers.Default) { h.accountService.authenticationRejected(rejected) } }.awaitAll()
            assertEquals(1, h.wipe.checks.size)
            assertEquals(1, h.log.events.count { it == "wipe-files" })
            assertTrue(results.all { it == AuthRejectionOutcome.WIPED || it == AuthRejectionOutcome.ALREADY_HANDLED })
            assertTrue(AuthRejectionOutcome.WIPED in results)
        }
    }

    @Test
    fun `M5 credentials replaced by a re-login while the server is asked are not wiped`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Ok(true)
            h.wipe.onCheck = { h.credentials.stored = Credentials(BASE, "alice-login", "relogin-password") }
            assertEquals(AuthRejectionOutcome.ALREADY_HANDLED, h.accountService.authenticationRejected(rejected))
            assertEquals(0, h.databaseClosed)
            assertEquals("relogin-password", h.credentials.stored!!.appPassword)
        }
    }

    @Test
    fun `the app password is not sent to another server than the one it belongs to`() = runTest {
        harness().use { h ->
            h.existingAccount()
            val foreign = Credentials("https://other.example.org", "alice-login", "pw")
            h.credentials.stored = foreign
            h.wipe.checkResult = DavResult.Ok(true)
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected(foreign))
            assertEquals(emptyList(), h.wipe.checks)
            assertEquals(0, h.databaseClosed)
        }
    }

    // ---- B2: incomplete wipe, retry at app start ----

    @Test
    fun `B2 an incomplete wipe keeps the marker and the credentials and is finished at the next start`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Ok(true)
            h.wiper.failWith = IllegalStateException("disk problem")
            assertEquals(AuthRejectionOutcome.WIPE_INCOMPLETE, h.accountService.authenticationRejected(rejected))
            val s = h.settingsStore.settings.value
            assertTrue(s.teardownPending && s.wipeNoticePending, "the marker and the notice were set first")
            assertEquals(emptyList(), h.wipe.successes, "not confirmed while the files are still there")
            assertNotNull(h.credentials.stored, "the credentials go last, so the wipe can still be confirmed")
            assertTrue("pending-clear" in h.log.events && "db-close" in h.log.events, "the later steps were still tried")

            // the next process: nothing in memory, only the stores
            h.wiper.failWith = null
            val before = h.log.events.size
            assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown())
            assertEquals(listOf(BASE to "old-app-password"), h.wipe.successes)
            assertNull(h.credentials.stored)
            assertFalse(h.settingsStore.settings.value.teardownPending)
            assertTrue(h.settingsStore.settings.value.wipeNoticePending)
            assertEquals(1, h.log.events.drop(before).count { it == "wipe-files" })
            assertEquals(1, h.log.events.count { it == "db-close" }, "the database closer is not called at app start")
        }
    }

    // ---- credentials that cannot be read right now ----

    @Test
    fun `unavailable credentials decide nothing and the call is repeated later`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Ok(true)
            h.credentials.unavailable = true
            assertEquals(AuthRejectionOutcome.TRY_LATER, h.accountService.authenticationRejected(rejected))
            assertEquals(AccountState.ACTIVE, h.accounts.account()!!.state, "no state change to invalid")
            assertEquals(emptyList(), h.wipe.checks, "no wipe decision")
            assertEquals(emptyList(), h.log.events)
            assertFailsWith<CredentialsUnavailableException> { h.accountService.credentialsForRun() }
            assertEquals(AccountState.ACTIVE, h.accounts.account()!!.state)

            h.accounts.setState(AccountState.AUTH_INVALID)
            assertEquals(AuthRejectionOutcome.TRY_LATER, h.accountService.recheckRemoteWipe())
            assertEquals(emptyList(), h.wipe.checks)

            h.credentials.unavailable = false
            assertEquals(AuthRejectionOutcome.WIPED, h.accountService.recheckRemoteWipe())
        }
    }

    // ---- E: account row without credentials ----

    @Test
    fun `E an account row without loadable credentials counts as invalid for the sync`() = runTest {
        harness().use { h ->
            h.existingAccount()
            assertEquals(rejected, h.accountService.credentialsForRun())
            h.credentials.stored = null
            assertNull(h.accountService.credentialsForRun())
            assertEquals(AccountState.AUTH_INVALID, h.accounts.account()!!.state)
        }
    }

    @Test
    fun `an invalid account or none gives no credentials for a run`() = runTest {
        harness().use { h ->
            assertNull(h.accountService.credentialsForRun())
            h.existingAccount(state = AccountState.AUTH_INVALID)
            assertNull(h.accountService.credentialsForRun())
        }
    }

    @Test
    fun `credentials of another server than the account are not used for a run`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.credentials.stored = Credentials("https://other.example.org", "alice-login", "pw")
            assertNull(h.accountService.credentialsForRun())
            assertEquals(AccountState.AUTH_INVALID, h.accounts.account()!!.state)
        }
    }
}
