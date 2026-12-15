package de.lulurobb.nckalender.remote

import de.lulurobb.nckalender.remote.avatar.AvatarApi
import de.lulurobb.nckalender.remote.avatar.AvatarClient
import de.lulurobb.nckalender.remote.dav.DavClient
import de.lulurobb.nckalender.remote.dav.OkHttpDavClient
import de.lulurobb.nckalender.remote.dav.ContactSearch
import de.lulurobb.nckalender.remote.dav.ContactSearchClient
import de.lulurobb.nckalender.remote.github.GitHubHostPolicy
import de.lulurobb.nckalender.remote.github.GitHubDownloadApi
import de.lulurobb.nckalender.remote.github.GitHubReleasesApi
import de.lulurobb.nckalender.remote.github.OkHttpGitHubDownloadApi
import de.lulurobb.nckalender.remote.github.OkHttpGitHubReleasesApi
import de.lulurobb.nckalender.remote.http.HostPolicy
import de.lulurobb.nckalender.remote.http.HttpTimeouts
import de.lulurobb.nckalender.remote.http.OkHttpFactory
import de.lulurobb.nckalender.remote.http.RemoteCredentials
import de.lulurobb.nckalender.remote.http.UserAgent
import de.lulurobb.nckalender.remote.login.AppPasswordApi
import de.lulurobb.nckalender.remote.login.AppPasswordClient
import de.lulurobb.nckalender.remote.login.LoginFlowApi
import de.lulurobb.nckalender.remote.login.LoginFlowClient
import de.lulurobb.nckalender.remote.login.StatusApi
import de.lulurobb.nckalender.remote.login.StatusClient
import de.lulurobb.nckalender.remote.ocs.ServerThemingApi
import de.lulurobb.nckalender.remote.ocs.ServerThemingClient
import de.lulurobb.nckalender.remote.login.WipeApi
import de.lulurobb.nckalender.remote.login.WipeClient
import de.lulurobb.nckalender.remote.xml.XmlParserFactory
import de.lulurobb.nckalender.remote.login.parseHttpsBase
import de.lulurobb.nckalender.remote.place.NominatimClient
import de.lulurobb.nckalender.remote.place.NominatimHostPolicy
import de.lulurobb.nckalender.remote.place.PlaceApi
import de.lulurobb.nckalender.remote.place.TileHostPolicy
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.time.Instant

/**
 * Entry point of the module for the HTTP clients that exist so far (architektur 7.1, 7.12, 3.2). :core and
 * :platform create one factory with the User-Agent and ask it for the clients; OkHttp types do not leave the module,
 * with one documented exception: [mapTileCallFactory], which the map library needs.
 *
 * All clients of one factory share a connection pool. The Nextcloud clients send Basic authentication to the account's
 * server only; the GitHub clients send none and may only talk to the hosts of [GitHubHostPolicy]. The OpenStreetMap clients (place search at
 * Nominatim, map tiles at OpenFreeMap, TE-03) send none either, may only talk to their one host each and identify the app
 * with the reduced User-Agent plus the project address. Certificates are
 * always checked with the platform's trust (SE-01), there is no switch to relax that.
 *
 * Time limits: [HttpTimeouts.INTERACTIVE] unless said otherwise.
 */
