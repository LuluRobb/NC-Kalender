@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.login.LoginCredentials
import de.lulurobb.nckalender.remote.login.LoginPollResult
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * KO-08, architektur 16.6: the setup flow is stopped before the process leaves its account slot ([SetupFlow.abortForLeave]),
 * so that a login that is being finished cannot store credentials or an account row in a slot that is being abandoned.
 */
class SetupFlowLeaveTest {

    private val approved = DavResult.Ok(LoginPollResult.Approved(LoginCredentials(BASE, "alice-login", "new-app-password")))

    /** A flow on its own dispatcher, so that a test can queue a coroutine in front of the continuation of the flow. */
    private fun TestScope.flowOf(h: AccountHarness, dispatcher: kotlinx.coroutines.CoroutineDispatcher): SetupFlow =
        SetupFlow(
            dispatcher = dispatcher, remote = h.remote, accounts = h.accounts, credentialStore = h.credentials, pendingLogins = h.pendingLogins,
            syncScheduler = h.scheduler, syncControl = h.control, time = h.clock,
            ticker = { testScheduler.currentTime * 1_000_000L },
            pollInterval = Duration.ofSeconds(2), ioDispatcher = h.ioDispatcher,
        )

    @Test
    fun `a leave while the credentials are being stored takes them back, writes no account row and does not unblock the sync`() = runTest {
        harness().use { h ->
            val dispatcher = StandardTestDispatcher(testScheduler)
            val flow = flowOf(h, dispatcher)
            h.loginFlow.pollScript += approved
            // The save of the credentials is where the promotion is in flight: the leave runs on the flow's dispatcher before the
            // promotion goes on.
            h.credentials.onSave = { launch(dispatcher) { flow.abortForLeave() } }

            flow.start()
            advanceUntilIdle()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()

            assertNull(h.accounts.account(), "no account row in the abandoned slot")
            assertNull(h.credentials.stored, "no credentials in the abandoned slot")
            assertEquals(0, h.control.unblockCount, "the sync is not unblocked after the leave")
            assertEquals(emptyList(), h.scheduler.requests)
            assertTrue(flow.view.value !is SetupView.Done)
            // The stored login with its candidate stays for the caller, who revokes it.
            assertNotNull(h.pendingLogins.load()?.candidate)
            flow.close()
        }
    }

    @Test
    fun `a leave while the discovery runs stops it, nothing is stored, and a failed leave continues from the stored login`() = runTest {
        harness().use { h ->
            val dispatcher = StandardTestDispatcher(testScheduler)
            val flow = flowOf(h, dispatcher)
            h.loginFlow.pollScript += approved
            h.dav.onPrincipal = { awaitCancellation() }
            flow.start()
            advanceUntilIdle()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertIs<SetupView.Discovering>(flow.view.value)

            flow.abortForLeave()
            advanceUntilIdle()

            assertNull(h.accounts.account())
            assertNull(h.credentials.stored)
            assertEquals(0, h.control.unblockCount)
            assertEquals(0, h.appPassword.revokes, "abortForLeave never revokes, the caller decides")
            assertNotNull(h.pendingLogins.load()?.candidate)

            // The leave failed: the flow is taken back and finishes the setup from the stored candidate.
            h.dav.onPrincipal = {}
            flow.resumeAfterLeave()
            advanceUntilIdle()

            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(AccountState.ACTIVE, h.accounts.account()!!.state)
            assertNotNull(h.credentials.stored)
            assertEquals(1, h.control.unblockCount)
            assertEquals(listOf(SyncTrigger.SETUP), h.scheduler.requests)
            flow.close()
        }
    }

    @Test
    fun `after a leave the flow ignores every call`() = runTest {
        harness().use { h ->
            val flow = flowOf(h, StandardTestDispatcher(testScheduler))
            flow.start()
            advanceUntilIdle()

            flow.abortForLeave()
            flow.submitAddress("cloud.example.org")
            flow.start()
            advanceUntilIdle()

            assertEquals(emptyList(), h.status.calls)
            assertEquals(emptyList(), h.loginFlow.startCalls)
            flow.close()
        }
    }

    @Test
    fun `a flow that was stopped for a teardown is never resumed`() = runTest {
        harness().use { h ->
            val flow = flowOf(h, StandardTestDispatcher(testScheduler))
            flow.start()
            advanceUntilIdle()

            flow.abortForTeardown()
            flow.resumeAfterLeave()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()

            assertEquals(emptyList(), h.status.calls)
            flow.close()
        }
    }

    @Test
    fun `resuming a flow that was not stopped changes nothing`() = runTest {
        harness().use { h ->
            val flow = flowOf(h, StandardTestDispatcher(testScheduler))
            flow.start()
            advanceUntilIdle()
            val view = flow.view.value

            flow.resumeAfterLeave()
            advanceUntilIdle()

            assertEquals(view, flow.view.value)
            assertEquals(emptyList(), h.status.calls)
            flow.close()
        }
    }
}
