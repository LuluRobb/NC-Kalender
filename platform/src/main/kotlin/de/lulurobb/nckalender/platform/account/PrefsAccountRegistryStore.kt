package de.lulurobb.nckalender.platform.account

import android.content.Context
import de.lulurobb.nckalender.core.account.AccountRegistryState
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.core.account.TeardownKind
import de.lulurobb.nckalender.platform.settings.KeyValueStore
import de.lulurobb.nckalender.platform.settings.SharedPreferencesValues
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/**
 * [AccountRegistryStore] on the private preferences file `nck_accounts` (KO-01, architektur 16.3): the whole registry is ONE
 * JSON string under the key `registry`, with its own `version` field, replaced in one `commit()` (through [KeyValueStore.write]).
 * One value means that a crash can never leave a half written registry: the old or the new one is there.
 *
 * The JSON (only the `JsonElement` API of kotlinx.serialization, no compiler plugin): `version`, `activeKey`, `returnToKey`,
 * `nextKey` and `accounts[]` with `key`, `server`, `loginName`, `userId`, `displayName`, `authInvalid`, `lastActiveAt` (epoch
 * milliseconds), `teardown` (null, `LOGOUT` or `REMOTE_WIPE`) and `serverColor` (nullable ARGB int, prepared for the accent
 * feature; an older entry without the field reads as null).
 *
 * **Damaged value.** A value that is not valid JSON, has the wrong shape or an older (not supported) version, or lists a key
 * twice, reads as "no registry" (state null), exactly like a missing one (16.12): the start-up then runs the one-time cleanup
 * and [initialise] replaces the damaged value. A `nextKey` that is not above every key is repaired upward on reading (never
 * reuse a key).
 *
 * **Newer version.** A value with a `version` ABOVE [RegistryJson.VERSION] was written by a newer app (downgrade, sideloaded older
 * build). It must not be taken for a missing or damaged one, because the cleanup would delete the data of every account: [state]
 * is null, [isNewerVersion] is true and [update] and [initialise] refuse with [UnsupportedRegistryVersionException]. The value
 * on the disk is never touched.
 *
 * **Writes.** [update] and [initialise] are serialized. The state flow changes only after the write succeeded; when the write
 * throws, the state is exactly as it was. The write and the publishing of the state run in a section that the cancellation of
 * the caller cannot interrupt, so the flow never lags behind the disk. A transform that returns the current state writes
 * nothing. The time of the last use is kept in milliseconds, the state published is the one that a restart would read back.
 *
 * @param writeDispatcher where the blocking `commit()` runs.
 */
