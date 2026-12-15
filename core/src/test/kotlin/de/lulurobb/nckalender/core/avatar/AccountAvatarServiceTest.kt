package de.lulurobb.nckalender.core.avatar

import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.AuthRejectionOutcome
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.account.InMemoryAccountRegistryStore
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.remote.avatar.AvatarAnswer
import de.lulurobb.nckalender.remote.avatar.AvatarApi
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** KO-12, decision D-A2: the cached profile pictures of the accounts and how they are refreshed and backfilled. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AccountAvatarServiceTest {

    private val server1 = "https://one.example.org"
    private val server2 = "https://two.example.org"
    private val credentials1 = Credentials(server1, "login1", "pw1")
    private val credentials2 = Credentials(server2, "login2", "pw2")
    private val png = AvatarAnswer.Image(byteArrayOf(1, 2, 3), "image/png", "\"abc\"", custom = true)
    private val hour = AccountAvatarService.MIN_INTERVAL_MILLIS

    private class FakeAuth(var credentials: Credentials?) : AuthRejectionHandler {
        var calls = 0
        var failure: Throwable? = null
        override suspend fun authenticationRejected(rejected: Credentials): AuthRejectionOutcome = error("never called by the avatar service")
        override suspend fun credentialsForRun(): Credentials? {
            calls++
            failure?.let { throw it }
            return credentials
        }
    }

    private class Call(val userId: String, val etag: String?)

    private class FakeApi(var answer: suspend (String) -> DavResult<AvatarAnswer>) : AvatarApi {
        val calls = mutableListOf<Call>()
        override suspend fun avatar(userId: String, etag: String?): DavResult<AvatarAnswer> {
            calls += Call(userId, etag)
            return answer(userId)
        }
    }

    private class FakeStore : AvatarStore {
        val metas = mutableMapOf<AccountKey, AvatarMeta>()
        val writes = mutableListOf<Pair<AccountKey, AvatarAnswer>>()
        val missingImages = mutableSetOf<AccountKey>()
        var onWrite: (suspend () -> Unit)? = null
        var result = true
        var failure: Throwable? = null
        override fun meta(key: AccountKey): AvatarMeta? = metas[key]
        override fun hasImage(key: AccountKey): Boolean = key !in missingImages
        override suspend fun write(key: AccountKey, answer: AvatarAnswer): Boolean {
            failure?.let { throw it }
            onWrite?.invoke()
            if (!result) return false
            writes += key to answer
            metas[key] = AvatarMeta(null, answer is AvatarAnswer.Image)
            return true
        }
    }

    private class FakeLock : AccountLock {
        val busy = mutableSetOf<AccountKey>()
        val held = mutableListOf<AccountKey>()

        /** True while a block runs under the lock. */
        var inside = false
        override suspend fun <T> withAccountLock(key: AccountKey, block: suspend () -> T): T? {
            if (key in busy) return null
            held += key
            inside = true
            try {
                return block()
            } finally {
                inside = false
            }
        }
    }

    private fun entry(
        key: Int,
        authInvalid: Boolean = false,
        teardown: TeardownKind? = null,
        server: String = if (key == 1) server1 else server2,
    ) = RegisteredAccount(key, server, "login$key", "user$key", "Name $key", authInvalid, Instant.EPOCH, teardown)

    private inner class Setup(
        vararg entries: RegisteredAccount,
        bound: Int = 1,
        creds: Credentials? = credentials1,
        answer: suspend (String) -> DavResult<AvatarAnswer> = { DavResult.Ok(png) },
    ) {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState(entries.toList(), activeKey = bound, nextKey = 10))
        val auth = FakeAuth(creds)
        val api = FakeApi(answer)
        val store = FakeStore()
        val lock = FakeLock()
        val created = mutableListOf<Pair<String, Credentials>>()
        val inactiveCredentials = mutableMapOf<AccountKey, Credentials?>()
        val inactiveFailure = mutableMapOf<AccountKey, Throwable>()
        val credentialReadsInsideLock = mutableListOf<Boolean>()
        val writesInsideLock = mutableListOf<Boolean>()
        var now = 1_000L

        init {
            store.onWrite = { writesInsideLock += lock.inside }
        }

        val service = AccountAvatarService(
            boundKey = bound,
            registry = registry,
            auth = auth,
            apis = { base, c -> created += base to c; api },
            store = store,
            credentialsOf = { key ->
                credentialReadsInsideLock += lock.inside
                inactiveFailure[key]?.let { throw it }
                inactiveCredentials[key]
            },
            accountLock = lock,
            clock = { now },
        )
    }

    private fun setup(
        vararg entries: RegisteredAccount = arrayOf(entry(1)),
        creds: Credentials? = credentials1,
        answer: suspend (String) -> DavResult<AvatarAnswer> = { DavResult.Ok(png) },
    ) = Setup(*entries, creds = creds, answer = answer)

    // ---- refreshBound ----

    @Test
    fun `KO-12 an image answer is stored and the request uses the user id and server of the entry`() = runTest {
        val s = setup(entry(1, server = server1))

        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())

        assertEquals(1, s.store.writes.single().first)
        assertSame(png, s.store.writes.single().second)
        assertEquals(listOf(server1 to credentials1), s.created)
        assertEquals("user1", s.api.calls.single().userId)
    }

    @Test
    fun `KO-12 a generated answer reaches the store as Generated`() = runTest {
        val generated = AvatarAnswer.Generated("\"g\"")
        val s = setup { DavResult.Ok(generated) }

        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())

        assertSame(generated, s.store.writes.single().second)
    }

    @Test
    fun `KO-12 not modified and not found are stored as answers too`() = runTest {
        for (answer in listOf(AvatarAnswer.NotModified, AvatarAnswer.NotFound)) {
            val s = setup { DavResult.Ok(answer) }

            assertEquals(AvatarRefresh.STORED, s.service.refreshBound(), "$answer")

            assertSame(answer, s.store.writes.single().second)
        }
    }

    @Test
    fun `KO-12 the stored etag is sent only when the store has metadata`() = runTest {
        val without = setup()
        without.service.refreshBound()
        assertNull(without.api.calls.single().etag, "no metadata: no If-None-Match")

        val with = setup()
        with.store.metas[1] = AvatarMeta("W/\"xyz\"", custom = true)
        with.service.refreshBound()
        assertEquals("W/\"xyz\"", with.api.calls.single().etag, "the etag goes out unchanged")

        val noEtag = setup()
        noEtag.store.metas[1] = AvatarMeta(null, custom = false)
        noEtag.service.refreshBound()
        assertNull(noEtag.api.calls.single().etag)
    }

    @Test
    fun `KO-12 every failure keeps the cache and starts no interval`() = runTest {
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
            val s = setup { DavResult.Failed(failure) }

            assertEquals(AvatarRefresh.KEPT, s.service.refreshBound(), "$failure")
            assertEquals(AvatarRefresh.KEPT, s.service.refreshBound(), "$failure asks again")

            assertEquals(2, s.api.calls.size, "$failure")
            assertTrue(s.store.writes.isEmpty(), "$failure")
        }
    }

    @Test
    fun `KO-04 a rejected login (401) is not handled by the avatar service`() = runTest {
        val s = setup { DavResult.Failed(RemoteFailure.AuthInvalid) }

        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())

        // FakeAuth.authenticationRejected would throw; the one call is the credential read.
        assertEquals(1, s.auth.calls)
    }

    @Test
    fun `an entry marked authInvalid is not asked`() = runTest {
        val s = setup(entry(1, authInvalid = true))

        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())

        assertTrue(s.api.calls.isEmpty())
        assertEquals(0, s.auth.calls)
    }

    @Test
    fun `a missing entry or one in teardown is not asked`() = runTest {
        val missing = setup(entry(2))
        assertEquals(AvatarRefresh.KEPT, missing.service.refreshBound())

        val teardown = setup(entry(1, teardown = TeardownKind.LOGOUT))
        assertEquals(AvatarRefresh.KEPT, teardown.service.refreshBound())

        assertTrue(missing.api.calls.isEmpty())
        assertTrue(teardown.api.calls.isEmpty())
    }

    @Test
    fun `no credentials ask nothing and start no interval`() = runTest {
        val s = setup(creds = null)

        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())
        assertTrue(s.api.calls.isEmpty())

        s.auth.credentials = credentials1
        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())
        assertEquals(1, s.api.calls.size)
    }

    @Test
    fun `credentials that cannot be read right now keep the cache`() = runTest {
        val s = setup()
        s.auth.failure = CredentialsUnavailableException()

        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())

        assertTrue(s.api.calls.isEmpty())
    }

    @Test
    fun `an address that is not https keeps the cache`() = runTest {
        val registry = InMemoryAccountRegistryStore(AccountRegistryState(listOf(entry(1)), activeKey = 1, nextKey = 2))
        val store = FakeStore()
        val service = AccountAvatarService(
            1, registry, FakeAuth(credentials1), { _, _ -> throw IllegalArgumentException("not https") }, store, { null }, FakeLock(), { 0L },
        )

        assertEquals(AvatarRefresh.KEPT, service.refreshBound())

        assertTrue(store.writes.isEmpty())
    }

    @Test
    fun `a store that cannot write keeps the cache, does not throw and starts no interval`() = runTest {
        val s = setup()
        s.store.failure = java.io.IOException("disk")
        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())

        s.store.failure = null
        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())
        assertEquals(2, s.api.calls.size)
    }

    @Test
    fun `a stored answer throttles further refreshes for one hour`() = runTest {
        val s = setup()
        assertEquals(60 * 60 * 1000L, hour)

        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())
        s.now += 1
        assertEquals(AvatarRefresh.FRESH, s.service.refreshBound())
        s.now += hour - 2
        assertEquals(AvatarRefresh.FRESH, s.service.refreshBound(), "one millisecond before the limit")
        assertEquals(1, s.api.calls.size)

        s.now += 1
        assertEquals(AvatarRefresh.STORED, s.service.refreshBound(), "at one hour the next request is due")
        assertEquals(2, s.api.calls.size)
        s.now += 1_000
        assertEquals(AvatarRefresh.FRESH, s.service.refreshBound(), "the interval starts again after each stored answer")
        assertEquals(2, s.api.calls.size)
    }

    @Test
    fun `an image, a 304 and a 404 each start the interval`() = runTest {
        for (answer in listOf(png, AvatarAnswer.Generated(null), AvatarAnswer.NotModified, AvatarAnswer.NotFound)) {
            val s = setup { DavResult.Ok(answer) }

            assertEquals(AvatarRefresh.STORED, s.service.refreshBound(), "$answer")
            s.now += hour - 1
            assertEquals(AvatarRefresh.FRESH, s.service.refreshBound(), "$answer")
            assertEquals(1, s.api.calls.size, "$answer")
        }
    }

    @Test
    fun `a failure does not start the interval and the next refresh asks again`() = runTest {
        var online = false
        val s = setup { if (online) DavResult.Ok(png) else DavResult.Failed(RemoteFailure.ServerError(503)) }

        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())
        s.now += 1_000
        online = true
        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())

        assertEquals(2, s.api.calls.size)
    }

    @Test
    fun `a failed request after the interval does not restart it`() = runTest {
        var online = true
        val s = setup { if (online) DavResult.Ok(png) else DavResult.Failed(RemoteFailure.Unreachable) }

        s.service.refreshBound()
        online = false
        s.now += hour + 5
        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())
        s.now += 1_000
        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound(), "the failed request did not restart the interval")

        assertEquals(3, s.api.calls.size)
    }

    @Test
    fun `an answer the store did not take (write false) is no stored answer, the picture is not fetched again within the hour`() = runTest {
        val s = setup()
        s.store.result = false

        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())
        s.store.result = true
        s.now += hour - 1
        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound(), "one millisecond before the limit: not asked")
        assertEquals(1, s.api.calls.size)

        s.now += 1
        assertEquals(AvatarRefresh.STORED, s.service.refreshBound(), "at one hour the next request is due")
        assertEquals(2, s.api.calls.size)
        assertEquals("\"abc\"", s.api.calls[1].etag, "the etag of the unstorable picture is sent while nothing is stored")
        s.now += 1
        assertEquals(AvatarRefresh.FRESH, s.service.refreshBound(), "a stored answer ends the back-off and starts the interval")
    }

    @Test
    fun `an unstorable picture of the bound account is throttled again after a repeated failure and a changed account is asked at once`() = runTest {
        val s = setup(entry(1, server = server1))
        s.store.result = false
        s.service.refreshBound()
        s.now += hour
        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())
        assertEquals(2, s.api.calls.size)
        s.now += hour - 1
        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound(), "the back-off restarted with the second failure")
        assertEquals(2, s.api.calls.size)

        s.registry.update { st -> st.copy(accounts = listOf(entry(1, server = server2))) }
        s.auth.credentials = credentials2
        s.store.result = true
        assertEquals(AvatarRefresh.STORED, s.service.refreshBound(), "another server or user is not in back-off")
    }

    @Test
    fun `a 304 for an unstorable picture keeps the back-off and sends the remembered etag again`() = runTest {
        var answer: AvatarAnswer = png
        val s = setup { DavResult.Ok(answer) }
        s.store.result = false
        s.service.refreshBound()
        answer = AvatarAnswer.NotModified
        s.now += hour

        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())
        s.now += hour
        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())

        assertEquals(listOf(null, "\"abc\"", "\"abc\""), s.api.calls.map { it.etag })
    }

    @Test
    fun `a write that fails because the entry left meanwhile is not remembered`() = runTest {
        val s = setup(entry(1), entry(2))
        s.store.result = false
        s.store.onWrite = { s.registry.update { it.copy(accounts = listOf(entry(2))) } }
        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())

        s.store.onWrite = null
        s.store.result = true
        s.registry.update { it.copy(accounts = listOf(entry(1), entry(2))) }
        assertEquals(AvatarRefresh.STORED, s.service.refreshBound(), "no back-off: asked at once")
        assertEquals(2, s.api.calls.size)
    }

    @Test
    fun `a custom picture whose file is gone is asked without If-None-Match, 304 cannot repair it`() = runTest {
        val s = setup()
        s.store.metas[1] = AvatarMeta("\"old\"", custom = true)
        s.store.missingImages += 1

        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())

        assertNull(s.api.calls.single().etag)
    }

    @Test
    fun `a metadata entry without picture (generated or none) still sends its etag, also when the file is missing`() = runTest {
        val s = setup()
        s.store.metas[1] = AvatarMeta("\"gen\"", custom = false)
        s.store.missingImages += 1

        s.service.refreshBound()

        assertEquals("\"gen\"", s.api.calls.single().etag)
    }

    @Test
    fun `credentials of another server than the entry are not used`() = runTest {
        val s = setup(entry(1, server = server1), creds = credentials2)

        assertEquals(AvatarRefresh.KEPT, s.service.refreshBound())

        assertTrue(s.api.calls.isEmpty())
        assertTrue(s.created.isEmpty())
    }

    @Test
    fun `backfill does not use credentials of another server than the entry`() = runTest {
        val s = backfillSetup()
        s.inactiveCredentials[2] = credentials1
        s.inactiveCredentials[3] = credentials2

        assertEquals(1, s.service.backfillInactive())

        assertEquals(listOf("user3"), s.api.calls.map { it.userId })
        assertEquals(listOf(3), s.store.writes.map { it.first })
    }

    @Test
    fun `D-A2 the credentials and the request run outside the lock, only the write holds it`() = runTest {
        lateinit var s: Setup
        s = backfillSetup {
            assertFalse(s.lock.inside, "the request runs while the account lock is free")
            DavResult.Ok(png)
        }

        assertEquals(2, s.service.backfillInactive())

        assertEquals(listOf(false, false), s.credentialReadsInsideLock)
        assertEquals(listOf(true, true), s.writesInsideLock)
        assertEquals(listOf(2, 3), s.lock.held)
    }

    @Test
    fun `D-A2 a lock that is busy at the write skips the account and the next trigger asks again`() = runTest {
        val s = backfillSetup()
        s.lock.busy += 2

        assertEquals(1, s.service.backfillInactive())
        assertEquals(2, s.api.calls.size, "the request was made, the write was skipped")

        s.lock.busy.clear()
        assertEquals(1, s.service.backfillInactive(), "a busy lock is no failure: no back-off")
        assertEquals(3, s.api.calls.size)
    }

    @Test
    fun `D-A2 an entry that changed during the request gets no write`() = runTest {
        lateinit var s: Setup
        s = backfillSetup {
            s.registry.update { AccountRegistryState(listOf(entry(1), entry(3, server = server2)), activeKey = 1, nextKey = 10) }
            DavResult.Ok(png)
        }

        assertEquals(1, s.service.backfillInactive())

        assertEquals(listOf(3), s.store.writes.map { it.first })
    }

    @Test
    fun `D-A2 a failed request backs the slot off for one hour, a failed slot does not hold back the others`() = runTest {
        val s = backfillSetup { userId ->
            if (userId == "user2") DavResult.Failed(RemoteFailure.Unreachable) else DavResult.Ok(png)
        }

        assertEquals(1, s.service.backfillInactive())
        assertEquals(listOf("user2", "user3"), s.api.calls.map { it.userId })

        // Slot 3 has data now; slot 2 is in back-off: nobody is asked.
        s.now += 1_000
        assertEquals(0, s.service.backfillInactive())
        s.now += hour - 1_001
        assertEquals(0, s.service.backfillInactive(), "one millisecond before the limit")
        assertEquals(2, s.api.calls.size)

        s.now += 1
        assertEquals(0, s.service.backfillInactive(), "at one hour slot 2 is asked again")
        assertEquals(listOf("user2", "user3", "user2"), s.api.calls.map { it.userId })

        s.now += hour - 1
        assertEquals(0, s.service.backfillInactive(), "a new failure starts a new hour")
        assertEquals(3, s.api.calls.size)
    }

    @Test
    fun `D-A2 an exception of the request is a failure too and starts the back-off`() = runTest {
        val s = backfillSetup { throw IllegalStateException("boom") }

        assertEquals(0, s.service.backfillInactive())
        assertEquals(0, s.service.backfillInactive())

        assertEquals(2, s.api.calls.size, "each slot was asked once")
    }

    @Test
    fun `D-A2 missing or unreadable credentials start no back-off`() = runTest {
        val s = backfillSetup()
        s.inactiveCredentials[2] = null
        s.inactiveFailure[3] = CredentialsUnavailableException()
        s.service.backfillInactive()

        s.inactiveCredentials[2] = credentials2
        s.inactiveFailure.clear()
        assertEquals(2, s.service.backfillInactive())
    }

    @Test
    fun `D-A2 an unstorable picture of an inactive account is not fetched on every trigger`() = runTest {
        val s = backfillSetup()
        s.store.result = false

        assertEquals(0, s.service.backfillInactive())
        assertEquals(0, s.service.backfillInactive())
        assertEquals(2, s.api.calls.size)

        s.now += hour - 1
        assertEquals(0, s.service.backfillInactive())
        assertEquals(2, s.api.calls.size, "one millisecond before the limit")

        s.now += 1
        assertEquals(0, s.service.backfillInactive())
        assertEquals(4, s.api.calls.size)
        assertEquals("\"abc\"", s.api.calls[2].etag, "the remembered etag is sent while nothing is stored")
    }

    @Test
    fun `a different server or user is asked even inside the interval`() = runTest {
        val s = setup(entry(1, server = server1))
        s.service.refreshBound()
        s.now += 1_000
        s.registry.update { st -> st.copy(accounts = listOf(entry(1, server = server2))) }
        s.auth.credentials = credentials2

        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())
        assertEquals(2, s.api.calls.size)
        assertEquals(server2, s.created.last().first)
    }

    @Test
    fun `a clock that went backwards does not throttle`() = runTest {
        val s = setup()
        s.service.refreshBound()
        s.now -= 5_000

        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())
        assertEquals(2, s.api.calls.size)
    }

    @Test
    fun `two triggers at once cost one request`() = runTest {
        val gate = CompletableDeferred<DavResult<AvatarAnswer>>()
        val s = setup { gate.await() }

        val appeared = async { s.service.refreshBound() }
        runCurrent()
        val firstSync = async { s.service.refreshBound() }
        runCurrent()
        gate.complete(DavResult.Ok(png))

        assertEquals(AvatarRefresh.STORED, appeared.await())
        assertEquals(AvatarRefresh.FRESH, firstSync.await())
        assertEquals(1, s.api.calls.size)
    }

    @Test
    fun `cancellation of the request passes through`() = runTest {
        val s = setup { throw CancellationException("cancelled") }

        assertFailsWith<CancellationException> { s.service.refreshBound() }
        assertTrue(s.store.writes.isEmpty())
    }

    @Test
    fun `cancellation while the credentials are read or the store writes passes through`() = runTest {
        val reading = setup()
        reading.auth.failure = CancellationException("cancelled")
        assertFailsWith<CancellationException> { reading.service.refreshBound() }

        val writing = setup()
        writing.store.failure = CancellationException("cancelled")
        assertFailsWith<CancellationException> { writing.service.refreshBound() }
    }

    @Test
    fun `cancelling a refresh that waits for the server gives the lock back`() = runTest {
        val gate = CompletableDeferred<DavResult<AvatarAnswer>>()
        val s = setup { gate.await() }

        val job = launch { s.service.refreshBound() }
        runCurrent()
        assertEquals(1, s.api.calls.size)
        job.cancel()
        runCurrent()
        assertTrue(job.isCancelled)

        gate.complete(DavResult.Ok(png))
        assertEquals(AvatarRefresh.STORED, s.service.refreshBound())
    }

    // ---- backfillInactive ----

    private fun backfillSetup(answer: suspend (String) -> DavResult<AvatarAnswer> = { DavResult.Ok(png) }): Setup {
        val s = Setup(entry(1), entry(2, server = server2), entry(3, server = server2), bound = 1, answer = answer)
        s.inactiveCredentials[2] = credentials2
        s.inactiveCredentials[3] = credentials2
        return s
    }

    @Test
    fun `D-A2 backfill fetches missing pictures of the other accounts without an etag and with their own credentials`() = runTest {
        val s = backfillSetup()

        assertEquals(2, s.service.backfillInactive())

        assertEquals(listOf(2, 3), s.store.writes.map { it.first })
        assertEquals(listOf("user2", "user3"), s.api.calls.map { it.userId })
        assertTrue(s.api.calls.all { it.etag == null })
        assertEquals(listOf(server2 to credentials2, server2 to credentials2), s.created)
        assertEquals(0, s.auth.calls, "the bound account's credentials are not used")
        assertEquals(listOf(2, 3), s.lock.held, "one slot after the other, each under its lock")
    }

    @Test
    fun `D-A2 backfill leaves the bound account and accounts that have metadata alone`() = runTest {
        val s = backfillSetup()
        s.store.metas[2] = AvatarMeta("\"x\"", custom = true)

        assertEquals(1, s.service.backfillInactive())

        assertEquals(listOf(3), s.store.writes.map { it.first })
        assertEquals(listOf("user3"), s.api.calls.map { it.userId })
    }

    @Test
    fun `D-A2 backfill skips accounts marked authInvalid and accounts in teardown`() = runTest {
        val s = Setup(entry(1), entry(2, authInvalid = true), entry(3, teardown = TeardownKind.LOGOUT), entry(4), bound = 1)
        for (k in 2..4) s.inactiveCredentials[k] = credentials2

        assertEquals(1, s.service.backfillInactive())

        assertEquals(listOf(4), s.store.writes.map { it.first })
        assertEquals(listOf(4), s.lock.held)
    }

    @Test
    fun `D-A2 backfill skips an account whose lock is busy and takes it at the next trigger`() = runTest {
        val s = backfillSetup()
        s.lock.busy += 2

        assertEquals(1, s.service.backfillInactive())
        assertEquals(listOf(3), s.store.writes.map { it.first })

        s.lock.busy.clear()
        assertEquals(1, s.service.backfillInactive())
        assertEquals(listOf(3, 2), s.store.writes.map { it.first })
    }

    @Test
    fun `D-A2 backfill skips silently when the credentials of a slot are missing or unreadable`() = runTest {
        val s = backfillSetup()
        s.inactiveCredentials[2] = null
        s.inactiveFailure[3] = CredentialsUnavailableException()

        assertEquals(0, s.service.backfillInactive())

        assertTrue(s.api.calls.isEmpty())
        assertTrue(s.store.writes.isEmpty())
    }

    @Test
    fun `D-A2 backfill ignores failures including 401 and changes no flag`() = runTest {
        val s = backfillSetup { userId ->
            if (userId == "user2") DavResult.Failed(RemoteFailure.AuthInvalid) else DavResult.Failed(RemoteFailure.Unreachable)
        }
        val before = s.registry.state.value

        assertEquals(0, s.service.backfillInactive())

        assertEquals(2, s.api.calls.size)
        assertTrue(s.store.writes.isEmpty())
        assertSame(before, s.registry.state.value, "the registry (authInvalid flags) is untouched")
        assertEquals(0, s.auth.calls)
    }

    @Test
    fun `D-A2 backfill goes on after a failure of one account`() = runTest {
        val s = backfillSetup { userId ->
            if (userId == "user2") throw IllegalStateException("boom") else DavResult.Ok(png)
        }

        assertEquals(1, s.service.backfillInactive())

        assertEquals(listOf(3), s.store.writes.map { it.first })
    }

    @Test
    fun `D-A2 a picture the store did not take is not counted and is asked again later`() = runTest {
        val s = backfillSetup()
        s.store.result = false

        assertEquals(0, s.service.backfillInactive())

        s.store.result = true
        s.now += hour
        assertEquals(2, s.service.backfillInactive())
    }

    @Test
    fun `D-A2 a generated or missing picture counts as known so it is not fetched again`() = runTest {
        val s = backfillSetup { DavResult.Ok(AvatarAnswer.NotFound) }

        assertEquals(2, s.service.backfillInactive())
        assertTrue(s.store.writes.all { it.second === AvatarAnswer.NotFound })
    }

    @Test
    fun `D-A2 cancellation passes through the backfill`() = runTest {
        val a = backfillSetup { throw CancellationException("cancelled") }
        assertFailsWith<CancellationException> { a.service.backfillInactive() }

        val b = backfillSetup()
        b.inactiveFailure[2] = CancellationException("cancelled")
        assertFailsWith<CancellationException> { b.service.backfillInactive() }
        assertTrue(b.store.writes.isEmpty())
    }

    @Test
    fun `backfill and refresh run one after the other`() = runTest {
        val gate = CompletableDeferred<DavResult<AvatarAnswer>>()
        val s = backfillSetup { gate.await() }

        val backfill = async { s.service.backfillInactive() }
        runCurrent()
        val refresh = async { s.service.refreshBound() }
        runCurrent()
        assertEquals(1, s.api.calls.size, "the refresh waits for the backfill")

        gate.complete(DavResult.Ok(png))

        assertEquals(2, backfill.await())
        assertEquals(AvatarRefresh.STORED, refresh.await())
        assertEquals(3, s.api.calls.size)
        assertFalse(s.store.writes.isEmpty())
    }

    @Test
    fun `SE-02 AvatarMeta hides the etag in toString and compares its fields`() {
        val meta = AvatarMeta("\"secret-etag\"", custom = true)

        assertFalse("secret-etag" in meta.toString())
        assertEquals(meta, AvatarMeta("\"secret-etag\"", true))
        assertEquals(meta.hashCode(), AvatarMeta("\"secret-etag\"", true).hashCode())
        assertTrue(meta != AvatarMeta("\"secret-etag\"", false))
        assertTrue(meta != AvatarMeta(null, true))
    }
}
