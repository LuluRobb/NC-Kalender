package de.lulurobb.nckalender.core.theme

import de.lulurobb.nckalender.core.account.AuthRejectionHandler
import de.lulurobb.nckalender.core.account.Credentials
import de.lulurobb.nckalender.remote.RemoteApiFactory
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.ocs.ServerThemingApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Creates the client that reads the theming color of one server (DA-01). */
fun interface ServerThemingApiFactory {
    /** @throws IllegalArgumentException when [credentials] do not belong to an https address. */
    fun create(credentials: Credentials): ServerThemingApi
}

/** The production [ServerThemingApiFactory] over the `:remote` factory; nobody waits for the call, but it ends after 60 s at the latest. */
class RemoteServerThemingApiFactory(private val factory: RemoteApiFactory) : ServerThemingApiFactory {
    override fun create(credentials: Credentials): ServerThemingApi =
        factory.serverThemingApi(
            credentials.server,
            RemoteCredentials(credentials.loginName, credentials.appPassword),
            HttpTimeouts.THEMING,
        )
}

/** What [ServerThemeService.refresh] did with the cached color. */
enum class ServerThemeRefresh {
    /** The server answered and its answer is stored now (a color, or none when the server has no usable one). */
    STORED,

    /** The cached color stays as it was: no credentials, offline, an error answer, or the cache could not be written. */
    KEPT,

    /** Nothing was asked: the last answer of this server was stored less than 10 minutes ago in this process. */
    FRESH,
}

/**
 * Keeps the cached accent color of the server up to date (DA-01, DA-07, architektur 9.5, 7.5 step "Themenfarbe"). The wiring
 * calls [refresh] after every completed sync run with SUCCESS or PARTIAL and when the account appears (setup, re-login);
 * the sync engine knows nothing about it.
 *
 * - The credentials come from [auth] (`credentialsForRun`). Without usable credentials (no account, AUTH_INVALID, a store that
 *   cannot be read right now) nothing is asked and the cache stays.
 * - The call reads only the primary color (`ServerThemingApi`): `Ok(ServerTheming(c))` stores [c], which is null when the server
 *   sent an invalid color; `Ok(null)` (no theming block) stores null, so a server that dropped its theming falls back to the
 *   standard blue (decision D2); every failure keeps the cache, so the color survives offline and short server outages.
 * - A rejected login (401) is NOT handled here: the next sync run finds it and the account code reacts (KO-04, 7.2).
 * - Cancellation passes through. Nothing else is thrown, nothing is logged (SE-02: no theming text is ever read or kept).
 * - Throttling: after an answer was stored (a color, or "none" from a valid answer), further calls within [MIN_INTERVAL_MILLIS]
 *   ask nothing ([ServerThemeRefresh.FRESH]) as long as the server is the same. A valid "none" counts like a color, so a server
 *   without theming is not asked at every sync run. A failure never starts the interval, so an offline start asks again at the
 *   next trigger. The time is kept in memory only: each process start asks once. This also makes the two triggers of the wiring
 *   (account appears, first sync run) cost one request, not two.
 * - [ServerThemeRefresh.STORED] is returned only when the store confirmed the write ([ServerThemeStore.write] true); an account
 *   without a place for the color (no registry entry yet, teardown) gives KEPT and starts no interval.
 *
 * Calls are serialised; a call that comes while another one runs waits, then checks the throttle and asks if it is due.
 *
 * @param clock a monotonic clock in milliseconds (the wiring uses `SystemClock.elapsedRealtime`).
 */
class ServerThemeService(
    private val auth: AuthRejectionHandler,
    private val apis: ServerThemingApiFactory,
    private val store: ServerThemeStore,
    private val clock: () -> Long,
) {
    private class Stored(val server: String, val at: Long)

    private val running = Mutex()

    /** The last answer that was stored in this process; only read and written under [running]. */
    private var lastStored: Stored? = null

    /** The cached color as the UI observes it; null = none (DA-01: then the standard blue). */
    val color: StateFlow<Int?> get() = store.color

    /** Asks the server for its theming color and updates the cache. See the class comment for the rules. */
    suspend fun refresh(): ServerThemeRefresh =
        running.withLock {
            try {
                val credentials = auth.credentialsForRun() ?: return@withLock ServerThemeRefresh.KEPT
                if (isFresh(credentials)) return@withLock ServerThemeRefresh.FRESH
                when (val answer = apis.create(credentials).theming()) {
                    is DavResult.Ok -> {
                        // No theming block and no valid color both mean "no usable color" (D2). The store skips a write that
                        // changes nothing; the cached color is not compared here, because it reads null also for an account
                        // that has no place for the color yet.
                        val color = answer.value?.color
                        if (!store.write(color)) return@withLock ServerThemeRefresh.KEPT
                        lastStored = Stored(credentials.server, clock())
                        ServerThemeRefresh.STORED
                    }
                    is DavResult.Failed -> ServerThemeRefresh.KEPT
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Credentials not readable right now, a refused address or a cache that cannot be written: the cache stays.
                ServerThemeRefresh.KEPT
            }
        }

    private fun isFresh(credentials: Credentials): Boolean {
        val last = lastStored ?: return false
        val age = clock() - last.at
        return last.server == credentials.server && age in 0 until MIN_INTERVAL_MILLIS
    }

    companion object {
        /** No second request to the server within this time after a stored answer: 10 minutes. */
        const val MIN_INTERVAL_MILLIS: Long = 10L * 60 * 1000
    }
}
