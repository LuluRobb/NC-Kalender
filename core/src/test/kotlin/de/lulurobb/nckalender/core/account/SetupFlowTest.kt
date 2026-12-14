@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.core.account

import de.lulurobb.nckalender.core.T0
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.login.LoginCredentials
import de.lulurobb.nckalender.remote.login.LoginPollResult
import de.lulurobb.nckalender.remote.login.ServerStatus
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope

/** KO-01 to KO-05, SE-01, SE-02: the setup flow of 7.2 and 7.3 steps 1 and 2 against fakes of the `:remote` interfaces. */
class SetupFlowTest {

    private fun approved(server: String? = BASE, login: String = "alice-login", password: String = "new-app-password") =
        DavResultOk(LoginPollResult.Approved(LoginCredentials(server, login, password)))

    private fun DavResultOk(value: LoginPollResult) = de.lulurobb.nckalender.remote.http.DavResult.Ok(value)

    private suspend fun TestScope.setup(block: suspend AccountHarness.(SetupFlow, MutableList<SetupView>) -> Unit) {
        harness().use { h ->
            val flow = h.setupFlow(this)
            val views = recordViews(flow)
            h.block(flow, views)
        }
    }

    private suspend fun TestScope.submit(flow: SetupFlow, text: String) {
        flow.submitAddress(text)
        advanceUntilIdle()
    }

    // ---- start ----

