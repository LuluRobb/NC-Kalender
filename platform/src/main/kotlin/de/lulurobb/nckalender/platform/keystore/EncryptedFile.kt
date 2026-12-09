package de.lulurobb.nckalender.platform.keystore

import de.lulurobb.nckalender.core.account.CredentialsUnavailableException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * One secret blob in a file, encrypted with AES-256-GCM under a key of a [KeyVault] (7.2, KO-03).
 *
 * File layout: `[format byte 2][key slot 0 or 1][IV length 12][IV][ciphertext with GCM tag]`, at most [MAX_FILE_BYTES].
 * The IV is chosen by the cipher for every write. [purpose], the format byte and the slot are bound to the ciphertext
 * as additional authenticated data, so neither the content of one file nor a changed header can be moved around.
 *
 * Failure contract (matches the ports, SE-01, SE-02):
 * - [load] returns null only for "gone": no file, a file that is damaged, too large or of an unknown layout, a key that
 *   is missing or permanently invalid while the file exists, or an authentication tag mismatch under a working key.
 *   Every other failure is transient (Keystore not ready, I/O error that may pass): it is tried once more, and if it
 *   persists [CredentialsUnavailableException] is thrown. The caller must not treat that as "no credentials".
 * - [save] encrypts first and replaces the file by an atomic rename, so there is never a half-written file. A key is
 *   replaced only when it is missing or failed for good; the replacement is created in the other slot and the old key
 *   is deleted after the rename, so a working key is never deleted before the new file is in place. Every other failure
 *   (also transient ones, as [CredentialsUnavailableException]) is thrown and leaves file and keys as they were.
 * - [clear] deletes the file, a leftover temporary file and both keys. Each delete is tried twice and verified. It is
 *   idempotent and throws the first failure when something remains.
 *
 * The file lives in `noBackupFilesDir`, which the backup and device-transfer rules exclude (SE-04). Secrets handled as
 * `String` (the credentials model uses Strings) cannot be wiped from the JVM heap; only the byte arrays here are
 * zeroed by the callers. The protection is the encryption at rest, not memory hygiene.
 */
