package de.lulurobb.nckalender.platform.keystore

import android.content.Context
import de.lulurobb.nckalender.core.account.CredentialStore
import de.lulurobb.nckalender.core.account.Credentials
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * [CredentialStore] on an Android Keystore key (KO-03, SE-01, 7.2): the content `{server, loginName, appPassword}` is
 * JSON, encrypted with AES-256-GCM under the key `nck_credentials` (no user authentication, not exportable) and stored
 * in `noBackupFilesDir/credentials.bin`. The password never lies unencrypted on the storage and never goes to the
 * database or a log.
 *
 * [load] returns null only for "gone" (no file, damaged file, key missing or permanently invalid, tag mismatch): the
 * app asks for a new login (KO-04). A transient failure (Keystore not ready, I/O error) is tried once more and then
 * thrown as [de.lulurobb.nckalender.core.account.CredentialsUnavailableException]; it must never be read as "no
 * credentials". [save] throws when it cannot store; file and keys are unchanged then. [clear] also deletes the key
 * material and throws when something could not be deleted.
 *
 * `Credentials` holds Strings, which cannot be wiped from the JVM heap; only the encoded bytes are zeroed here.
 */
class KeystoreCredentialStore internal constructor(
    private val storage: EncryptedFile,
) : CredentialStore {

    /** The store of the single-account version: `credentials.bin` in `noBackupFilesDir`, key `nck_credentials`. Only the one-time cleanup of the old data (KO-11) still uses it; the slots use the constructor with names. */
    constructor(context: Context) : this(context, FILE_NAME, KeySpecs.CREDENTIALS_ALIAS)

    /** A store with other file and key names: the store of an account slot (`SlotPorts`, 16.2) and device tests. */
    internal constructor(context: Context, fileName: String, keyAlias: String) : this(
        EncryptedFile(
            file = File(context.noBackupFilesDir, fileName),
            vault = AndroidKeyVault(keyAlias),
            purpose = "credentials",
        ),
    )

    override fun load(): Credentials? {
        val plain = storage.load() ?: return null
        try {
            return CredentialsCodec.decode(plain)
        } finally {
            plain.fill(0)
        }
    }

    override fun save(credentials: Credentials) {
        val plain = CredentialsCodec.encode(credentials)
        try {
            storage.save(plain)
        } finally {
            plain.fill(0)
        }
    }

    override fun clear() = storage.clear()

    companion object {
        /** File name inside `noBackupFilesDir`. */
        const val FILE_NAME = "credentials.bin"
    }
}

/** The plain content of the credentials file: a small JSON object, version 1. */
internal object CredentialsCodec {
    private const val VERSION = 1

    fun encode(credentials: Credentials): ByteArray =
        buildJsonObject {
            put("v", VERSION)
            put("server", credentials.server)
            put("loginName", credentials.loginName)
            put("appPassword", credentials.appPassword)
        }.toString().toByteArray(Charsets.UTF_8)

    /** The credentials, or null when the content is not a version 1 object with all three non-empty values. */
    fun decode(bytes: ByteArray): Credentials? {
        val json = JsonCodecs.parseObject(bytes) ?: return null
        if (JsonCodecs.int(json, "v") != VERSION) return null
        return fromJson(json)
    }

    /** The three non-empty values of [json] as credentials, or null. */
    fun fromJson(json: JsonObject): Credentials? {
        val server = JsonCodecs.string(json, "server")?.takeIf { it.isNotEmpty() } ?: return null
        val loginName = JsonCodecs.string(json, "loginName")?.takeIf { it.isNotEmpty() } ?: return null
        val appPassword = JsonCodecs.string(json, "appPassword")?.takeIf { it.isNotEmpty() } ?: return null
        return Credentials(server, loginName, appPassword)
    }
}

/** Reading helpers for the JSON of the encrypted files: wrong types and syntax errors give null, never an exception. */
internal object JsonCodecs {
    fun parseObject(bytes: ByteArray): JsonObject? = try {
        kotlinx.serialization.json.Json.parseToJsonElement(String(bytes, Charsets.UTF_8)) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    }

    fun string(json: JsonObject, key: String): String? =
        (json[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun int(json: JsonObject, key: String): Int? =
        (json[key] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()

    fun boolean(json: JsonObject, key: String): Boolean? =
        (json[key] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()
}
