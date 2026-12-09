package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.testFactory
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The polling loop of the login flow (architektur 7.2 step 6) with a scripted API and a fake clock. */
class LoginFlowPollingTest {

    private val started = Instant.parse("2026-12-09T10:00:00Z")
    private val credentials = LoginCredentials("https://cloud.example.org", "alice", SECRET)

    /** Answers the polls from a script and records how often it was asked. */
    private class FakeLoginFlowApi(private val script: List<DavResult<LoginPollResult>>) : LoginFlowApi {
        var polls = 0
        override suspend fun start(baseUrl: String): DavResult<LoginFlowStart> = error("not used")
        override suspend fun poll(baseUrl: String, pollToken: String): DavResult<LoginPollResult> = script[polls++]
    }

    /** A clock that only moves when the loop pauses. */
    private class FakeTime(start: Instant) {
        var current: Instant = start
        val pauses = mutableListOf<Duration>()
        fun now(): Instant = current
        suspend fun pause(duration: Duration) {
            pauses += duration
            current = current.plus(duration)
        }
    }

    private val pending: DavResult<LoginPollResult> = DavResult.Ok(LoginPollResult.Pending)
    private val approved: DavResult<LoginPollResult> = DavResult.Ok(LoginPollResult.Approved(credentials))

    private suspend fun await(api: LoginFlowApi, time: FakeTime, startedAt: Instant = started) =
        api.awaitApproval("https://cloud.example.org", "tok", startedAt, now = time::now, pause = time::pause)

    @Test
    fun `the loop polls every two seconds until the approval and stops there`() = runBlocking {
        val api = FakeLoginFlowApi(listOf(pending, pending, approved, pending))
        val time = FakeTime(started)

        val outcome = await(api, time)

        assertEquals(LoginOutcome.Approved(credentials), outcome)
        assertEquals(3, api.polls)
        assertEquals(listOf(Duration.ofSeconds(2), Duration.ofSeconds(2)), time.pauses)
    }

    @Test
    fun `network trouble and throttling do not end the flow`() = runBlocking {
        val api = FakeLoginFlowApi(
            listOf(
                DavResult.Failed(RemoteFailure.Unreachable),
                DavResult.Failed(RemoteFailure.Throttled(30)),
                DavResult.Failed(RemoteFailure.ServerError(503)),
                approved,
            ),
        )
        assertEquals(LoginOutcome.Approved(credentials), await(api, FakeTime(started)))
        assertEquals(4, api.polls)
    }

    @Test
    fun `a failure that polling cannot fix ends the loop`() = runBlocking {
        for (failure in listOf(RemoteFailure.Certificate, RemoteFailure.AuthInvalid, RemoteFailure.Forbidden, RemoteFailure.Protocol("unreadable"))) {
            val api = FakeLoginFlowApi(listOf(pending, DavResult.Failed(failure), approved))
            assertEquals(LoginOutcome.Failed(failure), await(api, FakeTime(started)))
            assertEquals(2, api.polls)
        }
    }

    @Test
    fun `the flow expires 20 minutes after the start`() = runBlocking {
        val api = FakeLoginFlowApi(List(1000) { pending })
        val time = FakeTime(started)

        val outcome = await(api, time)

        assertEquals(LoginOutcome.Expired, outcome)
        assertEquals(started.plus(Duration.ofMinutes(20)), time.current)
        assertEquals(600, api.polls)
    }

    @Test
    fun `a flow that is already over does not poll at all`() = runBlocking {
        val api = FakeLoginFlowApi(emptyList())
        val time = FakeTime(started.plus(Duration.ofMinutes(20)))
        assertEquals(LoginOutcome.Expired, await(api, time))
        assertEquals(0, api.polls)
    }

    @Test
    fun `a resumed flow counts from the stored start time`() = runBlocking {
        val api = FakeLoginFlowApi(List(1000) { pending })
        val time = FakeTime(started.plus(Duration.ofMinutes(15)))
        assertEquals(LoginOutcome.Expired, await(api, time, startedAt = started))
        assertEquals(150, api.polls)
    }

    @Test
    fun `against the mock server the loop sees 404 404 200 and polls no more afterwards`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(404, "[]")
            server.enqueue(404, "[]")
            server.enqueue(200, """{"server":"${server.base()}","loginName":"alice","appPassword":"$SECRET"}""")
            server.enqueue(404, "[]")
            val time = FakeTime(started)

            val outcome = testFactory().loginFlowApi()
                .awaitApproval(server.base(), "tok", started, now = time::now, pause = time::pause)

            assertIs<LoginOutcome.Approved>(outcome)
            assertEquals("alice", outcome.credentials.loginName)
            assertEquals(3, server.requestCount)
        }
    }
}