    @Test
    fun `KO-02 a fresh start asks for the address`() = runTest {
        setup { flow, views ->
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer("", null, false), flow.view.value)
            assertEquals(SetupView.EnterServer("", null, false), views.last())
        }
    }

    @Test
    fun `KO-01 an ACTIVE account needs no setup`() = runTest {
        setup { flow, _ ->
            existingAccount()
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
        }
    }

    // ---- address (SE-01, KO-05) ----

    @Test
    fun `SE-01 plain http, empty and invalid addresses are refused before any request`() = runTest {
        setup { flow, _ ->
            flow.start()
            advanceUntilIdle()
            for ((input, error) in listOf(
                "http://cloud.example.org" to SetupError.HTTPS_REQUIRED,
                "   " to SetupError.EMPTY_ADDRESS,
                "cloud example.org" to SetupError.INVALID_ADDRESS,
                "ftp://cloud.example.org" to SetupError.INVALID_ADDRESS,
            )) {
                submit(flow, input)
                assertEquals(SetupView.EnterServer(input, error, false), flow.view.value, input)
            }
            assertEquals(emptyList(), status.calls)
            assertEquals(emptyList(), loginFlow.startCalls)
        }
    }

    @Test
    fun `KO-05 and 7-8 failures of the server check map to setup errors`() = runTest {
        setup { flow, _ ->
            flow.start()
            advanceUntilIdle()
            val table = listOf(
                RemoteFailure.Unreachable to SetupError.UNREACHABLE,
                RemoteFailure.Certificate to SetupError.CERTIFICATE,
                RemoteFailure.NotFound to SetupError.NOT_NEXTCLOUD,
                RemoteFailure.Protocol(ProtocolIssue.NOT_NEXTCLOUD) to SetupError.NOT_NEXTCLOUD,
                RemoteFailure.Protocol(ProtocolIssue.UNREADABLE) to SetupError.NOT_NEXTCLOUD,
                RemoteFailure.ServerError(503) to SetupError.MAINTENANCE,
                RemoteFailure.ServerError(500) to SetupError.SERVER_ERROR,
                RemoteFailure.Protocol(ProtocolIssue.INSECURE_URL) to SetupError.UNEXPECTED_RESPONSE,
                RemoteFailure.Protocol(ProtocolIssue.TOO_MANY_REDIRECTS) to SetupError.UNEXPECTED_RESPONSE,
            )
            for ((failure, error) in table) {
                status.result = failed(failure)
                submit(flow, "cloud.example.org")
                assertEquals(SetupView.EnterServer("cloud.example.org", error, false), flow.view.value, failure.toString())
            }
            assertEquals(emptyList(), loginFlow.startCalls)
        }
    }

    @Test
    fun `a server in maintenance mode is reported`() = runTest {
        setup { flow, _ ->
            flow.start()
            status.result = ok(ServerStatus(BASE, "30.0.2", maintenance = true, needsDbUpgrade = false, hostChanged = false))
            submit(flow, "cloud.example.org")
            assertEquals(SetupError.MAINTENANCE, (flow.view.value as SetupView.EnterServer).error)
            status.result = ok(ServerStatus(BASE, "30.0.2", maintenance = false, needsDbUpgrade = true, hostChanged = false))
            submit(flow, "cloud.example.org")
            assertEquals(SetupError.MAINTENANCE, (flow.view.value as SetupView.EnterServer).error)
        }
    }

    @Test
    fun `KO-02 the base address of a redirect on the same host is used for everything`() = runTest {
        setup { flow, _ ->
            flow.start()
            status.result = ok(ServerStatus("$BASE/nextcloud", "30.0.2", false, false, hostChanged = false))
            loginFlow.pollScript += approved()
            submit(flow, "https://cloud.example.org/index.php/login")
            assertEquals(listOf(BASE), status.calls, "the address was normalized before the check")
            assertEquals(listOf("$BASE/nextcloud"), loginFlow.startCalls)
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals("$BASE/nextcloud", accounts.account()!!.serverUrl)
            assertEquals("$BASE/nextcloud", credentials.stored!!.server)
        }
    }

    @Test
    fun `a redirect to another host is shown to the user first and followed only after he confirms`() = runTest {
        setup { flow, _ ->
            flow.start()
            val other = "https://nextcloud.example.org"
            status.result = ok(ServerStatus(other, "30.0.2", false, false, hostChanged = true))
            submit(flow, "cloud.example.org")
            assertEquals(SetupView.EnterServer(other, SetupError.HOST_CHANGED, false), flow.view.value, "the change is signalled")
            assertEquals(emptyList(), loginFlow.startCalls)

            status.result = ok(ServerStatus(other, "30.0.2", false, false, hostChanged = false))
            flow.submitAddress(other)
            runCurrent()
            assertIs<SetupView.WaitingForBrowser>(flow.view.value)
            assertEquals(listOf(other), loginFlow.startCalls)
        }
    }

    @Test
    fun `failures to start the login map to setup errors`() = runTest {
        setup { flow, _ ->
            flow.start()
            for ((failure, error) in listOf(
                RemoteFailure.Unreachable to SetupError.UNREACHABLE,
                RemoteFailure.Protocol(ProtocolIssue.INSECURE_URL) to SetupError.UNEXPECTED_RESPONSE,
                RemoteFailure.ServerError(503) to SetupError.MAINTENANCE,
            )) {
                loginFlow.startResult = failed(failure)
                submit(flow, "cloud.example.org")
                assertEquals(SetupView.EnterServer("cloud.example.org", error, false), flow.view.value)
            }
            assertNull(pendingLogins.load())
        }
    }

    // ---- the whole flow ----

    @Test
    fun `KO-02 the states of a setup in order, credentials stored at once, account row written`() = runTest {
        setup { flow, views ->
            flow.start()
            advanceUntilIdle()
            loginFlow.pollScript += listOf(DavResultOk(LoginPollResult.Pending), DavResultOk(LoginPollResult.Pending), approved())
            flow.submitAddress("cloud.example.org")
            runCurrent()
            val waiting = flow.view.value as SetupView.WaitingForBrowser
            assertEquals("$BASE/index.php/login/v2/flow/login-token", waiting.loginUrl)
            assertEquals(T0.plus(Duration.ofMinutes(20)), waiting.expiresAt)
            assertFalse(waiting.relogin)
            val stored = pendingLogins.load()!!
            assertEquals(BASE, stored.baseUrl)
            assertEquals("30.0.2", stored.serverVersion)
            assertEquals(1, loginFlow.polls.size, "the first poll goes out at once")

            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(1, loginFlow.polls.size)
            advanceTimeBy(1_100)
            runCurrent()
            assertEquals(2, loginFlow.polls.size, "then one poll every 2 seconds")
            advanceUntilIdle()

            assertEquals(
                listOf("EnterServer", "CheckingServer", "WaitingForBrowser", "Discovering", "Done"),
                views.map { it::class.simpleName },
            )
            assertEquals(3, loginFlow.polls.size)
            assertEquals(Credentials(BASE, "alice-login", "new-app-password"), credentials.stored)
            assertNull(pendingLogins.load(), "the running login is deleted after success")
            assertEquals(listOf(SyncTrigger.SETUP), scheduler.requests)
            assertEquals(1, control.unblockCount)

            val account = accounts.account()!!
            assertEquals(BASE, account.serverUrl)
            assertEquals("alice-login", account.loginName)
            assertEquals("alice", account.userId)
            assertEquals("Alice Example", account.displayName)
            assertEquals("/remote.php/dav/principals/users/alice/", account.principalHref)
            assertEquals("/remote.php/dav/calendars/alice/", account.calendarHomeHref)
            assertEquals("/remote.php/dav/calendars/alice/personal/", account.defaultCalendarHref)
            assertEquals(listOf("mailto:alice@example.org", "mailto:a.example@example.org"), account.userAddresses)
            assertEquals("30.0.2", account.serverVersion)
            assertEquals(AccountState.ACTIVE, account.state)
            assertEquals(T0, account.createdAt)
        }
    }

    @Test
    fun `7-2 step 7 the server field of the answer is not taken over`() = runTest {
        setup { flow, _ ->
            flow.start()
            loginFlow.pollScript += approved(server = "https://internal-name.invalid/nextcloud")
            submit(flow, "cloud.example.org")
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(BASE, credentials.stored!!.server)
            assertEquals(BASE, accounts.account()!!.serverUrl)
            assertEquals(listOf(BASE), remote.davCredentials.map { it.first })
        }
    }

    @Test
    fun `an approval without a server field works the same`() = runTest {
        setup { flow, _ ->
            flow.start()
            loginFlow.pollScript += approved(server = null)
            submit(flow, "cloud.example.org")
            assertEquals(SetupView.Done, flow.view.value)
        }
    }

    @Test
    fun `the user id comes from the principal and is decoded`() = runTest {
        setup { flow, _ ->
            flow.start()
            dav.principalHref = de.lulurobb.nckalender.remote.http.DavResult.Ok("/nextcloud/remote.php/dav/principals/users/anna%20m%C3%BCller/")
            loginFlow.pollScript += approved()
            submit(flow, "cloud.example.org")
            assertEquals("anna müller", accounts.account()!!.userId)
        }
    }

    // ---- polling control ----

    @Test
    fun `polling stops in the background and goes on in the foreground`() = runTest {
        setup { flow, _ ->
            flow.start()
            flow.submitAddress("cloud.example.org")
            runCurrent()
            advanceTimeBy(10_000)
            assertTrue(loginFlow.polls.size >= 5)

            flow.onBackground()
            runCurrent() // the command is queued on the flow's dispatcher
            val before = loginFlow.polls.size
            advanceTimeBy(60_000)
            assertEquals(before, loginFlow.polls.size, "no polls while the app is not visible")
            assertIs<SetupView.WaitingForBrowser>(flow.view.value)
            assertNotNull(pendingLogins.load(), "the login stays stored")

            loginFlow.pollScript += approved()
            flow.onForeground()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
        }
    }

    @Test
    fun `7-2 step 4 a stored login is continued after the process was killed`() = runTest {
        setup { flow, views ->
            val startedAt = T0.minus(Duration.ofMinutes(5))
            pendingLogins.save(PendingLogin(BASE, "$BASE/login/flow/abc", "stored-poll-token", startedAt, "30.0.2", false))
            loginFlow.pollScript += approved()
            flow.start()
            advanceUntilIdle()
            assertTrue(views.any { it is SetupView.WaitingForBrowser && it.expiresAt == startedAt.plus(Duration.ofMinutes(20)) })
            assertEquals(listOf(BASE to "stored-poll-token"), loginFlow.polls)
            assertEquals(emptyList(), loginFlow.startCalls, "no second login was started")
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals("30.0.2", accounts.account()!!.serverVersion)
        }
    }

    @Test
    fun `a stored login that is older than 20 minutes is dropped with EXPIRED`() = runTest {
        setup { flow, _ ->
            pendingLogins.save(PendingLogin(BASE, "$BASE/login/flow/abc", "old-token", T0.minus(Duration.ofMinutes(21))))
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.EXPIRED, false), flow.view.value)
            assertNull(pendingLogins.load())
            assertEquals(emptyList(), loginFlow.polls)
        }
    }

    @Test
    fun `7-2 step 6 the flow expires 20 minutes after the start and can be started again`() = runTest {
        setup { flow, _ ->
            flow.start()
            submit(flow, "cloud.example.org")
            assertEquals(SetupView.EnterServer(BASE, SetupError.EXPIRED, false), flow.view.value)
            assertNull(pendingLogins.load())
            assertTrue(testScheduler.currentTime in 1_199_000..1_203_000, "expired after about 20 minutes: ${testScheduler.currentTime}")
            assertNull(credentials.stored)

            loginFlow.pollScript += approved()
            submit(flow, "cloud.example.org")
            assertEquals(2, loginFlow.startCalls.size)
            assertEquals(SetupView.Done, flow.view.value)
        }
    }

    @Test
    fun `network trouble during polling does not end the flow`() = runTest {
        setup { flow, _ ->
            flow.start()
            loginFlow.pollScript += listOf(failed(RemoteFailure.Unreachable), failed(RemoteFailure.Throttled(3)), failed(RemoteFailure.ServerError(502)), approved())
            submit(flow, "cloud.example.org")
            assertEquals(SetupView.Done, flow.view.value)
        }
    }

    @Test
    fun `a lost answer ends the flow with a clear signal for the UI`() = runTest {
        setup { flow, _ ->
            flow.start()
            loginFlow.pollScript += failed(RemoteFailure.Protocol(ProtocolIssue.ANSWER_LOST))
            submit(flow, "cloud.example.org")
            assertEquals(SetupView.EnterServer(BASE, SetupError.LOGIN_ANSWER_LOST, false), flow.view.value)
            assertTrue(flow.deviceEntryMayRemain.value)
            assertNull(pendingLogins.load())
            assertNull(credentials.stored)

            loginFlow.pollScript += approved()
            submit(flow, "cloud.example.org")
            assertFalse(flow.deviceEntryMayRemain.value, "reset by the next attempt")
            assertEquals(SetupView.Done, flow.view.value)
        }
    }

    @Test
    fun `other terminal poll failures map to errors without the lost-answer signal`() = runTest {
        setup { flow, _ ->
            flow.start()
            loginFlow.pollScript += failed(RemoteFailure.Certificate)
            submit(flow, "cloud.example.org")
            assertEquals(SetupView.EnterServer(BASE, SetupError.CERTIFICATE, false), flow.view.value)
            assertFalse(flow.deviceEntryMayRemain.value)
            loginFlow.pollScript += failed(RemoteFailure.AuthInvalid)
            submit(flow, "cloud.example.org")
            assertEquals(SetupError.UNEXPECTED_RESPONSE, (flow.view.value as SetupView.EnterServer).error)
        }
    }

    @Test
    fun `cancel drops the running login and shows the input again`() = runTest {
        setup { flow, _ ->
            flow.start()
            flow.submitAddress("cloud.example.org")
            runCurrent()
            assertNotNull(pendingLogins.load())
            flow.cancel()
            advanceTimeBy(30_000)
            assertEquals(SetupView.EnterServer(BASE, null, false), flow.view.value)
            assertNull(pendingLogins.load())
            val polls = loginFlow.polls.size
            advanceTimeBy(30_000)
            assertEquals(polls, loginFlow.polls.size, "no polling after cancel")
        }
    }

    // ---- discovery failures ----

    @Test
    fun `a failed discovery keeps the credentials and the retry does not log in a second time`() = runTest {
        setup { flow, _ ->
            flow.start()
            dav.principalHref = failed(RemoteFailure.Unreachable)
            loginFlow.pollScript += approved()
            submit(flow, "cloud.example.org")
            assertEquals(SetupView.EnterServer(BASE, SetupError.UNREACHABLE, false), flow.view.value)
            assertNull(credentials.stored, "the credentials are not live before the discovery succeeded")
            assertEquals(Credentials(BASE, "alice-login", "new-app-password"), pendingLogins.load()!!.candidate, "the candidate is kept for the retry")
            assertNull(accounts.account())
            assertEquals(1, loginFlow.startCalls.size)

            dav.principalHref = de.lulurobb.nckalender.remote.http.DavResult.Ok("/remote.php/dav/principals/users/alice/")
            submit(flow, "cloud.example.org")
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(1, loginFlow.startCalls.size, "the stored candidate was used, no second device entry")
            assertEquals(1, loginFlow.polls.size, "the consumed token is not polled again")
            assertNotNull(accounts.account())
            assertNull(pendingLogins.load())
            assertEquals("new-app-password", credentials.stored!!.appPassword)
        }
    }

    @Test
    fun `an approved login is resumed from the candidate after a restart without any poll or second login`() = runTest {
        setup { flow, _ ->
            pendingLogins.save(PendingLogin(BASE, "$BASE/login/flow/abc", "consumed-token", T0.minus(Duration.ofMinutes(19)), "30.0.2", false, Credentials(BASE, "alice-login", "stored-candidate")))
            flow.start()
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(emptyList(), loginFlow.polls)
            assertEquals(emptyList(), loginFlow.startCalls)
            assertEquals("stored-candidate", credentials.stored!!.appPassword)
            assertNull(pendingLogins.load())
            assertNotNull(accounts.account())
        }
    }

    @Test
    fun `a rejected fresh app password is forgotten so the next attempt logs in again`() = runTest {
        setup { flow, _ ->
            flow.start()
            dav.principalHref = failed(RemoteFailure.AuthInvalid)
            loginFlow.pollScript += approved()
            submit(flow, "cloud.example.org")
            assertEquals(SetupError.LOGIN_NOT_ACCEPTED, (flow.view.value as SetupView.EnterServer).error)
            assertNull(credentials.stored)
            assertNull(pendingLogins.load(), "the useless candidate is forgotten")
        }
    }

    @Test
    fun `a principal without a usable user id is an unexpected response`() = runTest {
        setup { flow, _ ->
            flow.start()
            dav.principalHref = de.lulurobb.nckalender.remote.http.DavResult.Ok("/")
            loginFlow.pollScript += approved()
            submit(flow, "cloud.example.org")
            assertEquals(SetupError.UNEXPECTED_RESPONSE, (flow.view.value as SetupView.EnterServer).error)
            assertNull(accounts.account())
        }
    }

    // ---- re-login (KO-04) ----

    private suspend fun AccountHarness.localChange(): de.lulurobb.nckalender.model.ObjectId {
        val cal = CalendarId(env.db.calendarQueries.let {
            it.upsertCalendar("/cal/a/", "A", null, 0, "OWN", "NONE", null, true, true, true, "VEVENT", true)
            it.selectCalendarByHref("/cal/a/").executeAsOne().id
        })
        return env.store.insertLocalObject(cal, "/cal/a/1.ics", "uid-1", "BEGIN:VCALENDAR", ObjectDerived(summary = "Mine"), T0)
    }

    @Test
    fun `KO-04 a re-login of the same user replaces the credentials and keeps all local data`() = runTest {
        setup { flow, views ->
            existingAccount(state = AccountState.AUTH_INVALID)
            val object1 = localChange()
            loginFlow.pollScript += approved(password = "fresh-password")

            flow.start(relogin = true)
            advanceUntilIdle()

            assertEquals(listOf(BASE), status.calls, "the stored address is used, nothing is typed")
            assertTrue(views.none { it is SetupView.EnterServer && it.error != null })
            assertTrue(views.any { it is SetupView.WaitingForBrowser && it.relogin })
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals("fresh-password", credentials.stored!!.appPassword)
            val account = accounts.account()!!
            assertEquals(AccountState.ACTIVE, account.state)
            assertEquals(T0, account.createdAt)
            assertEquals(ObjectState.PENDING, env.store.storedObject(object1)!!.state)
            assertEquals("BEGIN:VCALENDAR", env.store.objectContent(object1))
            assertEquals(listOf(SyncTrigger.SETUP), scheduler.requests)
            assertEquals(1, control.unblockCount)
        }
    }

    @Test
    fun `KO-04 a re-login as another user changes nothing and revokes the foreign app password`() = runTest {
        setup { flow, views ->
            existingAccount(userId = "alice", state = AccountState.AUTH_INVALID)
            val object1 = localChange()
            dav.principalHref = de.lulurobb.nckalender.remote.http.DavResult.Ok("/remote.php/dav/principals/users/bob/")
            loginFlow.pollScript += approved(login = "bob-login", password = "bobs-password")

            flow.start(relogin = true)
            advanceUntilIdle()

            assertEquals(SetupView.EnterServer(BASE, SetupError.OTHER_ACCOUNT, true), flow.view.value)
            assertTrue(views.none { it == SetupView.Done })
            assertEquals("old-app-password", credentials.stored!!.appPassword, "the working credentials were never touched")
            assertEquals("alice-login", credentials.stored!!.loginName)
            assertEquals(emptyList(), credentials.saves)
            assertNull(pendingLogins.load())
            val account = accounts.account()!!
            assertEquals("alice", account.userId)
            assertEquals(AccountState.AUTH_INVALID, account.state)
            assertEquals(ObjectState.PENDING, env.store.storedObject(object1)!!.state)
            assertEquals(1, appPassword.revokes)
            assertEquals(Credentials(BASE, "bob-login", "bobs-password"), appPassword.created.single().second)
            assertEquals(emptyList(), scheduler.requests)
            assertEquals(0, control.unblockCount)
        }
    }

    // ---- duplicate protection (KO-08) ----

    @Test
    fun `KO-08 a user that is set up in another slot ends in ACCOUNT_EXISTS, nothing is stored and the candidate is revoked`() = runTest {
        harness().use { h ->
            val asked = mutableListOf<Pair<String, String>>()
            val flow = h.setupFlow(this) { server, user ->
                asked += server to user
                true
            }
            val views = recordViews(flow)
            h.loginFlow.pollScript += approved(password = "duplicate-password")

            flow.start()
            advanceUntilIdle()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()

            assertEquals(listOf(BASE to "alice"), asked)
            assertEquals(SetupView.EnterServer(BASE, SetupError.ACCOUNT_EXISTS, false), flow.view.value)
            assertTrue(views.none { it == SetupView.Done })
            assertNull(h.accounts.account(), "no account row")
            assertNull(h.credentials.stored)
            assertEquals(emptyList(), h.credentials.saves, "the candidate never became the live login")
            assertNull(h.pendingLogins.load(), "the running login is deleted")
            assertEquals(1, h.appPassword.revokes, "the candidate app password is revoked")
            assertEquals(Credentials(BASE, "alice-login", "duplicate-password"), h.appPassword.created.single().second)
            assertEquals(emptyList(), h.scheduler.requests)
            assertEquals(0, h.control.unblockCount)
        }
    }

    @Test
    fun `KO-08 a new account that is not a duplicate is set up and the check sees the checked address and the user id`() = runTest {
        harness().use { h ->
            val asked = mutableListOf<Pair<String, String>>()
            val flow = h.setupFlow(this) { server, user ->
                asked += server to user
                false
            }
            h.loginFlow.pollScript += approved()
            flow.start()
            advanceUntilIdle()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(listOf(BASE to "alice"), asked)
            assertEquals("alice", h.accounts.account()!!.userId)
            assertEquals(0, h.appPassword.revokes)
        }
    }

    @Test
    fun `KO-08 a re-login of the account of the slot is never a duplicate`() = runTest {
        harness().use { h ->
            var asks = 0
            val flow = h.setupFlow(this) { _, _ ->
                asks++
                true
            }
            h.existingAccount(state = AccountState.AUTH_INVALID)
            h.loginFlow.pollScript += approved(password = "fresh-password")
            flow.start(relogin = true)
            advanceUntilIdle()
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(0, asks, "the check is only for a slot without an account")
            assertEquals("fresh-password", h.credentials.stored!!.appPassword)
            assertEquals(AccountState.ACTIVE, h.accounts.account()!!.state)
            assertEquals(0, h.appPassword.revokes)
        }
    }

    @Test
    fun `KO-08 a duplicate whose revoke fails is still dropped locally`() = runTest {
        harness().use { h ->
            val flow = h.setupFlow(this) { _, _ -> true }
            h.appPassword.revokeResult = failed(RemoteFailure.Unreachable)
            h.loginFlow.pollScript += approved()
            flow.start()
            advanceUntilIdle()
            flow.submitAddress("cloud.example.org")
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.ACCOUNT_EXISTS, false), flow.view.value)
            assertNull(h.pendingLogins.load())
            assertNull(h.credentials.stored)
            assertNull(h.accounts.account())
        }
    }

    @Test
    fun `KO-04 in re-login mode the stored address cannot be changed`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            status.result = failed(RemoteFailure.Unreachable)
            flow.start(relogin = true)
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.UNREACHABLE, true), flow.view.value)

            status.result = ok()
            flow.submitAddress("evil.example.org")
            runCurrent()
            assertEquals(listOf(BASE, BASE), status.calls)
            assertIs<SetupView.WaitingForBrowser>(flow.view.value)
        }
    }

    @Test
    fun `KO-04 a stored login of a re-login is continued as a re-login after a restart`() = runTest {
        setup { flow, views ->
            existingAccount(state = AccountState.AUTH_INVALID)
            pendingLogins.save(PendingLogin(BASE, "$BASE/login/flow/x", "tok", T0.minusSeconds(60), "30.0.2", relogin = true))
            loginFlow.pollScript += approved()
            flow.start()
            advanceUntilIdle()
            assertTrue(views.any { it is SetupView.WaitingForBrowser && it.relogin })
            assertEquals(SetupView.Done, flow.view.value)
            assertEquals(AccountState.ACTIVE, accounts.account()!!.state)
        }
    }

    @Test
    fun `a re-login whose server redirects to another host is an error`() = runTest {
        setup { flow, _ ->
            existingAccount(state = AccountState.AUTH_INVALID)
            status.result = ok(ServerStatus("https://other.example.org", "30.0.2", false, false, hostChanged = true))
            flow.start(relogin = true)
            advanceUntilIdle()
            assertEquals(SetupView.EnterServer(BASE, SetupError.HOST_CHANGED, true), flow.view.value)
            assertEquals(emptyList(), loginFlow.startCalls)
        }
    }

    // ---- SE-02 ----

    @Test
    fun `SE-02 the waiting view hides the login address in toString`() = runTest {
        setup { flow, _ ->
            flow.start()
            flow.submitAddress("cloud.example.org")
            runCurrent()
            val text = flow.view.value.toString() + pendingLogins.load().toString() + credentials.stored.toString()
            assertFalse("login-token" in text || "poll-token" in text)
        }
    }
}
