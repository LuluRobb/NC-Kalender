package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.SECRET
import de.lulurobb.nckalender.remote.TestServer
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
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

    /**
     * Two clocks that only move when the loop pauses: the wall clock (read once at the start) and the monotonic ticker.
     * [wallJump] moves only the wall clock, to show that it is not used while the loop runs.
     */
    private class FakeTime(start: Instant) {
        var wall: Instant = start
        var nanos: Long = 1_000_000_000L
        val pauses = mutableListOf<Duration>()
        fun now(): Instant = wall
        fun ticker(): Long = nanos
        suspend fun pause(duration: Duration) {
            pauses += duration
            wall = wall.plus(duration)
            nanos += duration.toNanos()
        }
    }

    private val pending: DavResult<LoginPollResult> = DavResult.Ok(LoginPollResult.Pending)
    private val approved: DavResult<LoginPollResult> = DavResult.Ok(LoginPollResult.Approved(credentials))
    private val unreachable: DavResult<LoginPollResult> = DavResult.Failed(RemoteFailure.Unreachable)

    private suspend fun await(api: LoginFlowApi, time: FakeTime, startedAt: Instant = started) =
        api.awaitApproval("https://cloud.example.org", "tok", startedAt, now = time::now, ticker = time::ticker, pause = time::pause)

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
    fun `network trouble and server errors do not end the flow and back off from 2 up to 15 seconds`() = runBlocking {
        val serverError: DavResult<LoginPollResult> = DavResult.Failed(RemoteFailure.ServerError(503))
        val api = FakeLoginFlowApi(listOf(unreachable, serverError, unreachable, unreachable, unreachable, approved))
        val time = FakeTime(started)

        assertEquals(LoginOutcome.Approved(credentials), await(api, time))

        assertEquals(6, api.polls)
        assertEquals(listOf(2L, 4L, 8L, 15L, 15L), time.pauses.map { it.seconds })
    }

    @Test
    fun `a normal answer resets the backoff`() = runBlocking {
        val api = FakeLoginFlowApi(listOf(unreachable, unreachable, unreachable, pending, unreachable, approved))
        val time = FakeTime(started)
        await(api, time)
        assertEquals(listOf(2L, 4L, 8L, 2L, 2L), time.pauses.map { it.seconds })
    }

    @Test
    fun `throttling honours Retry-After, at least the interval and at most 60 seconds`() = runBlocking {
        fun throttled(seconds: Long?): DavResult<LoginPollResult> = DavResult.Failed(RemoteFailure.Throttled(seconds))
        val api = FakeLoginFlowApi(listOf(throttled(30), throttled(1), throttled(null), throttled(3600), pending, approved))
        val time = FakeTime(started)

        assertEquals(LoginOutcome.Approved(credentials), await(api, time))

        assertEquals(listOf(30L, 2L, 2L, 60L, 2L), time.pauses.map { it.seconds })
    }

    @Test
    fun `a failure that polling cannot fix ends the loop`() = runBlocking {
        val fatal = listOf(
            RemoteFailure.Certificate, RemoteFailure.AuthInvalid, RemoteFailure.Forbidden,
            RemoteFailure.Protocol("unreadable"), RemoteFailure.Protocol(ProtocolIssue.ANSWER_LOST),
        )
        for (failure in fatal) {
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
        assertEquals(started.plus(Duration.ofMinutes(20)), time.wall)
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
    fun `the wall clock is read once, a jump while the loop runs changes nothing`() = runBlocking {
        val time = FakeTime(started)
        var calls = 0
        val api = object : LoginFlowApi {
            override suspend fun start(baseUrl: String): DavResult<LoginFlowStart> = error("not used")
            override suspend fun poll(baseUrl: String, pollToken: String): DavResult<LoginPollResult> {
                calls++
                // The user changes the clock by a day, once: neither expiry nor extension may follow from that.
                if (calls == 3) time.wall = time.wall.plus(Duration.ofDays(1))
                return pending
            }
        }
        val outcome = api.awaitApproval("https://cloud.example.org", "tok", started, now = time::now, ticker = time::ticker, pause = time::pause)
        assertEquals(LoginOutcome.Expired, outcome)
        // 600 polls of 2 s on the monotonic clock, as if nothing had happened.
        assertEquals(600, calls)
    }

    @Test
    fun `a start time in the future counts as just started`() = runBlocking {
        val api = FakeLoginFlowApi(List(1000) { pending })
        val time = FakeTime(started)
        assertEquals(LoginOutcome.Expired, await(api, time, startedAt = started.plus(Duration.ofHours(5))))
        assertEquals(600, api.polls)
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
                .awaitApproval(server.base(), "tok", started, now = time::now, ticker = time::ticker, pause = time::pause)

            assertIs<LoginOutcome.Approved>(outcome)
            assertEquals("alice", outcome.credentials.loginName)
            assertEquals(3, server.requestCount)
        }
    }

    @Test
    fun `against the mock server a 429 with Retry-After pauses as asked`() = runBlocking {
        TestServer().use { server ->
            server.enqueue(429, "", "Retry-After" to "17")
            server.enqueue(200, """{"server":"${server.base()}","loginName":"alice","appPassword":"$SECRET"}""")
            val time = FakeTime(started)

            val outcome = testFactory().loginFlowApi()
                .awaitApproval(server.base(), "tok", started, now = time::now, ticker = time::ticker, pause = time::pause)

            assertIs<LoginOutcome.Approved>(outcome)
            assertEquals(listOf(17L), time.pauses.map { it.seconds })
        }
    }
}
