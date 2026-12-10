package de.lulurobb.nckalender.platform.keystore

import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.core.account.PendingLogin
import de.lulurobb.nckalender.platform.FakeKeyVault
import de.lulurobb.nckalender.platform.containsBytes
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class CredentialStoresTest {

    @TempDir
    lateinit var dir: File

    private val credentialVault = FakeKeyVault()
    private val pendingVault = FakeKeyVault()

    private fun credentialFile() = File(dir, KeystoreCredentialStore.FILE_NAME)

    private fun pendingFile() = File(dir, KeystorePendingLoginStore.FILE_NAME)

    private fun credentialStorage() = EncryptedFile(credentialFile(), credentialVault, "credentials")

    private fun pendingStorage() = EncryptedFile(pendingFile(), pendingVault, "pending-login")

    private val credentials = Credentials("https://cloud.example.org/nextcloud", "anna.beispiel", "abcde-fghij-klmno-pqrst-uvwxy")

    private val login = PendingLogin(
        baseUrl = "https://cloud.example.org",
        loginUrl = "https://cloud.example.org/login/v2/flow/tok-1234",
        pollToken = "poll-token-98765",
        startedAt = Instant.parse("2026-12-09T10:15:30.123456789Z"),
        serverVersion = "31.0.2",
        relogin = true,
    )

    @Test
    fun `KO-03 credentials are read back unchanged`() {
        val store = KeystoreCredentialStore(credentialStorage())
        assertNull(store.load())

        store.save(credentials)

        assertEquals(credentials, KeystoreCredentialStore(credentialStorage()).load())
    }

    @Test
    fun `KO-03 credentials with umlauts and quotes survive`() {
        val tricky = Credentials("https://cloud.example.org", "m\u00fcller \"x\"", "pa\u00df\\word\n\u00e4")
        val store = KeystoreCredentialStore(credentialStorage())
        store.save(tricky)

        assertEquals(tricky, store.load())
    }

    @Test
    fun `SE-02 neither password nor server nor user is readable in the credentials file`() {
        KeystoreCredentialStore(credentialStorage()).save(credentials)
        val bytes = credentialFile().readBytes()

        assertFalse(bytes.containsBytes("abcde-fghij".toByteArray()))
        assertFalse(bytes.containsBytes("cloud.example.org".toByteArray()))
        assertFalse(bytes.containsBytes("anna.beispiel".toByteArray()))
        assertFalse(bytes.containsBytes("appPassword".toByteArray()))
    }

    @Test
    fun `saving again replaces the credentials`() {
        val store = KeystoreCredentialStore(credentialStorage())
        store.save(credentials)
        val other = Credentials("https://cloud.example.org", "other", "new-password")
        store.save(other)

        assertEquals(other, store.load())
    }

    @Test
    fun `clear removes credentials, file and key`() {
        val store = KeystoreCredentialStore(credentialStorage())
        store.save(credentials)
        store.clear()

        assertNull(store.load())
        assertFalse(credentialFile().exists())
        assertFalse(credentialVault.hasAnyKey())
    }

    @Test
    fun `KO-04 an invalidated key reads as no credentials and a new save works`() {
        val store = KeystoreCredentialStore(credentialStorage())
        store.save(credentials)
        credentialVault.breakKey()

        assertNull(store.load())

        store.save(credentials)
        assertEquals(credentials, store.load())
    }

    @Test
    fun `content that is not valid credentials reads as no credentials`() {
        val storage = credentialStorage()
        val store = KeystoreCredentialStore(storage)
        for (plain in listOf(
            "not json",
            "[]",
            "{}",
            """{"v":1,"server":"https://cloud.example.org","loginName":"a"}""",
            """{"v":1,"server":"https://cloud.example.org","loginName":"a","appPassword":""}""",
            """{"v":1,"server":"https://cloud.example.org","loginName":"a","appPassword":5}""",
            """{"v":2,"server":"https://cloud.example.org","loginName":"a","appPassword":"b"}""",
        )) {
            storage.save(plain.toByteArray())
            assertNull(store.load(), plain)
        }
        storage.save("""{"v":1,"server":"https://cloud.example.org","loginName":"a","appPassword":"b"}""".toByteArray())
        assertNotNull(store.load())
    }

    @Test
    fun `7-2 a pending login is read back unchanged including the exact start time`() {
        val store = KeystorePendingLoginStore(pendingStorage())
        assertNull(store.load())

        store.save(login)

        assertEquals(login, KeystorePendingLoginStore(pendingStorage()).load())
    }

    @Test
    fun `a pending login without server version and relogin flag is read back`() {
        val minimal = PendingLogin("https://cloud.example.org", "https://cloud.example.org/login", "tok", Instant.parse("2026-12-09T10:00:00Z"))
        val store = KeystorePendingLoginStore(pendingStorage())
        store.save(minimal)

        val loaded = store.load()
        assertEquals(minimal, loaded)
        assertNull(loaded?.serverVersion)
        assertFalse(loaded?.relogin ?: true)
    }

    @Test
    fun `SE-02 poll token and login url are not readable in the pending login file`() {
        KeystorePendingLoginStore(pendingStorage()).save(login)
        val bytes = pendingFile().readBytes()

        assertFalse(bytes.containsBytes("poll-token".toByteArray()))
        assertFalse(bytes.containsBytes("flow/tok".toByteArray()))
        assertFalse(bytes.containsBytes("cloud.example.org".toByteArray()))
    }

    @Test
    fun `clearing the pending login does not touch the credentials`() {
        val credentialStore = KeystoreCredentialStore(credentialStorage())
        val pendingStore = KeystorePendingLoginStore(pendingStorage())
        credentialStore.save(credentials)
        pendingStore.save(login)

        pendingStore.clear()

        assertNull(pendingStore.load())
        assertEquals(credentials, credentialStore.load())
    }

    @Test
    fun `a damaged pending login reads as null`() {
        val storage = pendingStorage()
        val store = KeystorePendingLoginStore(storage)
        for (plain in listOf(
            "x",
            """{"v":1,"baseUrl":"https://cloud.example.org","loginUrl":"https://cloud.example.org/l","pollToken":"t","startedAt":"yesterday","relogin":false}""",
            """{"v":1,"baseUrl":"https://cloud.example.org","loginUrl":"https://cloud.example.org/l","pollToken":"t","startedAt":"2026-12-09T10:00:00Z"}""",
            """{"v":1,"baseUrl":"https://cloud.example.org","loginUrl":"","pollToken":"t","startedAt":"2026-12-09T10:00:00Z","relogin":false}""",
        )) {
            storage.save(plain.toByteArray())
            assertNull(store.load(), plain)
        }
    }

    @Test
    fun `a transient Keystore failure is reported by both stores and is not read as no secret`() {
        val credentialStore = KeystoreCredentialStore(credentialStorage())
        val pendingStore = KeystorePendingLoginStore(pendingStorage())
        credentialStore.save(credentials)
        pendingStore.save(login)
        credentialVault.existingAlwaysTransient = true
        pendingVault.existingAlwaysTransient = true

        assertFailsWith<CredentialsUnavailableException> { credentialStore.load() }
        assertFailsWith<CredentialsUnavailableException> { pendingStore.load() }

        credentialVault.existingAlwaysTransient = false
        pendingVault.existingAlwaysTransient = false
        assertEquals(credentials, credentialStore.load())
        assertEquals(login, pendingStore.load())
    }

    @Test
    fun `a pending login with candidate credentials is stored in one write and read back`() {
        val store = KeystorePendingLoginStore(pendingStorage())
        val withCandidate = login.withCandidate(Credentials("https://cloud.example.org", "anna.beispiel", "cand-pass-12345"))
        store.save(withCandidate)

        val loaded = store.load()
        assertEquals(withCandidate, loaded)
        assertEquals("cand-pass-12345", loaded?.candidate?.appPassword)
        assertFalse(pendingFile().readBytes().containsBytes("cand-pass".toByteArray()))
    }

    @Test
    fun `a pending login without candidate reads back with a null candidate`() {
        val store = KeystorePendingLoginStore(pendingStorage())
        store.save(login)

        assertNull(store.load()?.candidate)
    }

    @Test
    fun `a version 1 pending login file without candidate is still read`() {
        val storage = pendingStorage()
        storage.save(
            """{"v":1,"baseUrl":"https://cloud.example.org","loginUrl":"https://cloud.example.org/l","pollToken":"t","startedAt":"2026-12-09T10:00:00Z","serverVersion":null,"relogin":true}""".toByteArray(),
        )

        val loaded = KeystorePendingLoginStore(storage).load()
        assertEquals("t", loaded?.pollToken)
        assertEquals(true, loaded?.relogin)
        assertNull(loaded?.candidate)
    }

    @Test
    fun `a damaged candidate makes the pending login unreadable`() {
        val storage = pendingStorage()
        val store = KeystorePendingLoginStore(storage)
        val head = """{"v":2,"baseUrl":"https://cloud.example.org","loginUrl":"https://cloud.example.org/l","pollToken":"t","startedAt":"2026-12-09T10:00:00Z","relogin":false,"candidate":"""
        for (candidate in listOf("5", """{"server":"https://cloud.example.org"}""", """{"server":"a","loginName":"b","appPassword":""}""")) {
            storage.save((head + candidate + "}").toByteArray())
            assertNull(store.load(), candidate)
        }
    }

    @Test
    fun `the credentials and the pending login use different keys and files`() {
        assertFalse(KeySpecs.CREDENTIALS_ALIAS == KeySpecs.PENDING_LOGIN_ALIAS)
        assertFalse(KeystoreCredentialStore.FILE_NAME == KeystorePendingLoginStore.FILE_NAME)
        assertEquals("nck_credentials", KeySpecs.CREDENTIALS_ALIAS)
        assertEquals("credentials.bin", KeystoreCredentialStore.FILE_NAME)
    }
}
