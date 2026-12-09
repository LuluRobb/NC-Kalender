package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.model.account.AccountState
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

/** KO-04 and the remote wipe of 7.2 (7.8 row 401). */
class AccountServiceTest {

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
        AccountHarness().use { h ->
            h.existingAccount()
            h.localChange()
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected())
            assertEquals(AccountState.AUTH_INVALID, h.accounts.account()!!.state)
            assertEquals(1L, h.env.count("calendar_object"))
            assertEquals(1L, h.env.count("pending_op"))
            assertEquals(1, h.wipe.checks.size, "the wipe check is asked once")
            assertEquals(h.wipe.checks.single(), BASE to "old-app-password")
            assertEquals(0, h.databaseClosed)
            assertEquals(0, h.control.stopAndBlockCount + h.control.blockCount)
            assertEquals("old-app-password", h.credentials.stored!!.appPassword)
        }
    }

    @Test
    fun `7-2 a wipe request deletes everything local and reports success`() = runTest {
        AccountHarness().use { h ->
            h.existingAccount()
            h.localChange()
            h.settings.setThemeMode(ThemeMode.DARK)
            h.wipe.checkResult = DavResult.Ok(true)

            assertEquals(AuthRejectionOutcome.WIPED, h.accountService.authenticationRejected())

            assertEquals(
                listOf("block-sync", "cancel-sync-work", "alarm-cancel", "notifications-cancel", "credentials-clear", "db-close", "wipe-files", "wipe-success"),
                h.log.events,
            )
            assertEquals(1, h.control.blockCount, "called from inside a run: the run is not waited for")
            assertEquals(0, h.control.stopAndBlockCount)
            assertEquals(listOf<java.time.Instant?>(null), h.alarms.scheduled)
            assertNull(h.credentials.stored)
            assertEquals(listOf(BASE to "old-app-password"), h.wipe.successes)
            assertTrue(h.settings.settings.value.wipeNoticePending)
            assertEquals(ThemeMode.DARK, h.settings.settings.value.themeMode, "device settings stay")
        }
    }

    @Test
    fun `a answer without a wipe request leaves the data alone`() = runTest {
        AccountHarness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Ok(false)
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected())
            assertEquals(emptyList(), h.log.events)
            assertFalse(h.settings.settings.value.wipeNoticePending)
        }
    }

    @Test
    fun `an unreachable server is not a wipe and can be asked again later`() = runTest {
        AccountHarness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Failed(RemoteFailure.Unreachable)
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected())
            assertEquals(AccountState.AUTH_INVALID, h.accounts.account()!!.state)

            h.wipe.checkResult = DavResult.Ok(true)
            assertEquals(AuthRejectionOutcome.WIPED, h.accountService.recheckRemoteWipe())
            assertEquals(1, h.control.stopAndBlockCount, "at app start nothing runs inside a run, so it is waited for")
            assertTrue(h.settings.settings.value.wipeNoticePending)
        }
    }

    @Test
    fun `recheck does nothing for an active account or without an account`() = runTest {
        AccountHarness().use { h ->
            assertEquals(AuthRejectionOutcome.NO_ACCOUNT, h.accountService.recheckRemoteWipe())
            assertEquals(AuthRejectionOutcome.NO_ACCOUNT, h.accountService.authenticationRejected())
            h.existingAccount()
            assertEquals(AuthRejectionOutcome.NOT_INVALID, h.accountService.recheckRemoteWipe())
            assertEquals(emptyList(), h.wipe.checks)
        }
    }

    @Test
    fun `without stored credentials there is nothing to ask the server with`() = runTest {
        AccountHarness().use { h ->
            h.existingAccount()
            h.credentials.stored = null
            assertEquals(AuthRejectionOutcome.MARKED_INVALID, h.accountService.authenticationRejected())
            assertEquals(emptyList(), h.wipe.checks)
        }
    }

    @Test
    fun `an incomplete wipe still sets the notice, is reported and is not confirmed to the server`() = runTest {
        AccountHarness().use { h ->
            h.existingAccount()
            h.wipe.checkResult = DavResult.Ok(true)
            h.wiper.failWith = IllegalStateException("disk problem")
            assertFailsWith<IllegalStateException> { h.accountService.authenticationRejected() }
            assertTrue(h.settings.settings.value.wipeNoticePending)
            assertEquals(emptyList(), h.wipe.successes)
            assertTrue("db-close" in h.log.events, "later steps were still tried")
        }
    }
}