internal class PrefsAccountRegistryStore(
    private val values: KeyValueStore,
    private val writeDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AccountRegistryStore {

    /** The registry of the app in the preferences file [fileName]. */
    constructor(context: Context, fileName: String = FILE_NAME) : this(
        SharedPreferencesValues(context.getSharedPreferences(fileName, Context.MODE_PRIVATE)),
    )

    private val stored = values.snapshot()[KEY_REGISTRY] as? String
    private val current = MutableStateFlow(RegistryJson.decode(stored))
    private val writeLock = Mutex()

    /**
     * True when the stored registry was written by a NEWER version of the app. It reads as no registry ([state] is null), but it is
     * not missing and not damaged: nothing may replace it. [update] and [initialise] throw [UnsupportedRegistryVersionException]
     * and the start-up ends in `StartupState.UnsupportedRegistry` without deleting or writing anything.
     */
    val isNewerVersion: Boolean = RegistryJson.isNewerVersion(stored)

    override val state: StateFlow<AccountRegistryState?> = current.asStateFlow()

    override suspend fun update(transform: (AccountRegistryState) -> AccountRegistryState) {
        writeLock.withLock {
            if (isNewerVersion) throw UnsupportedRegistryVersionException()
            val before = checkNotNull(current.value) { "No account registry exists" }
            val after = RegistryJson.normalised(transform(before))
            if (after == before) return
            persist(after)
        }
    }

    override suspend fun initialise(state: AccountRegistryState) {
        writeLock.withLock {
            if (isNewerVersion) throw UnsupportedRegistryVersionException()
            if (current.value != null) return
            persist(RegistryJson.normalised(state))
        }
    }

    /**
     * Writes [state] and publishes it. Both happen inside one section that the caller's cancellation cannot interrupt: a cancelled
     * caller would otherwise leave the disk ahead of the state flow (the flow is what the rest of the process reads). When the
     * write throws, the state stays as it was.
     */
    private suspend fun persist(state: AccountRegistryState) {
        val text = RegistryJson.encode(state)
        withContext(NonCancellable + writeDispatcher) {
            values.write(mapOf(KEY_REGISTRY to text))
            current.value = state
        }
    }

    companion object {
        /** The preferences file of the registry. */
        const val FILE_NAME = "nck_accounts"

        /** The key of the one JSON value. */
        const val KEY_REGISTRY = "registry"
    }
}

/**
 * The registry on the device was written by a newer version of the app (see [PrefsAccountRegistryStore.isNewerVersion]): this
 * version must not read, replace or delete it. The text carries no content (SE-02).
 */
internal class UnsupportedRegistryVersionException : IllegalStateException("The account registry was written by a newer version of the app")

/** The JSON form of the registry (see [PrefsAccountRegistryStore]); pure, runs on the JVM. */
internal object RegistryJson {
    /** The version written now. A registry of an older version reads as damaged, one of a higher version is refused ([isNewerVersion]). */
    const val VERSION = 1

    /** True when [text] is a JSON object whose `version` is a whole number above [VERSION] (written by a newer app). */
    fun isNewerVersion(text: String?): Boolean {
        if (text == null) return false
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: return false
        return (int(root["version"]) ?: return false) > VERSION
    }

    /** [state] as stored: times cut to milliseconds, so a state that was written equals the state that is read back. */
    fun normalised(state: AccountRegistryState): AccountRegistryState =
        state.copy(accounts = state.accounts.map { it.copy(lastActiveAt = Instant.ofEpochMilli(it.lastActiveAt.toEpochMilli())) })

    fun encode(state: AccountRegistryState): String =
        buildJsonObject {
            put("version", VERSION)
            put("activeKey", state.activeKey?.let { JsonPrimitive(it) } ?: JsonNull)
            put("returnToKey", state.returnToKey?.let { JsonPrimitive(it) } ?: JsonNull)
            put("nextKey", state.nextKey)
            put("accounts", JsonArray(state.accounts.map { account(it) }))
        }.toString()

    private fun account(a: RegisteredAccount): JsonObject =
        buildJsonObject {
            put("key", a.key)
            put("server", a.server)
            put("loginName", a.loginName)
            put("userId", a.userId)
            put("displayName", a.displayName?.let { JsonPrimitive(it) } ?: JsonNull)
            put("authInvalid", a.authInvalid)
            put("lastActiveAt", a.lastActiveAt.toEpochMilli())
            put("teardown", a.teardown?.let { JsonPrimitive(it.name) } ?: JsonNull)
            put("serverColor", a.serverColor?.let { JsonPrimitive(it) } ?: JsonNull)
        }

    /** The registry in [text], or null when there is none or it is damaged (see [PrefsAccountRegistryStore]). */
    fun decode(text: String?): AccountRegistryState? {
        if (text == null) return null
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        if (int(root["version"]) != VERSION) return null
        val activeKey = optionalKey(root, "activeKey") ?: return null
        val returnToKey = optionalKey(root, "returnToKey") ?: return null
        val nextKey = int(root["nextKey"])?.takeIf { it >= 1 } ?: return null
        val array = root["accounts"] as? JsonArray ?: return null
        val accounts = array.map { decodeAccount(it) ?: return null }
        if (accounts.map { it.key }.toSet().size != accounts.size) return null
        val highest = maxOf(accounts.maxOfOrNull { it.key } ?: 0, activeKey.value ?: 0, returnToKey.value ?: 0)
        return AccountRegistryState(
            accounts = accounts,
            activeKey = activeKey.value,
            returnToKey = returnToKey.value,
            // Never reuse a key: a value that is too low is raised above every key in sight.
            nextKey = maxOf(nextKey, highest + 1),
        )
    }

    private fun decodeAccount(element: JsonElement): RegisteredAccount? {
        val json = element as? JsonObject ?: return null
        val key = int(json["key"])?.takeIf { it >= 1 } ?: return null
        val server = string(json["server"]) ?: return null
        val loginName = string(json["loginName"]) ?: return null
        val userId = string(json["userId"]) ?: return null
        val displayName = when (val value = json["displayName"]) {
            null, JsonNull -> null
            else -> string(value) ?: return null
        }
        val authInvalid = (json["authInvalid"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull() ?: return null
        val lastActiveAt = (json["lastActiveAt"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toLongOrNull() ?: return null
        val teardown = when (val value = json["teardown"]) {
            null, JsonNull -> null
            else -> TeardownKind.entries.firstOrNull { it.name == string(value) } ?: return null
        }
        val serverColor = when (val value = json["serverColor"]) {
            null, JsonNull -> null
            else -> int(value) ?: return null
        }
        return RegisteredAccount(key, server, loginName, userId, displayName, authInvalid, Instant.ofEpochMilli(lastActiveAt), teardown, serverColor)
    }

    /** A holder that tells "absent or null" (value null) from "present but not a valid key" (the holder itself is null). */
    private class Optional(val value: Int?)

    private fun optionalKey(json: JsonObject, name: String): Optional? =
        when (val element = json[name]) {
            null, JsonNull -> Optional(null)
            else -> int(element)?.takeIf { it >= 1 }?.let { Optional(it) }
        }

    private fun int(element: JsonElement?): Int? = (element as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()

    private fun string(element: JsonElement?): String? = (element as? JsonPrimitive)?.takeIf { it.isString }?.content
}
