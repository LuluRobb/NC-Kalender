package de.lulurobb.nckalender.core.avatar

import de.lulurobb.nckalender.core.account.AccountKey
import de.lulurobb.nckalender.core.account.AccountRegistryStore
import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.core.account.RegisteredAccount
import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.avatar.AvatarAnswer
import de.lulurobb.nckalender.remote.avatar.AvatarApi
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Creates the client that reads profile pictures from one server (KO-12). */
fun interface AvatarApiFactory {
    /** @throws IllegalArgumentException when [base] is not an https address. */
    fun create(base: String, credentials: Credentials): AvatarApi
}

/** The production [AvatarApiFactory] over the `:remote` factory; nobody waits for the call, but it ends after 60 s at the latest. */
class RemoteAvatarApiFactory(private val factory: RemoteApiFactory) : AvatarApiFactory {
    override fun create(base: String, credentials: Credentials): AvatarApi =
        factory.avatarApi(base, RemoteCredentials(credentials.loginName, credentials.appPassword), HttpTimeouts.THEMING)
}

/**
 * What the store remembers about the picture of one account slot (KO-12): the ETag exactly as the server sent it (quotes and
 * `W/` kept), or null, and whether the server picture is a custom one ([custom] false = generated initials, no image stored).
 * [toString] hides the ETag (SE-02).
 */
class AvatarMeta(val etag: String?, val custom: Boolean) {
    override fun equals(other: Any?): Boolean = other is AvatarMeta && etag == other.etag && custom == other.custom

    override fun hashCode(): Int = (etag?.hashCode() ?: 0) * 31 + custom.hashCode()

    override fun toString(): String = "AvatarMeta(custom=$custom)"
}

/**
 * Port for the cached profile pictures, one place per account slot (KO-12). `:platform` implements it with the files of the
 * slot (picture and metadata, written atomically), so the cache is gone with the account (logout, remote wipe).
 */
interface AvatarStore {
    /** What is stored for [key], or null when nothing is (never answered, entry gone, unreadable). Never asks the server. */
    fun meta(key: AccountKey): AvatarMeta?

    /** True when the picture file of the slot [key] exists. Never asks the server. A custom picture whose file is gone is not current. */
    fun hasImage(key: AccountKey): Boolean

    /**
     * Stores the server answer for the slot [key]:
     * - [AvatarAnswer.Image] stores the picture and its metadata (the implementation normalizes the image; an image it cannot
     *   decode is not stored and the call returns false),
     * - [AvatarAnswer.Generated] and [AvatarAnswer.NotFound] store metadata only and delete a picture that was stored before
     *   (the UI then shows the own initials),
     * - [AvatarAnswer.NotModified] only touches the stored data (the stored picture stays, the answer counts as current); it
     *   cannot repair a missing picture file, so it is not stored (false) when the metadata says custom but the file is gone.
     *
     * Returns true only when the account of [key] has an entry that is ready (no teardown) and the answer was stored; it
     * returns false and leaves nothing behind otherwise. Throws when the write fails; the stored data stays as it was then.
     */
    suspend fun write(key: AccountKey, answer: AvatarAnswer): Boolean
}

/** Runs a block while no account operation (switch, logout, teardown) of one slot runs. */
interface AccountLock {
    /** Runs [block] holding the lock of [key] and returns its result, or returns null without running it when the lock is busy. */
    suspend fun <T> withAccountLock(key: AccountKey, block: suspend () -> T): T?
}

/** What [AccountAvatarService.refreshBound] did with the cached picture. */
enum class AvatarRefresh {
    /** The server answered and its answer is stored now (a picture, "generated", "not modified" or "none"). */
    STORED,

    /** The cache stays as it was: no usable account or credentials, offline, an error answer, or the answer could not be stored. */
    KEPT,

    /** Nothing was asked: the last answer of this account was stored less than one hour ago in this process. */
    FRESH,
}

