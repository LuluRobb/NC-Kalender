package de.lulurobb.nckalender.platform

import android.content.Context
import android.security.keystore.KeyInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.PendingLogin
import de.lulurobb.nckalender.platform.keystore.AndroidKeyVault
import de.lulurobb.nckalender.platform.keystore.EncryptedFile
import de.lulurobb.nckalender.platform.keystore.KeystoreCredentialStore
import de.lulurobb.nckalender.platform.keystore.KeystorePendingLoginStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore
import java.time.Instant
import javax.crypto.SecretKeyFactory

/**
 * Keystore parts on a real device or emulator (KO-03, SE-01, 7.2). They use own key aliases and files, so they never
 * touch the credentials of an installed app.
 */
@RunWith(AndroidJUnit4::class)
class KeystoreDeviceTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.noBackupFilesDir, "test-keystore").apply { mkdirs() }
    private val credentialAlias = "nck_test_credentials"
    private val pendingAlias = "nck_test_pending"

    private fun credentialStorage() = EncryptedFile(File(dir, "credentials.bin"), AndroidKeyVault(credentialAlias), "credentials")

    private fun pendingStorage() = EncryptedFile(File(dir, "pending_login.bin"), AndroidKeyVault(pendingAlias), "pending-login")

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @After
    fun cleanUp() {
        for (alias in listOf(credentialAlias, pendingAlias)) {
            AndroidKeyVault(alias).delete(0)
            AndroidKeyVault(alias).delete(1)
        }
        dir.deleteRecursively()
    }

    private val credentials = Credentials("https://cloud.example.org", "anna.beispiel", "abcde-fghij-klmno-pqrst-uvwxy")

    @Test
    fun credentialsRoundTripAndNoPlainTextOnDisk() {
        val store = KeystoreCredentialStore(credentialStorage())
        assertNull(store.load())

        store.save(credentials)

        assertEquals(credentials, KeystoreCredentialStore(credentialStorage()).load())
        val bytes = File(dir, "credentials.bin").readBytes()
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("abcde-fghij"))
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("example.org"))
    }

    @Test
    fun keyIsNotExportableAndNeedsNoUserAuthentication() {
        KeystoreCredentialStore(credentialStorage()).save(credentials)

        val key = keyStore().getKey(credentialAlias, null) as javax.crypto.SecretKey
        assertNull("key material must not be exportable", key.encoded)
        val info = SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore").getKeySpec(key, KeyInfo::class.java) as KeyInfo
        assertFalse("background sync must work with a locked screen", info.isUserAuthenticationRequired)
        assertEquals(256, info.keySize)
    }

    @Test
    fun clearRemovesFileAndKey() {
        val store = KeystoreCredentialStore(credentialStorage())
        store.save(credentials)
        assertTrue(keyStore().containsAlias(credentialAlias))

        store.clear()

        assertNull(store.load())
        assertFalse(File(dir, "credentials.bin").exists())
        assertFalse(keyStore().containsAlias(credentialAlias))
    }

    @Test
    fun aDeletedKeyReadsAsNoCredentialsAndANewSaveWorks() {
        val store = KeystoreCredentialStore(credentialStorage())
        store.save(credentials)
        keyStore().deleteEntry(credentialAlias)

        assertNull(store.load())

        store.save(credentials)
        assertEquals(credentials, store.load())
    }

    @Test
    fun aDamagedFileReadsAsNoCredentials() {
        val store = KeystoreCredentialStore(credentialStorage())
        store.save(credentials)
        val file = File(dir, "credentials.bin")
        val bytes = file.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        file.writeBytes(bytes)

        assertNull(store.load())
    }

    @Test
    fun pendingLoginRoundTripWithItsOwnKey() {
        val login = PendingLogin(
            "https://cloud.example.org",
            "https://cloud.example.org/login/v2/flow/tok",
            "poll-token",
            Instant.parse("2026-12-09T10:15:30.123456789Z"),
            "31.0.2",
            true,
        )
        val credentialStore = KeystoreCredentialStore(credentialStorage())
        val pendingStore = KeystorePendingLoginStore(pendingStorage())
        credentialStore.save(credentials)
        pendingStore.save(login)

        assertEquals(login, pendingStore.load())
        pendingStore.clear()

        assertNull(pendingStore.load())
        assertEquals(credentials, credentialStore.load())
        assertFalse(keyStore().containsAlias(pendingAlias))
        assertTrue(keyStore().containsAlias(credentialAlias))
    }

    @Test
    fun aLostKeyReadsAsNoCredentialsAndASaveCreatesItAgain() {
        val store = KeystoreCredentialStore(credentialStorage())
        store.save(credentials)
        // A lost key of slot 0: the file stays, the key is gone. That is "no credentials", and a save creates a key again.
        keyStore().deleteEntry(credentialAlias)
        assertNull(store.load())

        store.save(credentials)

        assertEquals(credentials, store.load())
        assertTrue(keyStore().containsAlias(credentialAlias))
    }

    @Test
    fun clearDeletesBothKeySlots() {
        val vault = AndroidKeyVault(credentialAlias)
        vault.create(0)
        vault.create(1)
        assertTrue(keyStore().containsAlias(credentialAlias))
        assertTrue(keyStore().containsAlias(credentialAlias + "_b"))

        credentialStorage().clear()

        assertFalse(keyStore().containsAlias(credentialAlias))
        assertFalse(keyStore().containsAlias(credentialAlias + "_b"))
    }

    @Test
    fun theStoresOfTheAppClassUseNoBackupFilesUnderTestNames() {
        // Test-only file names and key aliases: the real credentials.bin and nck_credentials are never touched.
        val credentialStore = KeystoreCredentialStore(context, "nck_test_credentials.bin", credentialAlias)
        credentialStore.save(credentials)
        assertTrue(File(context.noBackupFilesDir, "nck_test_credentials.bin").isFile)
        credentialStore.clear()
        assertFalse(File(context.noBackupFilesDir, "nck_test_credentials.bin").exists())

        val pendingStore = KeystorePendingLoginStore(context, "nck_test_pending.bin", pendingAlias)
        pendingStore.save(PendingLogin("https://cloud.example.org", "https://cloud.example.org/l", "t", Instant.parse("2026-12-09T10:00:00Z")))
        assertTrue(File(context.noBackupFilesDir, "nck_test_pending.bin").isFile)
        pendingStore.clear()
        assertFalse(File(context.noBackupFilesDir, "nck_test_pending.bin").exists())
    }
}
