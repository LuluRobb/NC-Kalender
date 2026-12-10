package de.lulurobb.nckalender.platform

import de.lulurobb.nckalender.platform.keystore.Failure
import de.lulurobb.nckalender.platform.keystore.KeyFailures
import de.lulurobb.nckalender.platform.keystore.KeyVault
import de.lulurobb.nckalender.platform.settings.KeyValueStore
import java.io.IOException
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Software AES keys instead of the AndroidKeyStore, two slots like the real vault, with switches for the failures of
 * the Keystore: transient ones ([ProviderException], like a daemon that is not ready) and permanent ones (a key that
 * cannot be used, an invalid key).
 */
internal class FakeKeyVault(first: SecretKey? = newKey()) : KeyVault {
    private val keys = arrayOf(first, null)

    /** Number of `create` calls per slot. */
    val createCount = IntArray(2)

    /** The next [transientExisting] calls of `existing` throw a transient failure. */
    var transientExisting = 0

    /** Every call of `existing` throws a transient failure while this is true. */
    var existingAlwaysTransient = false

    /** `create` throws this (when set). */
    var createFailure: Exception? = null

    /** The next `delete` calls of the slot throw (the key stays); use a large number for "always". */
    val deleteFailures = IntArray(2)

    override fun existing(slot: Int): SecretKey? {
        if (existingAlwaysTransient || transientExisting > 0) {
            if (transientExisting > 0) transientExisting--
            throw ProviderException("keystore not ready")
        }
        return keys[slot]
    }

    override fun create(slot: Int): SecretKey {
        createFailure?.let { throw it }
        createCount[slot]++
        return newKey().also { keys[slot] = it }
    }

    override fun delete(slot: Int) {
        if (deleteFailures[slot] > 0) {
            deleteFailures[slot]--
            throw IOException("delete failed")
        }
        keys[slot] = null
    }

    override fun classify(e: Exception): Failure = KeyFailures.classifyDefault(e)

    /** Replaces the key of [slot] by one that fails for good (like an invalidated Keystore key). */
    fun breakKey(slot: Int = 0) {
        keys[slot] = SecretKeySpec(ByteArray(5), "AES")
    }

    /** Replaces the key of [slot] by a different valid one: old ciphertext no longer decrypts. */
    fun swapKey(slot: Int = 0) {
        keys[slot] = newKey()
    }

    fun keyOf(slot: Int): SecretKey? = keys[slot]

    fun hasKey(slot: Int): Boolean = keys[slot] != null

    fun hasAnyKey(): Boolean = hasKey(0) || hasKey(1)

    companion object {
        fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }
}

/** Key-value store on a map, the JVM stand-in for SharedPreferences. */
internal class FakeKeyValueStore(initial: Map<String, Any?> = emptyMap()) : KeyValueStore {
    val values = LinkedHashMap<String, Any?>(initial)
    var writeCount = 0
        private set

    /** The next write throws this and changes nothing. */
    var writeFailure: Exception? = null

    override fun snapshot(): Map<String, Any?> = LinkedHashMap(values)

    override fun write(changes: Map<String, Any?>) {
        writeFailure?.let { throw it }
        writeCount++
        for ((key, value) in changes) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }
}

/** True when [part] occurs in this byte array. */
internal fun ByteArray.containsBytes(part: ByteArray): Boolean =
    part.isNotEmpty() && (0..size - part.size).any { start -> part.indices.all { this[start + it] == part[it] } }