/**
 * Keeps the cached profile pictures up to date (KO-12, architektur 16.16). The wiring calls [refreshBound] when the account
 * appears, after every completed sync run with SUCCESS or PARTIAL and when the account list opens, and [backfillInactive]
 * when the account appears and when the account list opens; the sync engine knows nothing about it.
 *
 * **Bound account ([refreshBound]).** The account of the registry entry of [boundKey] is asked for its picture with a
 * conditional request (the stored ETag, but only when [AvatarStore.meta] knows the slot and, for a custom picture, the picture
 * file still exists, so a missing picture is never answered with 304).
 * - The credentials come from [auth] (`credentialsForRun`). Without usable credentials (no account, AUTH_INVALID, a store that
 *   cannot be read right now) nothing is asked and the cache stays. An entry that is missing, in teardown or marked
 *   `authInvalid` is not asked either. Credentials of another server than the one of the entry are not used (7.12).
 * - A rejected login (401) is NOT handled here: the next sync run finds it and the account code reacts (KO-04, 7.2).
 * - Throttling: after an answer was stored (picture, "generated", 304 or 404), further calls within [MIN_INTERVAL_MILLIS] ask
 *   nothing ([AvatarRefresh.FRESH]) for the same server and user. A failure never starts the interval, and neither does an
 *   answer that [AvatarStore.write] did not store (returns false). The time is kept in memory only: each process start asks
 *   once, with the stored ETag, which costs a 304 at best.
 * - A picture that was answered but cannot be stored (not decodable: write returns false while the entry is still ready) is
 *   remembered in memory with its ETag and throttled like a normal answer: no new request for [MIN_INTERVAL_MILLIS] (the
 *   result is [AvatarRefresh.KEPT]), so the same bytes are not downloaded on every trigger. After that the remembered ETag is
 *   sent as If-None-Match as long as the store knows nothing about the slot.
 *
 * **Other accounts ([backfillInactive], decision D-A2).** An inactive account is never refreshed; it only gets its picture
 * once when the store knows nothing about it ([AvatarStore.meta] null), using the credentials of its own slot ([credentialsOf]).
 * Accounts are handled one after the other. The credentials are read and the request runs WITHOUT [accountLock] (a request may
 * take 38 s, and the lock excludes switch, add and logout of every account); only the final [AvatarStore.write] runs under the
 * lock, taken with try-lock (a busy slot is skipped and the next trigger tries again; the service checks the registry entry
 * once more under the lock, and the store checks it on its own). Failures of any kind, including 401, are ignored silently: no
 * flag is changed and nothing is wiped (KO-09). Each failed request and each answer the store did not take is remembered in
 * memory per slot, and the slot is not asked again for [MIN_INTERVAL_MILLIS] (back-off), so an unreachable server is not tried
 * on every open of the sheet or the account list. Credentials of another server than the one of the entry are not used (7.12).
 *
 * Calls of both functions are serialised; a call that comes while another one runs waits, then checks its rules and asks if
 * it is due. Cancellation passes through. Nothing else is thrown, nothing is logged (SE-02: no user id, address, ETag or
 * picture is ever written anywhere).
 *
 * @param boundKey the slot this process is bound to.
 * @param credentialsOf the stored credentials of any slot (null or throwing = not usable, the slot is skipped).
 * @param clock a monotonic clock in milliseconds (the wiring uses `SystemClock.elapsedRealtime`).
 */