internal class EncryptedFile(
    private val file: File,
    private val vault: KeyVault,
    private val purpose: String,
) {
    private val lock = Any()

    /** True when a file exists (it may still be unreadable). */
    fun exists(): Boolean = file.isFile

    /** Encrypts [plain] and replaces the stored file. The caller wipes [plain] afterwards. */
    fun save(plain: ByteArray): Unit = synchronized(lock) {
        val current = storedSlot() ?: 0
        val existing = try {
            vault.existing(current)
        } catch (e: Exception) {
            if (vault.classify(e) == Failure.TRANSIENT) throw CredentialsUnavailableException(e)
            null
        }
        var slot = current
        var created = false
        var sealed: ByteArray? = null
        if (existing != null) {
            try {
                sealed = sealWith(existing, current, plain)
            } catch (e: Exception) {
                // A key that cannot encrypt for good is replaced; anything else may pass and is reported.
                if (vault.classify(e) == Failure.TRANSIENT) throw CredentialsUnavailableException(e)
                slot = 1 - current
            }
        }
        if (sealed == null) {
            val fresh = try {
                vault.create(slot)
            } catch (e: Exception) {
                throw if (vault.classify(e) == Failure.TRANSIENT) CredentialsUnavailableException(e) else e
            }
            created = true
            try {
                sealed = sealWith(fresh, slot, plain)
            } catch (e: Exception) {
                deleteQuietly(slot)
                throw if (vault.classify(e) == Failure.TRANSIENT) CredentialsUnavailableException(e) else e
            }
        }
        try {
            writeAtomically(file, checkNotNull(sealed))
        } catch (e: Exception) {
            if (created) deleteQuietly(slot)
            throw e
        }
        // The new file is in place: only now the key of the other slot may go.
        if (created && slot != current) deleteQuietly(current)
    }

    /** The decrypted content, or null for "gone"; throws [CredentialsUnavailableException] (see the class comment). */
    fun load(): ByteArray? = synchronized(lock) {
        var lastFailure: Exception? = null
        for (attempt in 1..2) {
            try {
                return@synchronized tryLoad()
            } catch (e: Exception) {
                if (vault.classify(e) == Failure.PERMANENT) return@synchronized null
                lastFailure = e
            }
        }
        throw CredentialsUnavailableException(lastFailure)
    }

    /** Deletes file and keys (see the class comment). */
    fun clear(): Unit = synchronized(lock) {
        var failure: Exception? = null
        fun step(action: () -> Unit) {
            for (attempt in 1..2) {
                try {
                    action()
                    return
                } catch (e: Exception) {
                    if (attempt == 2) {
                        val first = failure
                        if (first == null) failure = e else first.addSuppressed(e)
                    }
                }
            }
        }
        // Files first, keys last: a file without its key is harmless, a key without its file too.
        step { deleteFile(file) }
        step { deleteFile(File(file.absoluteFile.parentFile, file.name + TEMP_SUFFIX)) }
        step { vault.delete(0) }
        step { vault.delete(1) }
        failure?.let { throw it }
    }

    private fun tryLoad(): ByteArray? {
        val path = file.toPath()
        val bytes = try {
            if (Files.size(path) > MAX_FILE_BYTES) return null
            Files.readAllBytes(path)
        } catch (_: NoSuchFileException) {
            return null
        }
        if (bytes.size > MAX_FILE_BYTES || bytes.size < HEADER_BYTES + IV_BYTES + GCM_TAG_BYTES) return null
        if (bytes[0] != FORMAT || bytes[2].toInt() != IV_BYTES) return null
        val slot = bytes[1].toInt()
        if (slot != 0 && slot != 1) return null
        val key = vault.existing(slot) ?: return null
        val cipher = Cipher.getInstance(KeySpecs.AES_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(KeySpecs.GCM_TAG_BITS, bytes, HEADER_BYTES, IV_BYTES))
        cipher.updateAAD(aad(slot))
        return cipher.doFinal(bytes, HEADER_BYTES + IV_BYTES, bytes.size - HEADER_BYTES - IV_BYTES)
    }

    /** The key slot named by the header of the stored file, or null when there is no usable header. */
    private fun storedSlot(): Int? = try {
        file.inputStream().use { input ->
            val header = ByteArray(2)
            if (input.read(header) == 2 && header[0] == FORMAT && (header[1].toInt() == 0 || header[1].toInt() == 1)) header[1].toInt() else null
        }
    } catch (_: IOException) {
        null
    }

    private fun sealWith(key: SecretKey, slot: Int, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(KeySpecs.AES_TRANSFORMATION)
        // The Keystore chooses a random IV; randomized encryption is required by the key spec.
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad(slot))
        val iv = cipher.iv
        check(iv.size == IV_BYTES) { "Unexpected IV length" }
        val ciphertext = cipher.doFinal(plain)
        val out = ByteArray(HEADER_BYTES + iv.size + ciphertext.size)
        out[0] = FORMAT
        out[1] = slot.toByte()
        out[2] = iv.size.toByte()
        iv.copyInto(out, HEADER_BYTES)
        ciphertext.copyInto(out, HEADER_BYTES + iv.size)
        return out
    }

    private fun aad(slot: Int): ByteArray = "nck:$purpose".toByteArray(Charsets.UTF_8) + byteArrayOf(FORMAT, slot.toByte())

    private fun deleteQuietly(slot: Int) {
        try {
            vault.delete(slot)
        } catch (_: Exception) {
            // A stale key without its file is harmless; the next save or clear removes it.
        }
    }

    internal companion object {
        const val FORMAT: Byte = 2
        const val HEADER_BYTES = 3
        const val IV_BYTES = 12
        const val GCM_TAG_BYTES = KeySpecs.GCM_TAG_BITS / 8
        const val MAX_FILE_BYTES = 64 * 1024
        const val TEMP_SUFFIX = ".tmp"
        private const val MOVE_ATTEMPTS = 5
        private const val MOVE_RETRY_MILLIS = 20L

        /** Deletes [target] if it exists and checks that it is gone. */
        fun deleteFile(target: File) {
            Files.deleteIfExists(target.toPath())
            if (target.exists()) throw IOException("File was not deleted")
        }

        /**
         * Writes [bytes] to [target] through a temporary file and an atomic rename, so readers never see half a file.
         * The temporary file is removed on every failure; the folder is synced after the rename where the system allows it.
         */
        fun writeAtomically(target: File, bytes: ByteArray) {
            val directory = target.absoluteFile.parentFile
            directory?.mkdirs()
            val temp = File(directory, target.name + TEMP_SUFFIX)
            try {
                FileOutputStream(temp).use { out ->
                    out.write(bytes)
                    out.flush()
                    out.fd.sync()
                }
                move(temp, target)
            } catch (e: Exception) {
                temp.delete()
                throw e
            }
            syncDirectory(directory)
        }

        /**
         * Renames [temp] over [target]. Where another process may briefly hold the target open (a virus scanner on a
         * desktop JVM; not on Android) the rename is tried a few times.
         */
        private fun move(temp: File, target: File) {
            for (attempt in 1..MOVE_ATTEMPTS) {
                try {
                    try {
                        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                    return
                } catch (e: AccessDeniedException) {
                    if (attempt == MOVE_ATTEMPTS) throw e
                    Thread.sleep(MOVE_RETRY_MILLIS)
                }
            }
        }

        private fun syncDirectory(directory: File?) {
            if (directory == null) return
            try {
                FileChannel.open(directory.toPath(), StandardOpenOption.READ).use { it.force(true) }
            } catch (_: Exception) {
                // Not possible on every system (for example Windows); the rename itself is already done.
            }
        }
    }
}
