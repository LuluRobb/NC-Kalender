@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.login.LoginCredentials
import de.lulurobb.nckalender.remote.login.LoginPollResult
import de.lulurobb.nckalender.remote.login.ServerStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The review fixes M1 to M3 and the minor findings of the setup flow (KO-02 to KO-05). */
class SetupFlowRobustnessTest {

    private fun approved(login: String = "alice-login", password: String = "new-app-password") =
        DavResult.Ok(LoginPollResult.Approved(LoginCredentials(BASE, login, password)))

    private suspend fun TestScope.setup(block: suspend AccountHarness.(SetupFlow, MutableList<SetupView>) -> Unit) {
        harness().use { h ->
            val flow = h.setupFlow(this)
            val views = recordViews(flow)
            h.block(flow, views)
        }
    }

    private val candidate = Credentials(BASE, "alice-login", "new-app-password")

    private fun pendingWithCandidate(creds: Credentials = candidate) =
        PendingLogin(BASE, "$BASE/login/flow/abc", "consumed-token", T0.minus(Duration.ofMinutes(2)), "30.0.2", true, creds)

    // ---- M1: re-login derived from the account ----

    @Test
    fun `M1 cancel in the checking state keeps the re-login`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            status.onCheck = { awaitCancellation() }
            flow.start(relogin = true)
            runCurrent()
            assertEquals(SetupView.CheckingServer, flow.view.value)
            flow.cancel()
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, null, true), flow.view.value)
            assertEquals(emptyList(), loginFlow.startCalls)
        }
    }

    @Test
    fun `M1 cancel in the discovering state keeps the re-login and revokes the candidate`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            loginFlow.pollScript += approved()
            dav.onPrincipal = { awaitCancellation() }
            flow.start(relogin = true)
            runCurrent()
            assertEquals(SetupView.Discovering, flow.view.value)
            flow.cancel()
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, null, true), flow.view.value)
            assertEquals(1, appPassword.revokes, "cancelling after the approval revokes the new app password")
            assertEquals(candidate, appPassword.created.single().second)
            assertNull(pendingLogins.load())
            assertEquals("old-app-password", credentials.stored!!.appPassword)
        }
    }

    @Test
    fun `M1 cancel in the done state changes nothing`() = runTest {
        setup { flow, _ ->
            loginFlow.pollScript += approved()
            flow.start()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            flow.cancel()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(AccountState.ACTIVE, accounts.account()!!.state)
            assertEquals(0, appPassword.revokes)
            assertNotNull(credentials.stored)
        }
    }

    @Test
    fun `M1 an address submitted before start cannot replace the account of another user`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            flow.submitAddress("evil.example.org")
            flow.start()
            advanceUntilIdle()
            assertTrue(status.calls.all { it == BASE }, "only the stored address is ever checked: ${status.calls}")
            assertTrue(loginFlow.startCalls.all { it == BASE })
            assertEquals(SetupView.EnterServer(BASE, SetupError.EXPIRED, true), flow.view.value)
        }
    }

    @Test
    fun `M1 with an account every discovery checks server and user, also after a cancel and a second try`() = runTest {
        setup { flow, _ ->
            existingAccount(userId = "alice", state = AccountState.AUTH_INVALID)
            dav.principalHref = DavResult.Ok("/remote.php/dav/principals/users/bob/")
            loginFlow.pollScript += approved(login = "bob-login", password = "bobs-password")
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.OTHER_ACCOUNT, true), flow.view.value)
            flow.cancel()
            advanceUntilIdle()
            loginFlow.pollScript += approved(login = "bob-login", password = "bobs-second")
            flow.submitAddress("evil.example.org")
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.OTHER_ACCOUNT, true), flow.view.value)
            assertEquals("alice", accounts.account()!!.userId)
            assertEquals("old-app-password", credentials.stored!!.appPassword)
            assertEquals(2, appPassword.revokes, "both foreign app passwords were revoked")
        }
    }

    @Test
    fun `M1 start with relogin on a working account and a submitted address do nothing`() = runTest {
        setup { flow, _ ->
            existingAccount()
            flow.start(relogin = true)
            advanceUntilIdle()
            flow.submitAddress("evil.example.org")
            advanceUntilIdle()
            assertEquals(emptyList(), status.calls)
            assertEquals(emptyList(), loginFlow.startCalls)
            assertEquals(emptyList(), loginFlow.polls)
            assertEquals(SetupView.EnterServer("", null, false), flow.view.value, "the view was not touched")
            assertEquals("old-app-password", credentials.stored!!.appPassword)
        }
    }

    @Test
    fun `M1 start twice runs one login`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            flow.start(relogin = true)
            flow.start(relogin = true)
            advanceTimeBy(10_000)
            assertEquals(1, loginFlow.startCalls.size)
            assertTrue(loginFlow.polls.size in 4..6, "one poll loop, not two: ${loginFlow.polls.size}")
        }
    }

    // ---- M2: candidate slot ----

    @Test
    fun `M2 the new credentials are not live while the user id is unverified`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            loginFlow.pollScript += approved()
            var liveDuringDiscovery: Credentials? = null
            var candidateDuringDiscovery: Credentials? = null
            dav.onPrincipal = {
                liveDuringDiscovery = credentials.stored
                candidateDuringDiscovery = pendingLogins.load()?.candidate
            }
            flow.start(relogin = true)
            advanceUntilIdle()
            assertEquals("old-app-password", liveDuringDiscovery!!.appPassword)
            assertEquals(candidate, candidateDuringDiscovery)
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(candidate, credentials.stored)
        }
    }

    @Test
    fun `M2 a restart between saving the candidate and the discovery resumes the setup`() = runTest {
        setup { flow, _ ->
            pendingLogins.save(PendingLogin(BASE, "$BASE/login/flow/abc", "consumed-token", T0.minus(Duration.ofMinutes(2)), "30.0.2", false, candidate))
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(emptyList(), loginFlow.polls)
            assertEquals(candidate, credentials.stored)
        }
    }

    @Test
    fun `M2 a restart between saving the candidate and the discovery resumes the re-login`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            pendingLogins.save(pendingWithCandidate())
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(emptyList(), loginFlow.polls)
            assertEquals(emptyList(), loginFlow.startCalls)
            assertEquals(candidate, credentials.stored)
            assertEquals(AccountState.ACTIVE, accounts.account()!!.state)
            assertNull(pendingLogins.load())
        }
    }

    @Test
    fun `M2 a re-login retry after a failed discovery uses the candidate and starts no second login`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            dav.principalHref = DavResult.Failed(RemoteFailure.Unreachable)
            loginFlow.pollScript += approved()
            flow.start(relogin = true)
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.UNREACHABLE, true), flow.view.value)
            assertEquals("old-app-password", credentials.stored!!.appPassword, "the original credentials are intact")
            assertEquals(candidate, pendingLogins.load()!!.candidate)

            dav.principalHref = DavResult.Ok("/remote.php/dav/principals/users/alice/")
            flow.start(relogin = true)
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(1, loginFlow.startCalls.size)
            assertEquals(1, loginFlow.polls.size)
            assertEquals(candidate, credentials.stored)
        }
    }

    @Test
    fun `M2 another user after a retry changes nothing and revokes the candidate`() = runTest {
        setup { flow, _ ->
            existingAccount(userId = "alice", state = AccountState.AUTH_INVALID)
            dav.principalHref = DavResult.Failed(RemoteFailure.Unreachable)
            loginFlow.pollScript += approved(login = "bob-login", password = "bobs-password")
            flow.start()
            advanceUntilIdle()
            dav.principalHref = DavResult.Ok("/remote.php/dav/principals/users/bob/")
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.OTHER_ACCOUNT, true), flow.view.value)
            assertEquals(1, appPassword.revokes)
            assertEquals("old-app-password", credentials.stored!!.appPassword)
            assertEquals(AccountState.AUTH_INVALID, accounts.account()!!.state)
            assertNull(pendingLogins.load())
        }
    }

    @Test
    fun `M2 a changed address revokes and deletes the candidate and starts a new login`() = runTest {
        setup { flow, _ ->
            dav.principalHref = DavResult.Failed(RemoteFailure.Unreachable)
            loginFlow.pollScript += approved()
            flow.start()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertNotNull(pendingLogins.load()!!.candidate)

            val other = "https://other.example.org"
            status.result = ok(ServerStatus(other, "30.0.2", false, false, hostChanged = false))
            dav.principalHref = DavResult.Ok("/remote.php/dav/principals/users/alice/")
            loginFlow.pollScript += approved(password = "second")
            flow.submitAddress(other)
            advanceUntilIdle()
            assertEquals(1, appPassword.revokes, "the old candidate was revoked")
            assertEquals(BASE, appPassword.created.first().first)
            assertEquals(listOf(BASE, other), loginFlow.startCalls)
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(other, credentials.stored!!.server)
        }
    }

    @Test
    fun `minor 2 401 and 403 during the discovery are not accepted logins, not unexpected responses`() = runTest {
        setup { flow, _ ->
            for (failure in listOf(RemoteFailure.AuthInvalid, RemoteFailure.Forbidden)) {
                dav.principalHref = DavResult.Failed(failure)
                loginFlow.pollScript += approved()
                flow.start()
                flow.submitAddress("cloud.example.org")
                advanceUntilIdle()
                assertEquals(SetupView.EnterServer(BASE, SetupError.LOGIN_NOT_ACCEPTED, false), flow.view.value, failure.toString())
                assertNull(pendingLogins.load())
                assertNull(credentials.stored)
            }
        }
    }

    // ---- M3: failures, cancellation, threading ----

    @Test
    fun `M3 a throwing store when the login is stored ends in a storage error and no polling`() = runTest {
        setup { flow, _ ->
            pendingLogins.saveFailure = IllegalStateException("disk")
            flow.start()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer("cloud.example.org", SetupError.LOCAL_STORAGE_FAILED, false), flow.view.value)
            assertEquals(emptyList(), loginFlow.polls)
            pendingLogins.saveFailure = null
            loginFlow.pollScript += approved()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value, "the flow is alive after the failure")
        }
    }

    @Test
    fun `M3 the approved answer is saved before any store is read and a failing save is reported`() = runTest {
        setup { flow, _ ->
            loginFlow.pollScript += approved()
            val loadsAtSave = mutableListOf<Pair<Int, Int>>()
            pendingLogins.onSave = {
                loadsAtSave += pendingLogins.loadCount to credentials.loadCount
                // the first save is the login start; the second is the candidate: it fails
                if (pendingLogins.saveCount >= 1) pendingLogins.saveFailure = IllegalStateException("disk")
            }
            flow.start()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(2, loadsAtSave.size)
            assertEquals(loadsAtSave[0], loadsAtSave[1], "no store read between the start of the login and the save of the answer")
            assertEquals(SetupView.EnterServer(BASE, SetupError.LOCAL_STORAGE_FAILED, false), flow.view.value)
            assertFalse(flow.deviceEntryMayRemain.value, "the revoke worked, no device entry remains")
            assertEquals(1, appPassword.revokes)
            assertNull(credentials.stored)
        }
    }

    @Test
    fun `M3 a failing save and a failing revoke say that a device entry may remain`() = runTest {
        setup { flow, _ ->
            appPassword.revokeResult = DavResult.Failed(RemoteFailure.Unreachable)
            loginFlow.pollScript += approved()
            // the first save (login start) works, the second (the candidate) fails
            pendingLogins.onSave = { if (pendingLogins.saveCount >= 1) pendingLogins.saveFailure = IllegalStateException("disk") }
            flow.start()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(SetupError.LOCAL_STORAGE_FAILED, (flow.view.value as SetupView.EnterServer).error)
            assertTrue(flow.deviceEntryMayRemain.value)
        }
    }

    @Test
    fun `M3 a throwing credential store at promotion is an error and the retry works from the candidate`() = runTest {
        setup { flow, _ ->
            loginFlow.pollScript += approved()
            credentials.saveFailure = IllegalStateException("keystore")
            flow.start()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.LOCAL_STORAGE_FAILED, false), flow.view.value)
            assertNull(accounts.account(), "no account row without live credentials")
            assertNotNull(pendingLogins.load()!!.candidate)

            credentials.saveFailure = null
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(1, loginFlow.startCalls.size)
            assertEquals(candidate, credentials.stored)
        }
    }

    @Test
    fun `M3 a throwing database at the discovery is an error, not a hanging state`() = runTest {
        setup { flow, _ ->
            loginFlow.pollScript += approved()
            dav.onPrincipal = { env.driver.close() }
            flow.start()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.LOCAL_STORAGE_FAILED, false), flow.view.value)
        }
    }

    @Test
    fun `M3 unreadable pending login or credentials start no second login`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            pendingLogins.loadFailure = CredentialsUnavailableException()
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.LOCAL_STORAGE_FAILED, true), flow.view.value)
            assertEquals(emptyList(), loginFlow.startCalls)
            assertEquals(emptyList(), status.calls)
        }
    }

    @Test
    fun `unavailable credentials do not turn a working account into a login`() = runTest {
        setup { flow, _ ->
            existingAccount()
            credentials.unavailable = true
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(AccountState.ACTIVE, accounts.account()!!.state)
            assertEquals(emptyList(), loginFlow.startCalls)
        }
    }

    @Test
    fun `M3 background right when the answer arrives loses nothing and the foreground resumes the discovery`() = runTest {
        setup { flow, views ->
            loginFlow.pollScript += approved()
            // the background command is queued while the answer is being saved (the second save is the candidate)
            pendingLogins.onSave = { if (pendingLogins.saveCount >= 1) flow.onBackground() }
            flow.start()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(SetupView.Discovering, flow.view.value, "cancelled right after the approval: no hanging poll, the view says where it is")
            assertEquals(candidate, pendingLogins.load()!!.candidate, "the answer was saved")
            assertNull(credentials.stored)
            assertEquals(1, loginFlow.polls.size)

            pendingLogins.onSave = {}
            flow.onForeground()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(1, loginFlow.polls.size, "the consumed token was never polled again")
            assertEquals(candidate, credentials.stored)
            assertEquals(SetupView.Done, views.last())
        }
    }

    @Test
    fun `M3 a second start while discovering resumes from the candidate and does not poll a consumed token`() = runTest {
        setup { flow, _ ->
            loginFlow.pollScript += approved()
            val release = CompletableDeferred<Unit>()
            dav.onPrincipal = { if (dav.principalCalls == 1) release.await() }
            flow.start()
            flow.submitAddress("cloud.example.org")
            runCurrent()
            assertEquals(SetupView.Discovering, flow.view.value)
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(1, loginFlow.polls.size)
            assertEquals(1, loginFlow.startCalls.size)
        }
    }

    @Test
    fun `M3 the flow state is confined to one thread and survives hammering from many threads`() = runBlocking {
        val h = AccountHarness(Dispatchers.Default)
        h.use {
            h.existingAccount(state = AccountState.AUTH_INVALID)
            h.loginFlow.pollScript += approved()
            val flow = h.threadedSetupFlow(Dispatchers.Default.limitedParallelism(1))
            flow.start(relogin = true)
            val threads = (1..4).map { t ->
                Thread {
                    repeat(150) { i ->
                        if ((i + t) % 2 == 0) flow.onBackground() else flow.onForeground()
                    }
                }
            }
            threads.forEach { it.start() }
            threads.forEach { it.join() }
            flow.onForeground()
            withTimeout(20_000) {
                while (flow.view.value !is SetupView.Done) {
                    flow.onForeground()
                    kotlinx.coroutines.delay(20)
                }
            }
            assertEquals(1, h.credentials.saves.size, "promoted exactly once")
            assertEquals(h.credentials.stored, Credentials(BASE, "alice-login", "new-app-password"))
            assertEquals(AccountState.ACTIVE, h.accounts.account()!!.state)
            assertNull(h.pendingLogins.load())
        }
    }

    // ---- minor findings ----

    @Test
    fun `minor 1 a re-login needs exactly the stored base address`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            status.result = ok(ServerStatus("$BASE/nextcloud", "30.0.2", false, false, hostChanged = false))
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.HOST_CHANGED, true), flow.view.value)
            assertEquals(emptyList(), loginFlow.startCalls)
        }
    }

    @Test
    fun `minor 2 an unreachable server while polling is shown in the waiting state and the polling goes on`() = runTest {
        setup { flow, views ->
            loginFlow.pollScript += listOf(DavResult.Failed(RemoteFailure.Unreachable), DavResult.Failed(RemoteFailure.Unreachable), DavResult.Ok(LoginPollResult.Pending))
            flow.start()
            flow.submitAddress("cloud.example.org")
            runCurrent()
            assertEquals(true, (flow.view.value as SetupView.WaitingForBrowser).serverUnreachable)
            advanceTimeBy(30_000)
            assertEquals(false, (flow.view.value as SetupView.WaitingForBrowser).serverUnreachable, "back to normal after an answer")
            assertTrue(views.filterIsInstance<SetupView.WaitingForBrowser>().any { it.serverUnreachable })
        }
    }

    @Test
    fun `minor 6 a re-login resets the stored login rejected problem`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            env.db.syncStateQueries.recordSyncAttempt(1L, false, false, SyncProblem.AUTH_INVALID.name, 5L)
            loginFlow.pollScript += approved()
            flow.start(relogin = true)
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            val row = env.db.syncStateQueries.selectSyncState().executeAsOne()
            assertNull(row.problem)
            assertEquals(listOf(SyncTrigger.SETUP), scheduler.requests)
        }
    }

    @Test
    fun `minor 8 opening the browser is a one-shot event, not derived from the state`() = runTest {
        setup { flow, _ ->
            val opened = mutableListOf<String>()
            flow.openBrowser.onEach { opened += it }.launchIn(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
            flow.start()
            flow.submitAddress("cloud.example.org")
            runCurrent()
            assertEquals(listOf("$BASE/index.php/login/v2/flow/login-token"), opened)
            flow.onBackground()
            flow.onForeground()
            advanceTimeBy(5_000)
            assertEquals(1, opened.size, "a return to the foreground does not open it again")
        }
    }

    @Test
    fun `minor 8 a stored login continued after a restart does not open the browser by itself`() = runTest {
        setup { flow, _ ->
            val opened = mutableListOf<String>()
            flow.openBrowser.onEach { opened += it }.launchIn(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
            pendingLogins.save(PendingLogin(BASE, "$BASE/login/flow/abc", "tok", T0.minusSeconds(60), "30.0.2"))
            flow.start()
            runCurrent()
            assertIs<SetupView.WaitingForBrowser>(flow.view.value)
            assertEquals(emptyList(), opened)
        }
    }

    @Test
    fun `minor 9 a stale pending login is cleared when an active account returns done`() = runTest {
        setup { flow, _ ->
            existingAccount()
            pendingLogins.save(PendingLogin(BASE, "$BASE/login/flow/abc", "tok", T0.minusSeconds(60)))
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertNull(pendingLogins.load())
        }
    }

    @Test
    fun `E an active account without loadable credentials is treated as a re-login`() = runTest {
        setup { flow, _ ->
            existingAccount()
            credentials.stored = null
            flow.start()
            runCurrent()
            assertEquals(AccountState.AUTH_INVALID, accounts.account()!!.state)
            assertIs<SetupView.WaitingForBrowser>(flow.view.value)
            assertTrue((flow.view.value as SetupView.WaitingForBrowser).relogin)
            assertEquals(listOf(BASE), status.calls)
        }
    }

    @Test
    fun `SE-02 the address input hides the prefilled address in toString`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            status.result = failed(RemoteFailure.Unreachable)
            flow.start()
            advanceUntilIdle()
            assertFalse("example.org" in flow.view.value.toString())
        }
    }
}
