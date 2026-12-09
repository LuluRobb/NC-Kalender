package de.lulurobb.nckalender.platform.keystore

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.UnrecoverableKeyException
import javax.crypto.BadPaddingException
import javax.crypto.IllegalBlockSizeException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Whether a failure of a key operation can pass (try again later) or is final for the key (KO-04). */
internal enum class Failure { TRANSIENT, PERMANENT }

/**
 * Holder of the AES keys that protect one file of secrets (KO-03, SE-01). A vault has two key slots (0 and 1): a key
 * that failed for good is replaced by a new key in the other slot, and the old one is deleted only after the new file
 * was written. So a working key is never deleted before its replacement is safely in place.
 *
 * The interface exists so that the file logic ([EncryptedFile]) runs on the JVM with software keys; the device uses
 * [AndroidKeyVault]. Methods throw on every failure; [classify] tells what a failure means.
 */
internal interface KeyVault {
    /** The key of [slot], or null when there is none. Throws when the state cannot be determined. */
    fun existing(slot: Int): SecretKey?

    /** Creates a new key in [slot] and returns it. An older key in the same slot is replaced. */
    fun create(slot: Int): SecretKey

    /** Deletes the key of [slot]. Idempotent (no key is fine); throws when the key still exists afterwards. */
    fun delete(slot: Int)

    /** The meaning of an exception thrown by this vault or by a cipher that used one of its keys. */
    fun classify(e: Exception): Failure
}

/** The classification that holds for every vault: only these exceptions are final for a key, everything else may pass. */
internal object KeyFailures {
    fun classifyDefault(e: Throwable): Failure = when (e) {
        // KeyPermanentlyInvalidatedException is an InvalidKeyException; a failed tag check is a BadPaddingException.
        is UnrecoverableKeyException, is InvalidKeyException, is BadPaddingException, is IllegalBlockSizeException -> Failure.PERMANENT
        else -> Failure.TRANSIENT
    }
}

/** Names and parameters of the Keystore keys of the app. */
internal object KeySpecs {
    const val ANDROID_KEYSTORE = "AndroidKeyStore"

    /** Key of `credentials.bin` (7.2). Slot 1 has the suffix [SLOT_1_SUFFIX]. */
    const val CREDENTIALS_ALIAS = "nck_credentials"

    /** Key of `pending_login.bin` (7.2 step 4). A separate key, so that clearing one secret never touches the other. */
    const val PENDING_LOGIN_ALIAS = "nck_pending_login"

    const val SLOT_1_SUFFIX = "_b"

    const val AES_KEY_SIZE = 256
    const val AES_TRANSFORMATION = "AES/GCM/NoPadding"
    const val GCM_TAG_BITS = 128

    /**
     * AES-256-GCM key in the AndroidKeyStore. The key material cannot be exported. No user authentication and no
     * "unlocked device" requirement: the background sync must read the app password with a locked screen (KO-03, SY-05).
     */
    fun keySpec(alias: String): KeyGenParameterSpec =
        KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(AES_KEY_SIZE)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(false)
            .build()
}

/** [KeyVault] backed by the AndroidKeyStore: slot 0 is [baseAlias], slot 1 is [baseAlias] plus `_b`. */
internal class AndroidKeyVault(private val baseAlias: String) : KeyVault {

    private fun alias(slot: Int): String = if (slot == 0) baseAlias else baseAlias + KeySpecs.SLOT_1_SUFFIX

    override fun existing(slot: Int): SecretKey? = keyStore().getKey(alias(slot), null) as? SecretKey

    override fun create(slot: Int): SecretKey {
        val generator = KeyGenerator.getInstance("AES", KeySpecs.ANDROID_KEYSTORE)
        generator.init(KeySpecs.keySpec(alias(slot)))
        return generator.generateKey()
    }

    override fun delete(slot: Int) {
        val keyStore = keyStore()
        if (keyStore.containsAlias(alias(slot))) keyStore.deleteEntry(alias(slot))
        if (keyStore.containsAlias(alias(slot))) throw KeyStoreException("Key was not deleted")
    }

    override fun classify(e: Exception): Failure {
        // A Keystore error that the system marks as transient (daemon busy, not ready after boot) is never final.
        val transient = generateSequence<Throwable>(e) { it.cause }
            .any { it is android.security.KeyStoreException && it.isTransientFailure }
        return if (transient) Failure.TRANSIENT else KeyFailures.classifyDefault(e)
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(KeySpecs.ANDROID_KEYSTORE).apply { load(null) }
}
