@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** KO-06, 7.11, 7.2: the teardown is crash consistent and can be finished at the next start (B2). */
class AccountTeardownTest {

    private class Fault(val name: String, val install: (AccountHarness) -> Unit, val remove: (AccountHarness) -> Unit)

    private val boom = IllegalStateException("simulated death")

    private val faults = listOf(
        Fault("alarm cancel", { it.alarms.failWith = boom }, { it.alarms.failWith = null }),
        Fault("file wipe", { it.wiper.failWith = boom }, { it.wiper.failWith = null }),
        Fault("pending login clear", { it.pendingLogins.clearFailure = boom }, { it.pendingLogins.clearFailure = null }),
        Fault("credentials clear", { it.credentials.clearFailure = boom }, { it.credentials.clearFailure = null }),
    )

    private fun AccountHarness.prepare() {
        pendingLogins.save(PendingLogin(BASE, "$BASE/login", "tok", clock.now()))
    }

    @Test
    fun `B2 a death after each step leaves the marker and finishes at the next start for a logout`() = runTest {
        for (fault in faults) {
            harness().use { h ->
                h.existingAccount()
                h.prepare()
                fault.install(h)
                val report = h.teardown.run(TeardownKind.LOGOUT, awaitSyncRun = true)
                assertFalse(report.complete, fault.name)
                assertTrue(h.settingsStore.settings.value.teardownPending, "marker stays after: ${fault.name}")

                // the next process: the database must not be needed (it is unusable here), no closer call, new objects
                h.env.driver.close()
                fault.remove(h)
                val closesBefore = h.databaseClosed
                assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown(), fault.name)
                assertEquals(closesBefore, h.databaseClosed, "the closer is not called at app start: ${fault.name}")
                assertNull(h.credentials.stored, fault.name)
                assertNull(h.pendingLogins.load(), fault.name)
                assertFalse(h.settingsStore.settings.value.teardownPending, fault.name)
                assertEquals(PendingTeardownResult.NONE_PENDING, h.restartedTeardown().completePendingTeardown())
            }
        }
    }

    @Test
    fun `B2 a failing database closer leaves the marker and the retry finishes`() = runTest {
        harness().use { h ->
            h.existingAccount()
            var failing = true
            val closer = DatabaseCloser {
                h.log.add("db-close")
                if (failing) throw boom
            }
            val teardown = AccountTeardown(h.control, h.scheduler, h.alarms, h.notifier, h.credentials, h.pendingLogins, closer, h.wiper, h.settings, h.remote, h.ioDispatcher)
            assertFalse(teardown.run(TeardownKind.LOGOUT, awaitSyncRun = true).complete)
            assertTrue(teardown.databaseClosed, "nothing reads the database after the first attempt to close it")
            assertNotNull(h.credentials.stored)
            failing = false
            assertEquals(PendingTeardownResult.COMPLETED, teardown.completePendingTeardown())
            assertNull(h.credentials.stored)
        }
    }

    @Test
    fun `B2 a death after each step of a remote wipe is confirmed once the data is gone`() = runTest {
        for (fault in faults.filter { it.name != "credentials clear" }) {
            harness().use { h ->
                h.existingAccount()
                h.prepare()
                fault.install(h)
                val creds = h.credentials.stored!!
                val report = h.teardown.run(TeardownKind.REMOTE_WIPE, awaitSyncRun = false, wipeCredentials = creds)
                assertFalse(report.complete, fault.name)
                assertTrue(h.settingsStore.settings.value.wipeNoticePending && h.settingsStore.settings.value.teardownPending)
                fault.remove(h)
                assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown(), fault.name)
                // a failure before the confirmation: confirmed once, at the start; a failure after it: once more (harmless)
                assertEquals(if (fault.name == "pending login clear") 2 else 1, h.wipe.successes.size, fault.name)
                assertNull(h.credentials.stored)
                assertTrue(h.settingsStore.settings.value.wipeNoticePending, "the notice survives for the setup screen")
            }
        }
    }

    @Test
    fun `a wipe that failed in the credential step was confirmed already and is not confirmed twice on finishing`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.credentials.clearFailure = boom
            val report = h.teardown.run(TeardownKind.REMOTE_WIPE, awaitSyncRun = false, wipeCredentials = h.credentials.stored)
            assertFalse(report.complete)
            assertEquals(1, h.wipe.successes.size)
            h.credentials.clearFailure = null
            assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown())
            assertEquals(2, h.wipe.successes.size, "the finishing run confirms again, which is harmless for the server")
            assertNull(h.credentials.stored)
        }
    }

    @Test
    fun `the marker and the wipe notice are written in one step before anything else is touched`() = runTest {
        harness().use { h ->
            h.existingAccount()
            var seen: Pair<Boolean, Boolean>? = null
            h.control.stopFailure = null
            h.alarms.onSchedule = {
                if (seen == null) seen = h.settingsStore.settings.value.let { it.teardownPending to it.wipeNoticePending }
            }
            h.teardown.run(TeardownKind.REMOTE_WIPE, awaitSyncRun = false, wipeCredentials = h.credentials.stored)
            assertEquals(true to true, seen)
            assertEquals(listOf("block-sync", "cancel-sync-work"), h.log.events.take(2))
        }
    }

    @Test
    fun `finishing a logout that did not revoke sets the notice for the security settings`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wiper.failWith = boom
            assertFalse(h.teardown.run(TeardownKind.LOGOUT, awaitSyncRun = true).complete)
            h.wiper.failWith = null
            assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown())
            assertTrue(h.settingsStore.settings.value.revokeFailedNoticePending, "the revoke may not have happened")
            assertEquals(emptyList(), h.wipe.successes, "a logout is never confirmed as a wipe")
        }
    }

    @Test
    fun `without a marker the start-up entry point does nothing`() = runTest {
        harness().use { h ->
            h.existingAccount()
            assertEquals(PendingTeardownResult.NONE_PENDING, h.restartedTeardown().completePendingTeardown())
            assertEquals(emptyList(), h.log.events)
            assertNotNull(h.credentials.stored)
        }
    }

    @Test
    fun `a marker with nothing left to remove is finished and every step is idempotent`() = runTest {
        harness().use { h ->
            h.settings.setTeardownPending(true)
            assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown())
            assertEquals(PendingTeardownResult.NONE_PENDING, h.restartedTeardown().completePendingTeardown())
        }
    }

    @Test
    fun `unavailable credentials at start erase the data but keep the marker until they can be read`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wiper.failWith = boom
            h.teardown.run(TeardownKind.REMOTE_WIPE, awaitSyncRun = false, wipeCredentials = h.credentials.stored)
            h.wiper.failWith = null
            h.credentials.unavailable = true
            val confirmed = h.wipe.successes.size

            assertEquals(PendingTeardownResult.STILL_INCOMPLETE, h.restartedTeardown().completePendingTeardown())
            assertTrue(h.settingsStore.settings.value.teardownPending)
            assertNotNull(h.credentials.stored, "nothing was decided about the credentials")
            assertTrue("wipe-files" in h.log.events)
            assertEquals(confirmed, h.wipe.successes.size, "no confirmation without readable credentials")

            h.credentials.unavailable = false
            assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown())
            assertEquals(confirmed + 1, h.wipe.successes.size)
            assertNull(h.credentials.stored)
        }
    }

    @Test
    fun `the teardown does not stop a missing hook and ignores a failing one`() = runTest {
        harness().use { h ->
            h.existingAccount()
            val report = h.teardown.run(TeardownKind.LOGOUT, awaitSyncRun = true) { throw boom }
            assertTrue(report.complete)
            assertNull(h.credentials.stored)
        }
    }
}