class AccountAvatarService(
    private val boundKey: AccountKey,
    private val registry: AccountRegistryStore,
    private val auth: AuthRejectionHandler,
    private val apis: AvatarApiFactory,
    private val store: AvatarStore,
    private val credentialsOf: suspend (AccountKey) -> Credentials?,
    private val accountLock: AccountLock,
    private val clock: () -> Long,
) {
    private class Stored(val server: String, val userId: String, val at: Long)

    /** A failure or an unstorable answer of one slot: the back-off runs from [at]; [etag] is the ETag of an unstorable picture. */
    private class Backoff(val server: String, val userId: String, val etag: String?, val at: Long)

    private val running = Mutex()

    /** The back-off per slot (failed backfill requests, unstorable pictures); only read and written under [running]. */
    private val backoff = mutableMapOf<AccountKey, Backoff>()

    /** The last answer of the bound account that was stored in this process; only read and written under [running]. */
    private var lastStored: Stored? = null

    /** Asks the server for the picture of the bound account and updates the cache. See the class comment for the rules. */
    suspend fun refreshBound(): AvatarRefresh =
        running.withLock {
            try {
                val entry = readyEntry(boundKey)?.takeIf { !it.authInvalid } ?: return@withLock AvatarRefresh.KEPT
                if (isFresh(entry)) return@withLock AvatarRefresh.FRESH
                if (inBackoff(boundKey, entry)) return@withLock AvatarRefresh.KEPT
                val credentials = auth.credentialsForRun() ?: return@withLock AvatarRefresh.KEPT
                // The app password goes only to the server it belongs to (7.12).
                if (credentials.server != entry.server) return@withLock AvatarRefresh.KEPT
                val etag = conditionalEtag(boundKey, entry)
                val answer = when (val result = apis.create(entry.server, credentials).avatar(entry.userId, etag)) {
                    is DavResult.Ok -> result.value
                    is DavResult.Failed -> return@withLock AvatarRefresh.KEPT
                }
                if (!store.write(boundKey, answer)) {
                    rememberNotStored(boundKey, entry, answer, etag)
                    return@withLock AvatarRefresh.KEPT
                }
                backoff.remove(boundKey)
                lastStored = Stored(entry.server, entry.userId, clock())
                AvatarRefresh.STORED
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Credentials not readable right now, a refused address or a cache that cannot be written: the cache stays.
                AvatarRefresh.KEPT
            }
        }

    /**
     * Fetches the missing pictures of the other ready accounts once (decision D-A2). Returns how many pictures were stored.
     * See the class comment for the rules.
     */
    suspend fun backfillInactive(): Int =
        running.withLock {
            var stored = 0
            val keys = registry.state.value?.accounts.orEmpty().filter { it.ready && it.key != boundKey }.map { it.key }.sorted()
            for (key in keys) {
                try {
                    if (backfillOne(key)) stored++
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Nothing changes for this account; the next trigger tries again.
                }
            }
            stored
        }

    /** The entry of [key] when it is ready, not marked `authInvalid`, has no stored picture data yet and is not in back-off. */
    private fun backfillCandidate(key: AccountKey): RegisteredAccount? {
        val entry = readyEntry(key)?.takeIf { !it.authInvalid } ?: return null
        if (store.meta(key) != null || inBackoff(key, entry)) return null
        return entry
    }

    /**
     * True when the picture of [key] was fetched and stored. The credentials and the request run outside every lock; only the
     * final write takes the lock of the slot.
     */
    private suspend fun backfillOne(key: AccountKey): Boolean {
        val entry = backfillCandidate(key) ?: return false
        val credentials = credentialsOf(key) ?: return false
        // The app password goes only to the server it belongs to (7.12).
        if (credentials.server != entry.server) return false
        val etag = conditionalEtag(key, entry)
        val answer = try {
            when (val result = apis.create(entry.server, credentials).avatar(entry.userId, etag)) {
                is DavResult.Ok -> result.value
                is DavResult.Failed -> {
                    remember(key, entry, null)
                    return false
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            remember(key, entry, null)
            throw e
        }
        val done = accountLock.withAccountLock(key) {
            // Slot operations (logout, teardown, a new login) may have run during the request: check again under the lock.
            val now = backfillCandidate(key)
            if (now == null || now.server != entry.server || now.userId != entry.userId) {
                false
            } else if (store.write(key, answer)) {
                backoff.remove(key)
                true
            } else {
                rememberNotStored(key, entry, answer, etag)
                false
            }
        }
        return done == true
    }

    /** The ETag to send: the stored one when it is current, else the one of a remembered unstorable picture (only without stored data). */
    private fun conditionalEtag(key: AccountKey, entry: RegisteredAccount): String? {
        val meta = store.meta(key)
        if (meta != null) return meta.etag.takeIf { !meta.custom || store.hasImage(key) }
        return backoff[key]?.takeIf { it.server == entry.server && it.userId == entry.userId }?.etag
    }

    private fun remember(key: AccountKey, entry: RegisteredAccount, etag: String?) {
        backoff[key] = Backoff(entry.server, entry.userId, etag, clock())
    }

    /** Remembers an answer the store did not take, unless the entry is gone or in teardown meanwhile (then nothing is to be kept). */
    private fun rememberNotStored(key: AccountKey, entry: RegisteredAccount, answer: AvatarAnswer, sent: String?) {
        val now = readyEntry(key)
        if (now == null || now.server != entry.server || now.userId != entry.userId) return
        val etag = when (answer) {
            is AvatarAnswer.Image -> answer.etag
            AvatarAnswer.NotModified -> sent
            else -> null
        }
        remember(key, entry, etag)
    }

    private fun inBackoff(key: AccountKey, entry: RegisteredAccount): Boolean {
        val last = backoff[key] ?: return false
        val age = clock() - last.at
        return last.server == entry.server && last.userId == entry.userId && age in 0 until MIN_INTERVAL_MILLIS
    }

    private fun readyEntry(key: AccountKey): RegisteredAccount? =
        registry.state.value?.accounts?.firstOrNull { it.key == key }?.takeIf { it.ready }

    private fun isFresh(entry: RegisteredAccount): Boolean {
        val last = lastStored ?: return false
        val age = clock() - last.at
        return last.server == entry.server && last.userId == entry.userId && age in 0 until MIN_INTERVAL_MILLIS
    }

    companion object {
        /** No second request for the bound account within this time after a stored answer: 1 hour. */
        const val MIN_INTERVAL_MILLIS: Long = 60L * 60 * 1000
    }
}
