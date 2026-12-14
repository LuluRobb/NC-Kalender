@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import kotlinx.coroutines.test.runTest
import java.time.Instant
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
                assertTrue(h.marker.pending, "marker stays after: ${fault.name}")

                // the next process: the database must not be needed (it is unusable here), no closer call, new objects
                h.env.driver.close()
                fault.remove(h)
                val closesBefore = h.databaseClosed
                assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown(), fault.name)
                assertEquals(closesBefore, h.databaseClosed, "the closer is not called at app start: ${fault.name}")
                assertNull(h.credentials.stored, fault.name)
                assertNull(h.pendingLogins.load(), fault.name)
                assertFalse(h.marker.pending, fault.name)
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
            val teardown = AccountTeardown(h.control, h.scheduler, h.alarms, h.notifier, h.credentials, h.pendingLogins, closer, h.wiper, h.settings, h.marker, h.remote, h.ioDispatcher)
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
                assertTrue(h.settingsStore.settings.value.wipeNoticePending && h.marker.pending)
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
                if (seen == null) seen = h.marker.pending to h.settingsStore.settings.value.wipeNoticePending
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
            h.marker.kind = TeardownKind.LOGOUT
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
            assertTrue(h.marker.pending)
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

    // ---- the marker port (KO-06, KO-09, KO-10) ----

    @Test
    fun `KO-06 the marker is set first, completed last and the kind comes from the marker at the start`() = runTest {
        harness().use { h ->
            h.existingAccount()
            var markerAtWipe: TeardownKind? = null
            h.wiper.onWipe = { markerAtWipe = h.marker.kind }
            h.credentials.clearFailure = boom
            assertFalse(h.teardown.run(TeardownKind.LOGOUT, awaitSyncRun = true).complete)
            assertEquals(TeardownKind.LOGOUT, markerAtWipe)
            assertEquals(0, h.marker.completeCount, "the marker stays when the credentials could not be deleted")

            h.credentials.clearFailure = null
            assertEquals(TeardownKind.LOGOUT, h.marker.kind)
            assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown())
            assertNull(h.marker.kind)
            assertEquals(1, h.marker.completeCount)
            assertFalse(h.settingsStore.settings.value.wipeNoticePending, "a logout sets no wipe notice")
        }
    }

    @Test
    fun `KO-09 a remote wipe sets the notice after the marker and the start-up completion sets it again`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.wiper.failWith = boom
            assertFalse(h.teardown.run(TeardownKind.REMOTE_WIPE, awaitSyncRun = false, wipeCredentials = h.credentials.stored).complete)
            assertEquals(TeardownKind.REMOTE_WIPE, h.marker.kind)
            assertTrue(h.settingsStore.settings.value.wipeNoticePending)

            // the app died between the marker and the notice: only the marker survived
            h.settings.setWipeNoticePending(false)
            h.wiper.failWith = null
            assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown())
            assertTrue(h.settingsStore.settings.value.wipeNoticePending, "the completion sets the notice again")
            assertEquals(1, h.wipe.successes.size, "the kind REMOTE_WIPE from the marker is confirmed")
            assertNull(h.marker.kind)
        }
    }

    @Test
    fun `a failing completion keeps the marker and the next start finishes it`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.marker.completeFailure = boom
            val report = h.teardown.run(TeardownKind.LOGOUT, awaitSyncRun = true)
            assertFalse(report.complete)
            assertNull(h.credentials.stored, "the steps before the marker completion ran")
            assertTrue(h.marker.pending)

            h.marker.completeFailure = null
            assertEquals(PendingTeardownResult.COMPLETED, h.restartedTeardown().completePendingTeardown())
            assertNull(h.marker.kind)
        }
    }

    @Test
    fun `KO-06 a marker that cannot be written ends the teardown before any destructive step, for a logout and a remote wipe`() = runTest {
        for (kind in TeardownKind.entries) {
            harness().use { h ->
                h.existingAccount()
                h.prepare()
                h.marker.markFailure = boom

                val report = h.teardown.run(kind, awaitSyncRun = true, wipeCredentials = h.credentials.stored) { h.log.add("hook") }

                assertFalse(report.complete, kind.name)
                assertEquals(boom, report.failure, kind.name)
                assertTrue(report.markerFailed, kind.name)
                assertEquals(emptyList(), h.log.events, "nothing ran, not even the stop of the sync or the revoke hook: $kind")
                assertNotNull(h.credentials.stored, kind.name)
                assertNotNull(h.pendingLogins.load(), kind.name)
                assertNotNull(h.accounts.account(), kind.name)
                assertFalse(h.teardown.databaseClosed, "the database stays usable: $kind")
                assertFalse(h.settingsStore.settings.value.wipeNoticePending, "no wipe notice without a marker: $kind")
                assertEquals(0, h.scheduler.cancelAllCount, kind.name)

                // The next try with a working marker does the whole teardown.
                h.marker.markFailure = null
                assertTrue(h.teardown.run(kind, awaitSyncRun = true, wipeCredentials = h.credentials.stored).complete, kind.name)
                assertNull(h.credentials.stored, kind.name)
            }
        }
    }

    @Test
    fun `a marker that cannot be written also stops the completion at the start before anything is erased`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.marker.kind = TeardownKind.LOGOUT
            h.marker.markFailure = boom

            assertEquals(PendingTeardownResult.STILL_INCOMPLETE, h.restartedTeardown().completePendingTeardown())

            assertNotNull(h.credentials.stored)
            assertEquals(emptyList(), h.log.events)
            assertTrue(h.marker.pending)
        }
    }

    @Test
    fun `16-12 a slot without a registry entry has nothing to protect, the teardown goes on without a marker`() = runTest {
        harness().use { h ->
            h.existingAccount()
            // The account row was never mirrored into the registry: mark and complete find no entry and change nothing.
            val store = registryOf(2, active = 2)
            val before = store.state.value

            val report = h.teardownFor(RegistryTeardownMarker(store, 1)).run(TeardownKind.LOGOUT, awaitSyncRun = true)

            assertTrue(report.complete)
            assertNull(h.credentials.stored)
            assertEquals(before, store.state.value)
        }
    }

    @Test
    fun `a registry that cannot be written is a marker failure and ends the teardown without erasing`() = runTest {
        harness().use { h ->
            h.existingAccount()
            val store = registryOf(1, 2, active = 1)
            store.writeFailure = java.io.IOException("disk full")

            val report = h.teardownFor(RegistryTeardownMarker(store, 1)).run(TeardownKind.LOGOUT, awaitSyncRun = true)

            assertFalse(report.complete)
            assertNotNull(h.credentials.stored)
            assertEquals(emptyList(), h.log.events)
            assertEquals(1, store.state.value!!.activeKey)
        }
    }

    @Test
    fun `without a pending kind in the marker the start-up completion ignores stale device flags`() = runTest {
        harness().use { h ->
            h.existingAccount()
            h.settings.setWipeNoticePending(true)
            assertEquals(PendingTeardownResult.NONE_PENDING, h.restartedTeardown().completePendingTeardown())
            assertEquals(emptyList(), h.log.events)
            assertNotNull(h.credentials.stored)
        }
    }

    // ---- with the registry marker (KO-06, KO-10) ----

    private fun registryOf(vararg keys: Int, active: Int) = InMemoryAccountRegistryStore(
        AccountRegistryState(
            accounts = keys.map {
                RegisteredAccount(it, "https://example.org/n$it", "login$it", "user$it", null, authInvalid = false, lastActiveAt = Instant.ofEpochSecond(1_000L * it))
            },
            activeKey = active,
            nextKey = keys.max() + 1,
        ),
    )

    private fun AccountHarness.teardownFor(marker: TeardownMarker) =
        AccountTeardown(control, scheduler, alarms, notifier, credentials, pendingLogins, closer, wiper, settings, marker, remote, ioDispatcher)

    @Test
    fun `KO-06 a logout of the active account switches the registry to the most recent other account and removes the entry`() = runTest {
        harness().use { h ->
            h.existingAccount()
            val store = registryOf(1, 2, 3, active = 1)
            val teardown = h.teardownFor(RegistryTeardownMarker(store, 1))
            assertTrue(teardown.run(TeardownKind.LOGOUT, awaitSyncRun = true).complete)
            val state = store.state.value!!
            assertEquals(listOf(2, 3), state.accounts.map { it.key })
            assertEquals(3, state.activeKey, "the most recently used other account is active")
            assertEquals(4, state.nextKey)
        }
    }

    @Test
    fun `KO-06 a crash in a teardown with the registry marker leaves the entry marked and the next start finishes it`() = runTest {
        harness().use { h ->
            h.existingAccount()
            val store = registryOf(1, 2, active = 1)
            h.wiper.failWith = boom
            assertFalse(h.teardownFor(RegistryTeardownMarker(store, 1)).run(TeardownKind.REMOTE_WIPE, awaitSyncRun = false, wipeCredentials = h.credentials.stored).complete)
            var state = store.state.value!!
            assertEquals(TeardownKind.REMOTE_WIPE, state.accounts.first { it.key == 1 }.teardown)
            assertEquals(2, state.activeKey, "the app never starts in the account that is being removed")
            assertTrue(h.settingsStore.settings.value.wipeNoticePending)

            h.wiper.failWith = null
            val restarted = h.teardownFor(RegistryTeardownMarker(store, 1))
            assertEquals(PendingTeardownResult.COMPLETED, restarted.completePendingTeardown())
            assertEquals(PendingTeardownResult.NONE_PENDING, restarted.completePendingTeardown())
            state = store.state.value!!
            assertEquals(listOf(2), state.accounts.map { it.key })
            assertEquals(2, state.activeKey)
        }
    }

    @Test
    fun `KO-10 the teardown of an inactive account leaves the active account alone`() = runTest {
        harness().use { h ->
            h.existingAccount()
            val store = registryOf(1, 2, active = 2)
            assertTrue(h.teardownFor(RegistryTeardownMarker(store, 1)).run(TeardownKind.LOGOUT, awaitSyncRun = true).complete)
            val state = store.state.value!!
            assertEquals(listOf(2), state.accounts.map { it.key })
            assertEquals(2, state.activeKey)
        }
    }
}