class RemoteApiFactory @JvmOverloads internal constructor(
    base: OkHttpClient,
    userAgent: String,
    private val githubApi: HttpUrl,
    private val githubHosts: HostPolicy,
    private val now: () -> Instant,
    private val nominatimApi: HttpUrl = NOMINATIM_API,
    private val nominatimHosts: HostPolicy = NominatimHostPolicy,
    private val tileHosts: HostPolicy = TileHostPolicy,
) {
    // @JvmOverloads keeps the five-argument constructor that the end-to-end tests of :core look up by reflection.
    /** @param userAgent from [de.lulurobb.nckalender.remote.http.UserAgent.build], sent with every request. */
    constructor(userAgent: String) : this(OkHttpClient(), userAgent, GITHUB_API, GitHubHostPolicy, Instant::now)

    init {
        require(UserAgent.isValid(userAgent)) { "User-Agent must be printable ASCII" }
    }

    private val http = OkHttpFactory(base, userAgent)

    /** `status.php` check of the entered address (follows https to https redirects, at most five). */
    fun statusApi(timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE): StatusApi = StatusClient(http.anonymous(timeouts))

    /** Login Flow v2 start and poll, anonymous. */
    fun loginFlowApi(timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE): LoginFlowApi =
        LoginFlowClient(http.anonymous(timeouts), now)

    /** Remote wipe check and report, anonymous (the app password is a form field). */
    fun wipeApi(timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE): WipeApi = WipeClient(http.anonymous(timeouts))

    /**
     * Revokes the app password of [credentials] on logout; default time limit 5 s for everything (architektur 7.11).
     *
     * @throws IllegalArgumentException when [baseUrl] is not an https address (the caller got it from `StatusApi`).
     */
    fun appPasswordApi(
        baseUrl: String,
        credentials: RemoteCredentials,
        timeouts: HttpTimeouts = HttpTimeouts.LOGOUT,
    ): AppPasswordApi {
        val base = requireNotNull(parseHttpsBase(baseUrl)) { "Base address must be https" }
        return AppPasswordClient(http.nextcloud(base, credentials, timeouts), base)
    }

    /**
     * CalDAV client for the account at [baseUrl] with Basic authentication for that server only (7.1). [xmlParsers] is the
     * platform parser on Android and kxml2 in tests. Default time limits: [HttpTimeouts.BACKGROUND]; pass
     * [HttpTimeouts.INTERACTIVE] for the setup discovery and manual actions.
     *
     * @throws IllegalArgumentException when [baseUrl] is not an https address.
     */
    fun davClient(
        baseUrl: String,
        credentials: RemoteCredentials,
        xmlParsers: XmlParserFactory,
        timeouts: HttpTimeouts = HttpTimeouts.BACKGROUND,
    ): DavClient {
        val base = requireNotNull(parseHttpsBase(baseUrl)) { "Base address must be https" }
        return OkHttpDavClient(http.nextcloud(base, credentials, timeouts), base, xmlParsers)
    }

    /**
     * The contact search of the attendee search (TN-01) for the account at [baseUrl], read only. Default time limits
     * [HttpTimeouts.INTERACTIVE] (the user waits for it).
     *
     * @throws IllegalArgumentException when [baseUrl] is not an https address.
     */
    fun contactSearch(
        baseUrl: String,
        credentials: RemoteCredentials,
        xmlParsers: XmlParserFactory,
        timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE,
    ): ContactSearch {
        val base = requireNotNull(parseHttpsBase(baseUrl)) { "Base address must be https" }
        return ContactSearchClient(http.nextcloud(base, credentials, timeouts), base, xmlParsers)
    }

    /**
     * Reads the theming color of the account's server (DA-01, architektur 9.5), read only, Basic authentication for that
     * server only. Default time limits [HttpTimeouts.THEMING] (runs after a sync, nobody waits for it, but a stalled server ends it
     * after 60 s).
     *
     * @throws IllegalArgumentException when [baseUrl] is not an https address.
     */
    fun serverThemingApi(
        baseUrl: String,
        credentials: RemoteCredentials,
        timeouts: HttpTimeouts = HttpTimeouts.THEMING,
    ): ServerThemingApi {
        val base = requireNotNull(parseHttpsBase(baseUrl)) { "Base address must be https" }
        return ServerThemingClient(http.nextcloud(base, credentials, timeouts), base)
    }

    /**
     * Reads the profile picture of the account at [baseUrl] (KO-12), read only, Basic authentication for that server only,
     * https only, no redirects. Default time limits [HttpTimeouts.THEMING] (background work, nobody waits).
     *
     * @throws IllegalArgumentException when [baseUrl] is not an https address.
     */
    fun avatarApi(
        baseUrl: String,
        credentials: RemoteCredentials,
        timeouts: HttpTimeouts = HttpTimeouts.THEMING,
    ): AvatarApi {
        val base = requireNotNull(parseHttpsBase(baseUrl)) { "Base address must be https" }
        return AvatarClient(http.nextcloud(base, credentials, timeouts), base)
    }

    /** Update check at GitHub; redirects only to the hosts of [GitHubHostPolicy]. */
    fun gitHubReleasesApi(timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE): GitHubReleasesApi =
        OkHttpGitHubReleasesApi(http.github(timeouts, githubHosts), githubApi, githubHosts, now)

    /** APK download from GitHub (UP-02, UP-05); same host policy as [gitHubReleasesApi], default limits [HttpTimeouts.DOWNLOAD]. */
    fun gitHubDownloadApi(timeouts: HttpTimeouts = HttpTimeouts.DOWNLOAD): GitHubDownloadApi =
        OkHttpGitHubDownloadApi(http.github(timeouts, githubHosts))

    /**
     * Place search and reverse lookup at Nominatim (TE-03); only `nominatim.openstreetmap.org`, https, no redirects, 2 MB
     * answer limit. The usage policy of the service (one request per second, no search while typing) is kept by the caller.
     */
    fun placeApi(timeouts: HttpTimeouts = HttpTimeouts.INTERACTIVE): PlaceApi =
        NominatimClient(http.osm(timeouts, nominatimHosts), nominatimApi)

    /**
     * HTTP client for the map library (TE-03), for tiles, style, fonts and sprites: https only, only `tiles.openfreemap.org`,
     * no redirects, no credentials, and the OpenStreetMap User-Agent replaces the one the library sets. Own dispatcher
     * with 20 parallel requests per host, because a map screen loads many small tiles; the connection pool is shared.
     *
     * This is the one documented exception to "OkHttp types do not leave :remote": MapLibre takes a `Call.Factory` and
     * nothing else, and every request it makes must pass the guards of this module (SE-01, SE-03).
     */
    fun mapTileCallFactory(): Call.Factory =
        http.osm(HttpTimeouts.INTERACTIVE, tileHosts).newBuilder()
            .dispatcher(Dispatcher().apply { maxRequestsPerHost = TILE_REQUESTS_PER_HOST })
            .build()

    private companion object {
        val GITHUB_API: HttpUrl = "https://api.github.com/".toHttpUrl()
        val NOMINATIM_API: HttpUrl = "https://nominatim.openstreetmap.org/".toHttpUrl()
        const val TILE_REQUESTS_PER_HOST = 20
    }
}
