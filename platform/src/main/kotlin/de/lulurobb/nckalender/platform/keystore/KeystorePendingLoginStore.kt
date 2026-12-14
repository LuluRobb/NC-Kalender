package de.lulurobb.nckalender.platform.keystore

import android.content.Context
import de.lulurobb.nckalender.core.account.PendingLogin
import de.lulurobb.nckalender.core.account.PendingLoginStore
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * [PendingLoginStore] for the running Login Flow v2 (7.2 step 4): base address, login URL, poll token and start time,
 * encrypted like the credentials but under the own key `nck_pending_login` in `noBackupFilesDir/pending_login.bin`, so
 * the browser login survives the end of the app process. The poll token lets its holder fetch the app password, so
 * neither it nor the login URL is ever stored unencrypted or logged (SE-02).
 *
 * The record may also hold the approved but not yet verified candidate credentials (7.2 step 7); they are encrypted
 * in the same single durable write. Failure behaviour as for [KeystoreCredentialStore]: null only for "gone",
 * [de.lulurobb.nckalender.core.account.CredentialsUnavailableException] for a transient failure.
 */
class KeystorePendingLoginStore internal constructor(
    private val storage: EncryptedFile,
) : PendingLoginStore {

    /** The store of the single-account version: `pending_login.bin` in `noBackupFilesDir`, key `nck_pending_login`. Only the one-time cleanup of the old data (KO-11) still uses it; the slots use the constructor with names. */
    constructor(context: Context) : this(context, FILE_NAME, KeySpecs.PENDING_LOGIN_ALIAS)

    /** A store with other file and key names: the store of an account slot (`SlotPorts`, 16.2) and device tests. */
    internal constructor(context: Context, fileName: String, keyAlias: String) : this(
        EncryptedFile(
            file = File(context.noBackupFilesDir, fileName),
            vault = AndroidKeyVault(keyAlias),
            purpose = "pending-login",
        ),
    )

    override fun load(): PendingLogin? {
        val plain = storage.load() ?: return null
        try {
            return PendingLoginCodec.decode(plain)
        } finally {
            plain.fill(0)
        }
    }

    override fun save(login: PendingLogin) {
        val plain = PendingLoginCodec.encode(login)
        try {
            storage.save(plain)
        } finally {
            plain.fill(0)
        }
    }

    override fun clear() = storage.clear()

    companion object {
        /** File name inside `noBackupFilesDir`. */
        const val FILE_NAME = "pending_login.bin"
    }
}

/**
 * The plain content of the pending login file: a small JSON object. Version 1 had no candidate; version 2 adds
 * `candidate` (null or `{server, loginName, appPassword}`). Version 1 files are still read.
 */
internal object PendingLoginCodec {
    private const val VERSION = 2

    fun encode(login: PendingLogin): ByteArray =
        buildJsonObject {
            put("v", VERSION)
            put("baseUrl", login.baseUrl)
            put("loginUrl", login.loginUrl)
            put("pollToken", login.pollToken)
            put("startedAt", login.startedAt.toString())
            put("serverVersion", login.serverVersion?.let { JsonPrimitive(it) } ?: JsonNull)
            put("relogin", login.relogin)
            val candidate = login.candidate
            put(
                "candidate",
                if (candidate == null) {
                    JsonNull
                } else {
                    buildJsonObject {
                        put("server", candidate.server)
                        put("loginName", candidate.loginName)
                        put("appPassword", candidate.appPassword)
                    }
                },
            )
        }.toString().toByteArray(Charsets.UTF_8)

    /** The pending login, or null when the content is not a complete version 1 or 2 object (a damaged candidate included). */
    fun decode(bytes: ByteArray): PendingLogin? {
        val json = JsonCodecs.parseObject(bytes) ?: return null
        val version = JsonCodecs.int(json, "v")
        if (version != 1 && version != 2) return null
        val baseUrl = JsonCodecs.string(json, "baseUrl")?.takeIf { it.isNotEmpty() } ?: return null
        val loginUrl = JsonCodecs.string(json, "loginUrl")?.takeIf { it.isNotEmpty() } ?: return null
        val pollToken = JsonCodecs.string(json, "pollToken")?.takeIf { it.isNotEmpty() } ?: return null
        val startedAt = try {
            Instant.parse(JsonCodecs.string(json, "startedAt") ?: return null)
        } catch (_: DateTimeParseException) {
            return null
        }
        val relogin = JsonCodecs.boolean(json, "relogin") ?: return null
        val candidate = when (val element = json["candidate"]) {
            null, JsonNull -> null
            is JsonObject -> CredentialsCodec.fromJson(element) ?: return null
            else -> return null
        }
        if (version == 1 && candidate != null) return null
        return PendingLogin(baseUrl, loginUrl, pollToken, startedAt, JsonCodecs.string(json, "serverVersion"), relogin, candidate)
    }
}
