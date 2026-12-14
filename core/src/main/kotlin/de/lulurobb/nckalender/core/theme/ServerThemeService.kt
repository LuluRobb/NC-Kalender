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

/** The production [ServerThemingApiFactory] over the `:remote` factory; background time limits, nobody waits for the call. */
class RemoteServerThemingApiFactory(private val factory: RemoteApiFactory) : ServerThemingApiFactory {
    override fun create(credentials: Credentials): ServerThemingApi =
        factory.serverThemingApi(
            credentials.server,
            RemoteCredentials(credentials.loginName, credentials.appPassword),
            HttpTimeouts.BACKGROUND,
        )
}

/** What [ServerThemeService.refresh] did with the cached color. */
enum class ServerThemeRefresh {
    /** The server answered and its answer is stored now (a color, or none when the server has no usable one). */
    STORED,

    /** The cached color stays as it was: no credentials, offline, an error answer, or the cache could not be written. */
    KEPT,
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
 *
 * Calls are serialised; a call that comes while another one runs waits and then asks again, so the last answer wins.
 */
class ServerThemeService(
    private val auth: AuthRejectionHandler,
    private val apis: ServerThemingApiFactory,
    private val store: ServerThemeStore,
) {
    private val running = Mutex()

    /** The cached color as the UI observes it; null = none (DA-01: then the standard blue). */
    val color: StateFlow<Int?> get() = store.color

    /** Asks the server for its theming color and updates the cache. See the class comment for the rules. */
    suspend fun refresh(): ServerThemeRefresh =
        running.withLock {
            try {
                val credentials = auth.credentialsForRun() ?: return@withLock ServerThemeRefresh.KEPT
                when (val answer = apis.create(credentials).theming()) {
                    is DavResult.Ok -> {
                        // No theming block and no valid color both mean "no usable color" (D2).
                        val color = answer.value?.color
                        if (color != store.color.value) store.write(color)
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
}
