package de.lulurobb.nckalender.core.theme

import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.ocs.ServerTheming
import de.lulurobb.nckalender.remote.ocs.ServerThemingApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** DA-01, DA-07, architektur 9.5: the cached accent color of the server and how it is refreshed. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ServerThemeServiceTest {

    private val credentials = Credentials("https://cloud.example.org", "alice", "app-password")
    private val blue = 0xFF00679E.toInt()
    private val red = 0xFFCC0000.toInt()

    private class FakeAuth(var credentials: Credentials?) : AuthRejectionHandler {
        var calls = 0
        var failure: Throwable? = null
        override suspend fun authenticationRejected(rejected: Credentials): AuthRejectionOutcome = error("never called by the theme service")
        override suspend fun credentialsForRun(): Credentials? {
            calls++
            failure?.let { throw it }
            return credentials
        }
    }

    private class FakeApi(var answer: suspend () -> DavResult<ServerTheming?>) : ServerThemingApi {
        var calls = 0
        override suspend fun theming(): DavResult<ServerTheming?> {
            calls++
            return answer()
        }
    }

    private class Setup(creds: Credentials?, cached: Int?, answer: suspend () -> DavResult<ServerTheming?>) {
        val auth = FakeAuth(creds)
        val api = FakeApi(answer)
        val store = InMemoryServerThemeStore(cached)
        val created = mutableListOf<Credentials>()
        var now = 1_000L
        val service = ServerThemeService(auth, { created += it; api }, store) { now }
    }

    private fun setup(cached: Int? = null, creds: Credentials? = credentials, answer: suspend () -> DavResult<ServerTheming?>) =
        Setup(creds, cached, answer)

    @Test
    fun `DA-01 an answer with a color is stored`() = runTest {
        val s = setup { DavResult.Ok(ServerTheming(blue)) }

        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())

        assertEquals(blue, s.store.color.value)
        assertEquals(blue, s.service.color.value)
        assertEquals(listOf(credentials), s.created)
    }

    @Test
    fun `DA-01 a changed color replaces the cached one`() = runTest {
        val s = setup(cached = blue) { DavResult.Ok(ServerTheming(red)) }

        s.service.refresh()

        assertEquals(red, s.store.color.value)
    }

    @Test
    fun `an unchanged color is not written again`() = runTest {
        val s = setup(cached = blue) { DavResult.Ok(ServerTheming(blue)) }

        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())

        assertEquals(0, s.store.writeCount)
    }

    @Test
    fun `D2 an answer without a theming block deletes the cached color`() = runTest {
        val s = setup(cached = blue) { DavResult.Ok(null) }

        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())

        assertNull(s.store.color.value)
    }

    @Test
    fun `D2 an invalid color of the server deletes the cached color`() = runTest {
        val s = setup(cached = blue) { DavResult.Ok(ServerTheming(null)) }

        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())

        assertNull(s.store.color.value)
    }

    @Test
    fun `every failure keeps the cached color`() = runTest {
        val failures = listOf(
            RemoteFailure.Unreachable,
            RemoteFailure.Certificate,
            RemoteFailure.AuthInvalid,
            RemoteFailure.Forbidden,
            RemoteFailure.NotFound,
            RemoteFailure.Throttled(30),
            RemoteFailure.ServerError(503),
            RemoteFailure.Protocol("unreadable"),
        )
        for (failure in failures) {
            val s = setup(cached = blue) { DavResult.Failed(failure) }

            assertEquals(ServerThemeRefresh.KEPT, s.service.refresh(), "$failure")

            assertEquals(blue, s.store.color.value, "$failure")
            assertEquals(0, s.store.writeCount, "$failure")
        }
    }

    @Test
    fun `a rejected login (401) is not handled by the theme service`() = runTest {
        val s = setup(cached = blue) { DavResult.Failed(RemoteFailure.AuthInvalid) }

        s.service.refresh()

        // FakeAuth.authenticationRejected would throw; the one call is the credential read.
        assertEquals(1, s.auth.calls)
        assertEquals(blue, s.store.color.value)
    }

    @Test
    fun `no credentials (no account or login rejected) asks nothing and keeps the cache`() = runTest {
        val s = setup(cached = blue, creds = null) { error("no request without credentials") }

        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())

        assertEquals(0, s.api.calls)
        assertEquals(blue, s.store.color.value)
    }

    @Test
    fun `credentials that cannot be read right now keep the cache`() = runTest {
        val s = setup(cached = blue) { error("no request without credentials") }
        s.auth.failure = CredentialsUnavailableException()

        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())

        assertEquals(0, s.api.calls)
        assertEquals(blue, s.store.color.value)
    }

    @Test
    fun `offline keeps the cache and a later refresh stores the color`() = runTest {
        var online = false
        val s = setup(cached = blue) { if (online) DavResult.Ok(ServerTheming(red)) else DavResult.Failed(RemoteFailure.Unreachable) }

        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())
        assertEquals(blue, s.store.color.value)

        online = true
        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())
        assertEquals(red, s.store.color.value)
    }

    @Test
    fun `an address that is not https keeps the cache`() = runTest {
        val auth = FakeAuth(credentials)
        val store = InMemoryServerThemeStore(blue)
        val service = ServerThemeService(auth, { throw IllegalArgumentException("not https") }, store) { 0L }

        assertEquals(ServerThemeRefresh.KEPT, service.refresh())

        assertEquals(blue, store.color.value)
    }

    @Test
    fun `a cache that cannot be written keeps the old color and does not throw`() = runTest {
        val s = setup(cached = blue) { DavResult.Ok(ServerTheming(red)) }
        s.store.writeFailure = java.io.IOException("disk")

        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())

        assertEquals(blue, s.store.color.value)
    }

    @Test
    fun `cancellation of the request passes through and keeps the cache`() = runTest {
        val s = setup(cached = blue) { throw CancellationException("cancelled") }

        assertFailsWith<CancellationException> { s.service.refresh() }

        assertEquals(blue, s.store.color.value)
    }

    @Test
    fun `cancelling a refresh that waits for the server cancels it and keeps the cache`() = runTest {
        val gate = CompletableDeferred<DavResult<ServerTheming?>>()
        val s = setup(cached = blue) { gate.await() }

        val job = launch { s.service.refresh() }
        runCurrent()
        assertEquals(1, s.api.calls)
        job.cancel()
        runCurrent()

        assertTrue(job.isCancelled)
        assertEquals(blue, s.store.color.value)
        // The lock was given back: the next refresh runs.
        gate.complete(DavResult.Ok(ServerTheming(red)))
        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())
        assertEquals(red, s.store.color.value)
    }

    @Test
    fun `cancellation while the credentials are read passes through`() = runTest {
        val s = setup(cached = blue) { error("not reached") }
        s.auth.failure = CancellationException("cancelled")

        assertFailsWith<CancellationException> { s.service.refresh() }
    }

    @Test
    fun `two refreshes run one after the other and the second one asks again after a failure`() = runTest {
        val first = CompletableDeferred<DavResult<ServerTheming?>>()
        var call = 0
        val s = setup { if (call++ == 0) first.await() else DavResult.Ok(ServerTheming(red)) }

        val a = launch { s.service.refresh() }
        runCurrent()
        val b = launch { s.service.refresh() }
        runCurrent()
        assertEquals(1, s.api.calls, "the second refresh waits for the first one")

        first.complete(DavResult.Failed(RemoteFailure.Unreachable))
        a.join()
        b.join()

        assertEquals(2, s.api.calls)
        assertEquals(red, s.store.color.value)
    }

    @Test
    fun `the first sync run right after the account appeared costs no second request`() = runTest {
        val gate = CompletableDeferred<DavResult<ServerTheming?>>()
        val s = setup { gate.await() }

        val appeared = async { s.service.refresh() }
        runCurrent()
        val firstSync = async { s.service.refresh() }
        runCurrent()
        gate.complete(DavResult.Ok(ServerTheming(blue)))

        assertEquals(ServerThemeRefresh.STORED, appeared.await())
        assertEquals(ServerThemeRefresh.FRESH, firstSync.await())
        assertEquals(1, s.api.calls)
        assertEquals(blue, s.store.color.value)
    }

    @Test
    fun `a stored answer throttles further refreshes for 10 minutes`() = runTest {
        val s = setup { DavResult.Ok(ServerTheming(blue)) }
        val interval = ServerThemeService.MIN_INTERVAL_MILLIS
        assertEquals(10 * 60 * 1000L, interval)

        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())
        s.now += 1
        assertEquals(ServerThemeRefresh.FRESH, s.service.refresh())
        s.now += interval - 2
        assertEquals(ServerThemeRefresh.FRESH, s.service.refresh(), "one millisecond before the limit")
        assertEquals(1, s.api.calls)

        s.now += 1
        assertEquals(ServerThemeRefresh.STORED, s.service.refresh(), "at 10 minutes the next request is due")
        assertEquals(2, s.api.calls)
        s.now += 1_000
        assertEquals(ServerThemeRefresh.FRESH, s.service.refresh(), "the interval starts again after each stored answer")
        assertEquals(2, s.api.calls)
    }

    @Test
    fun `a stored none answer throttles too, a server without theming is not asked at every sync`() = runTest {
        val s = setup(cached = blue) { DavResult.Ok(null) }

        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())
        s.now += 60_000
        assertEquals(ServerThemeRefresh.FRESH, s.service.refresh())

        assertEquals(1, s.api.calls)
        assertNull(s.store.color.value)
    }

    @Test
    fun `a failure does not start the interval, the next refresh asks again`() = runTest {
        var online = false
        val s = setup { if (online) DavResult.Ok(ServerTheming(red)) else DavResult.Failed(RemoteFailure.ServerError(503)) }

        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())
        s.now += 1_000
        online = true
        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())

        assertEquals(2, s.api.calls)
        assertEquals(red, s.store.color.value)
    }

    @Test
    fun `a failed request after the interval does not restart it`() = runTest {
        var online = true
        val s = setup { if (online) DavResult.Ok(ServerTheming(red)) else DavResult.Failed(RemoteFailure.Unreachable) }

        s.service.refresh()
        online = false
        s.now += ServerThemeService.MIN_INTERVAL_MILLIS + 5
        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())
        s.now += 1_000
        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh(), "the failed request did not restart the interval")

        assertEquals(3, s.api.calls)
        assertEquals(red, s.store.color.value)
    }

    @Test
    fun `a different server is asked even inside the interval`() = runTest {
        val s = setup { DavResult.Ok(ServerTheming(blue)) }
        s.service.refresh()
        s.now += 1_000
        s.auth.credentials = Credentials("https://other.example.org", "alice", "app-password")

        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())

        assertEquals(2, s.api.calls)
    }

    @Test
    fun `a clock that went backwards does not throttle`() = runTest {
        val s = setup { DavResult.Ok(ServerTheming(blue)) }
        s.service.refresh()
        s.now -= 5_000

        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())
        assertEquals(2, s.api.calls)
    }

    @Test
    fun `no credentials do not start the interval`() = runTest {
        val s = setup(creds = null) { DavResult.Ok(ServerTheming(blue)) }
        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())
        s.auth.credentials = credentials

        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())
        assertEquals(1, s.api.calls)
    }

    @Test
    fun `an account without a place for the color is KEPT and starts no interval`() = runTest {
        val s = setup { DavResult.Ok(ServerTheming(blue)) }
        s.store.hasPlace = false

        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())
        assertNull(s.store.color.value)

        // The entry appears: the very next refresh asks again and now stores.
        s.store.hasPlace = true
        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())
        assertEquals(blue, s.store.color.value)
        assertEquals(2, s.api.calls)
    }

    @Test
    fun `a none answer for an account without a place is KEPT, not skipped as unchanged against a stale null`() = runTest {
        // The cache reads null both for "none" and for "no place": the answer must still go to the store and be judged there.
        val s = setup(cached = null) { DavResult.Ok(null) }
        s.store.hasPlace = false

        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())

        s.store.hasPlace = true
        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())
        assertEquals(2, s.api.calls)
    }

    @Test
    fun `a cache that cannot be written starts no interval`() = runTest {
        val s = setup(cached = blue) { DavResult.Ok(ServerTheming(red)) }
        s.store.writeFailure = java.io.IOException("disk")
        assertEquals(ServerThemeRefresh.KEPT, s.service.refresh())

        s.store.writeFailure = null
        assertEquals(ServerThemeRefresh.STORED, s.service.refresh())
        assertEquals(red, s.store.color.value)
    }
}
