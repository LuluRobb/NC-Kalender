package de.lulurobb.nckalender.platform.account

import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.CredentialStore
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.account.InMemoryAccountRegistryStore
import de.lulurobb.nckalender.core.account.InMemoryCredentialStore
import de.lulurobb.nckalender.core.account.InMemoryPendingLoginStore
import de.lulurobb.nckalender.core.account.LocalDataWiper
import de.lulurobb.nckalender.core.account.PendingLogin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LegacyDataCleanupTest {

    private val calls = mutableListOf<String>()
    private val registry = InMemoryAccountRegistryStore(null)
    private val old = Credentials("https://nextcloud.example.org", "anna", "secret-app-password")
    private val credentials = InMemoryCredentialStore(old)
    private val pendingLogin = InMemoryPendingLoginStore(PendingLogin("https://nextcloud.example.org", "https://nextcloud.example.org/l", "t", Instant.EPOCH))

    /** Steps that fail, by name, while they are in this set. */
    private val failing = mutableSetOf<String>()

    private fun step(name: String): () -> Unit = {
        calls += name
        if (name in failing) throw IOException("$name failed")
    }

    private val wiper = object : LocalDataWiper {
        override fun wipeFiles() = step("wiper")()
    }

    /** What `markRevokeUncertain` answers ("the notice was set already"), and how often it ran. */
    private var noticeAlreadySet = false
    private var markCalls = 0

    private fun cleanup(
        creds: CredentialStore = credentials,
        mark: () -> Boolean = { calls += "mark"; markCalls++; noticeAlreadySet },
    ) = LegacyDataCleanup(
        registry = registry,
        credentials = creds,
        pendingLogin = object : de.lulurobb.nckalender.core.account.PendingLoginStore by pendingLogin {
            override fun clear() {
                step("pendingLogin")()
                pendingLogin.clear()
            }
        },
        wiper = wiper,
        deleteSyncState = step("syncState"),
        deleteBackfillMarker = step("backfillMarker"),
        cancelAlarm = step("alarm"),
        cancelWork = step("work"),
        cancelNotifications = step("notifications"),
        resetFlags = step("flags"),
        sweepSlots = step("sweepSlots"),
        markRevokeUncertain = mark,
    )

    private val allSteps = listOf("wiper", "pendingLogin", "syncState", "backfillMarker", "alarm", "work", "notifications", "flags", "sweepSlots")

    /** The steps with the "mark the notice" step that runs right before the credentials are cleared, when there was an old password. */
    private val allStepsWithMark = allSteps + "mark"

    @Test
    fun `KO-11 it is needed exactly while the registry is missing`() = runTest {
        assertTrue(cleanup().needed())

        cleanup().run()

        assertFalse(cleanup().needed())
    }

    @Test
    fun `KO-11 every step runs once, then the credentials are cleared and the empty registry is written`() = runTest {
        val result = cleanup().run()

        assertEquals(allStepsWithMark, calls)
        assertNull(credentials.load())
        assertNull(pendingLogin.load())
        assertEquals(AccountRegistryState(), registry.state.value)
        assertEquals(1, registry.writeCount)
        assertSame(old, result.oldCredentials)
    }

    @Test
    fun `a fresh install has no old credentials and the registry is created`() = runTest {
        val result = cleanup(InMemoryCredentialStore(null)).run()

        assertNull(result.oldCredentials)
        assertEquals(AccountRegistryState(), registry.state.value)
    }

    @Test
    fun `the cleanup can be repeated after it finished`() = runTest {
        cleanup().run()
        calls.clear()
        val again = InMemoryAccountRegistryStore(null)

        LegacyDataCleanup(
            again, credentials, pendingLogin, wiper, step("syncState"), step("backfillMarker"), step("alarm"), step("work"),
            step("notifications"), step("flags"), step("sweepSlots"),
        ).run()

        assertEquals(allSteps.filter { it != "pendingLogin" }, calls)
        assertEquals(AccountRegistryState(), again.state.value)
    }

    @Test
    fun `KO-11 a failing step throws, writes no registry, keeps the credentials and the others still run`() = runTest {
        for (name in allSteps) {
            calls.clear()
            failing.clear()
            failing += name
            credentials.save(old)

            val thrown = assertFailsWith<IOException>(name) { cleanup().run() }

            assertEquals("$name failed", thrown.message)
            assertEquals(allSteps, calls, name)
            assertNull(registry.state.value, name)
            assertEquals(0, registry.writeCount, name)
            // The old app password stays readable, so a repeated run can still revoke it.
            assertEquals(old, credentials.load(), name)
        }
    }

    @Test
    fun `a repeated run after a failure converges and reports the old credentials`() = runTest {
        failing += "wiper"
        assertFailsWith<IOException> { cleanup().run() }
        failing.clear()
        calls.clear()

        val result = cleanup().run()

        assertEquals(allStepsWithMark, calls)
        assertEquals(AccountRegistryState(), registry.state.value)
        assertEquals(old, result.oldCredentials)
        assertNull(credentials.load())
    }

    @Test
    fun `several failures are attached to the first one`() = runTest {
        failing += listOf("work", "flags")

        val thrown = assertFailsWith<IOException> { cleanup().run() }

        assertEquals("work failed", thrown.message)
        assertEquals(listOf("flags failed"), thrown.suppressed.map { it.message })
    }

    @Test
    fun `a failing credential clear leaves the registry missing`() = runTest {
        val broken = object : CredentialStore by credentials {
            override fun clear() {
                throw IOException("clear failed")
            }
        }

        assertFailsWith<IOException> { cleanup(broken).run() }

        assertNull(registry.state.value)
    }

    @Test
    fun `a failing registry write after all steps leaves the registry missing and the run repeats`() = runTest {
        registry.writeFailure = IOException("disk full")

        assertFailsWith<IOException> { cleanup().run() }
        assertNull(registry.state.value)

        registry.writeFailure = null
        cleanup().run()
        assertEquals(AccountRegistryState(), registry.state.value)
    }

    @Test
    fun `KO-11 credentials that cannot be read right now are not a failure, but the user is told, there is no revoke`() = runTest {
        val unavailable = object : CredentialStore by credentials {
            override fun load(): Credentials? = throw CredentialsUnavailableException()
        }

        val result = cleanup(unavailable).run()

        assertNull(result.oldCredentials)
        assertTrue(result.oldPasswordUnreadable)
        assertEquals(1, markCalls, "the notice is set because the old app password is deleted unread")
        assertEquals(AccountRegistryState(), registry.state.value)
    }

    @Test
    fun `KO-11 the notice is set after all other steps and just before the credentials are cleared, so a dying process still tells the user`() = runTest {
        var credentialsAtMark: Credentials? = null
        val result = cleanup(mark = { calls += "mark"; credentialsAtMark = credentials.load(); false }).run()

        assertEquals(allStepsWithMark, calls)
        assertEquals(old, credentialsAtMark, "the old credentials are still there when the notice is set")
        assertNull(credentials.load())
        assertSame(old, result.oldCredentials)
        assertFalse(result.oldPasswordUnreadable)
        assertFalse(result.noticeWasPending)
    }

    @Test
    fun `KO-11 the result says whether the notice was set before, so a confirmed revoke does not take back an older notice`() = runTest {
        noticeAlreadySet = true

        val result = cleanup().run()

        assertTrue(result.noticeWasPending)
    }

    @Test
    fun `KO-11 a fresh install sets no notice`() = runTest {
        cleanup(InMemoryCredentialStore(null)).run()

        assertEquals(0, markCalls)
    }

    @Test
    fun `KO-11 a failing step before the clear sets no notice, the repeated run sets it`() = runTest {
        failing += "wiper"
        assertFailsWith<IOException> { cleanup().run() }
        assertEquals(0, markCalls)
        assertEquals(old, credentials.load())

        failing.clear()
        cleanup().run()

        assertEquals(1, markCalls)
    }

    @Test
    fun `KO-11 a notice that cannot be set stops the cleanup before the credentials are cleared`() = runTest {
        assertFailsWith<IOException> { cleanup(mark = { throw IOException("settings") }).run() }

        assertEquals(old, credentials.load(), "the old password stays readable for the repeated run")
        assertNull(registry.state.value)
    }

    @Test
    fun `the result and the credentials show no secret in their text`() = runTest {
        val result = cleanup().run()

        assertFalse(result.toString().contains("secret"))
        assertFalse(result.toString().contains("example.org"))
    }

    // ---- the revoke of the old app password (KO-11 step 6) ----

    @Test
    fun `KO-11 the revoke reports success only when the server confirmed it`() = runTest {
        assertTrue(LegacyDataCleanup.revokeOldPassword(old, { true }))
        assertFalse(LegacyDataCleanup.revokeOldPassword(old, { false }))
    }

    @Test
    fun `KO-11 an exception or a timeout of the revoke counts as failed`() = runTest {
        assertFalse(LegacyDataCleanup.revokeOldPassword(old, { throw IOException("offline") }))
        assertFalse(LegacyDataCleanup.revokeOldPassword(old, { delay(10_000); true }, timeoutMillis = 5_000))
    }

    @Test
    fun `cancellation passes through the revoke`() = runTest {
        assertFailsWith<CancellationException> { LegacyDataCleanup.revokeOldPassword(old, { throw CancellationException("stop") }) }
    }

    @Test
    fun `the revoke gets exactly the old credentials`() = runTest {
        var seen: Credentials? = null

        LegacyDataCleanup.revokeOldPassword(old, { seen = it; true })

        assertSame(old, seen)
    }
}
