package de.lulurobb.nckalender.platform.keystore

import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import de.lulurobb.nckalender.platform.FakeKeyVault
import de.lulurobb.nckalender.platform.containsBytes
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.security.ProviderException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EncryptedFileTest {

    @TempDir
    lateinit var dir: File

    private val secret = "geheim-Passwort-\u00e4\u00f6\u00fc-4711".toByteArray()

    private fun file() = File(dir, "secret.bin")

    private fun tempFile() = File(dir, "secret.bin.tmp")

    private fun storage(vault: FakeKeyVault = FakeKeyVault(), purpose: String = "test") = EncryptedFile(file(), vault, purpose)

    private fun savedWith(vault: FakeKeyVault = FakeKeyVault()): EncryptedFile = storage(vault).also { it.save(secret) }

    private fun slotOfFile(): Int = file().readBytes()[1].toInt()

    private fun patch(index: Int, value: Int) {
        val bytes = file().readBytes()
        bytes[index] = value.toByte()
        file().writeBytes(bytes)
    }

    // ---- round trip ----

    @Test
    fun `KO-03 a saved secret is read back and is not in the file as plain text`() {
        val storage = savedWith()

        assertContentEquals(secret, storage.load())
        assertFalse(file().readBytes().containsBytes("Passwort".toByteArray()))
    }

    @Test
    fun `the file has the documented header with a 12 byte IV`() {
        savedWith()
        val bytes = file().readBytes()

        assertEquals(2, bytes[0].toInt())
        assertEquals(0, bytes[1].toInt())
        assertEquals(12, bytes[2].toInt())
    }

    @Test
    fun `every save uses a fresh IV`() {
        val storage = savedWith()
        val first = file().readBytes()
        storage.save(secret)

        assertFalse(first.contentEquals(file().readBytes()))
    }

    @Test
    fun `nothing stored reads as null`() {
        assertNull(storage().load())
    }

    @Test
    fun `a save leaves no temporary file behind`() {
        savedWith()

        assertEquals(listOf("secret.bin"), dir.list()!!.toList())
    }

    @Test
    fun `a leftover temporary file from an earlier crash does not disturb a save`() {
        tempFile().writeBytes(ByteArray(500) { 7 })
        val storage = storage()
        storage.save(secret)

        assertContentEquals(secret, storage.load())
        assertEquals(listOf("secret.bin"), dir.list()!!.toList())
    }

    // ---- permanent failures: gone, null ----

    @Test
    fun `KO-04 a key that was replaced reads as null instead of failing`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.swapKey()

        assertNull(storage.load())
    }

    @Test
    fun `a deleted key reads as null`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.delete(0)

        assertNull(storage.load())
    }

    @Test
    fun `an invalid key reads as null`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.breakKey()

        assertNull(storage.load())
    }

    @Test
    fun `a flipped byte in the ciphertext reads as null`() {
        val storage = savedWith()
        val bytes = file().readBytes()
        bytes[bytes.size - 3] = (bytes[bytes.size - 3].toInt() xor 1).toByte()
        file().writeBytes(bytes)

        assertNull(storage.load())
    }

    @Test
    fun `a truncated or empty file reads as null`() {
        val storage = savedWith()
        file().writeBytes(file().readBytes().copyOf(10))
        assertNull(storage.load())

        file().writeBytes(ByteArray(0))
        assertNull(storage.load())

        file().writeBytes(byteArrayOf(2))
        assertNull(storage.load())
    }

    @Test
    fun `an unknown format byte reads as null`() {
        val storage = savedWith()
        patch(0, 9)

        assertNull(storage.load())
    }

    @Test
    fun `an IV length byte other than 12 reads as null`() {
        val storage = savedWith()
        for (length in listOf(0, 255, 13, 11)) {
            patch(2, length)
            assertNull(storage.load(), "IV length $length")
        }
    }

    @Test
    fun `a changed IV byte reads as null`() {
        val storage = savedWith()
        patch(5, file().readBytes()[5].toInt() xor 1)

        assertNull(storage.load())
    }

    @Test
    fun `a changed key slot byte reads as null`() {
        val storage = savedWith()
        for (slot in listOf(1, 2, 255)) {
            patch(1, slot)
            assertNull(storage.load(), "slot $slot")
        }
    }

    @Test
    fun `content of another purpose does not decrypt`() {
        val vault = FakeKeyVault()
        storage(vault, purpose = "credentials").save(secret)

        assertNull(storage(vault, purpose = "pending-login").load())
    }

    @Test
    fun `a file above the size limit reads as null without being decrypted`() {
        val storage = savedWith()
        file().writeBytes(ByteArray(EncryptedFile.MAX_FILE_BYTES + 1) { 2 })

        assertNull(storage.load())
    }

    // ---- transient failures: thrown, never null ----

    @Test
    fun `a transient Keystore failure on load is thrown and is not read as no secret`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.existingAlwaysTransient = true

        assertFailsWith<CredentialsUnavailableException> { storage.load() }

        vault.existingAlwaysTransient = false
        assertContentEquals(secret, storage.load())
    }

    @Test
    fun `a transient failure that passes after one retry is not reported`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.transientExisting = 1

        assertContentEquals(secret, storage.load())
    }

    @Test
    fun `two transient failures in a row are reported`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.transientExisting = 2

        assertFailsWith<CredentialsUnavailableException> { storage.load() }
    }

    @Test
    fun `an unreadable file that is a folder is a transient failure`() {
        file().mkdirs()
        File(file(), "x").writeText("x")

        assertFailsWith<CredentialsUnavailableException> { storage().load() }
    }

    @Test
    fun `a transient failure on save is thrown and changes nothing`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        val before = file().readBytes()
        val key = vault.keyOf(0)
        vault.existingAlwaysTransient = true

        assertFailsWith<CredentialsUnavailableException> { storage.save("new".toByteArray()) }

        assertContentEquals(before, file().readBytes())
        assertEquals(key, vault.keyOf(0))
        assertEquals(0, vault.createCount[0] + vault.createCount[1])
    }

    // ---- key replacement ----

    @Test
    fun `a first save creates the key in slot 0`() {
        val vault = FakeKeyVault(first = null)
        val storage = storage(vault)
        storage.save(secret)

        assertEquals(1, vault.createCount[0])
        assertContentEquals(secret, storage.load())
    }

    @Test
    fun `a missing key with an old file is created again in the same slot`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.delete(0)

        storage.save("new".toByteArray())

        assertEquals(1, vault.createCount[0])
        assertContentEquals("new".toByteArray(), storage.load())
    }

    @Test
    fun `a key that failed for good is replaced in the other slot and the old key goes only after the write`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.breakKey(0)

        storage.save("new".toByteArray())

        assertEquals(1, vault.createCount[1])
        assertEquals(1, slotOfFile())
        assertFalse(vault.hasKey(0))
        assertContentEquals("new".toByteArray(), storage.load())

        // The next save reuses the key of slot 1, and a failure of that key moves back to slot 0.
        storage.save("again".toByteArray())
        assertEquals(1, vault.createCount[1])
        vault.breakKey(1)
        storage.save("third".toByteArray())
        assertEquals(0, slotOfFile())
        assertContentEquals("third".toByteArray(), storage.load())
    }

    @Test
    fun `SE-01 key replaced, then the write fails - old file and old key stay as they were`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.breakKey(0)
        val before = file().readBytes()
        val brokenKey = vault.keyOf(0)
        tempFile().mkdirs() // the temporary file cannot be created

        assertFailsWith<IOException> { storage.save("new".toByteArray()) }

        assertContentEquals(before, file().readBytes())
        assertEquals(brokenKey, vault.keyOf(0))
        assertFalse(vault.hasKey(1))
    }

    @Test
    fun `a failed write with a working key leaves the old file and key usable`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        val before = file().readBytes()
        tempFile().mkdirs()

        assertFailsWith<IOException> { storage.save("new".toByteArray()) }

        assertContentEquals(before, file().readBytes())
        assertContentEquals(secret, storage.load())
        assertEquals(0, vault.createCount[0] + vault.createCount[1])
    }

    @Test
    fun `a failed key creation is thrown and leaves file and old key untouched`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.breakKey(0)
        val before = file().readBytes()
        val brokenKey = vault.keyOf(0)
        vault.createFailure = ProviderException("no key")

        assertFailsWith<CredentialsUnavailableException> { storage.save("new".toByteArray()) }

        assertContentEquals(before, file().readBytes())
        assertEquals(brokenKey, vault.keyOf(0))
    }

    @Test
    fun `a stale key that cannot be deleted after a successful replacement does not fail the save`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.breakKey(0)
        vault.deleteFailures[0] = 5

        storage.save("new".toByteArray())

        assertContentEquals("new".toByteArray(), storage.load())
    }

    // ---- clear ----

    @Test
    fun `clear removes file, leftover temporary file and both keys`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.create(1)
        tempFile().writeBytes(byteArrayOf(1, 2, 3))

        storage.clear()

        assertFalse(storage.exists())
        assertEquals(emptyList(), dir.list()!!.toList())
        assertFalse(vault.hasAnyKey())
        assertNull(storage.load())
    }

    @Test
    fun `clear is idempotent`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)

        storage.clear()
        storage.clear()

        assertFalse(vault.hasAnyKey())
    }

    @Test
    fun `clear tries a failing delete twice`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.deleteFailures[0] = 1

        storage.clear()

        assertFalse(vault.hasKey(0))
    }

    @Test
    fun `clear throws when a key cannot be deleted but still deletes everything else`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        vault.create(1)
        vault.deleteFailures[0] = 100

        assertFailsWith<IOException> { storage.clear() }

        assertFalse(storage.exists())
        assertFalse(vault.hasKey(1))
        assertTrue(vault.hasKey(0))
    }

    @Test
    fun `a save after a clear works with a new key`() {
        val vault = FakeKeyVault()
        val storage = savedWith(vault)
        storage.clear()
        storage.save("again".toByteArray())

        assertContentEquals("again".toByteArray(), storage.load())
    }

    // ---- concurrency ----

    @Test
    fun `save, load and clear from several threads never fail and never return foreign content`() {
        val storage = storage()
        val first = "first-secret".toByteArray()
        val second = "second-secret".toByteArray()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (0 until 4).map { worker ->
                Callable {
                    repeat(150) { round ->
                        when ((round + worker) % 5) {
                            0 -> storage.save(first)
                            1 -> storage.save(second)
                            2 -> storage.clear()
                            else -> {
                                val loaded = storage.load()
                                assertTrue(loaded == null || loaded.contentEquals(first) || loaded.contentEquals(second))
                            }
                        }
                    }
                }
            }
            pool.invokeAll(tasks).forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
        assertTrue(dir.list()!!.all { it == "secret.bin" })
    }
}
