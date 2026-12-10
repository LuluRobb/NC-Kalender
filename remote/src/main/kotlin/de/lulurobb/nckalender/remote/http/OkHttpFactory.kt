package de.lulurobb.nckalender.remote.http

import okhttp3.ConnectionSpec
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/**
 * Builds the OkHttp clients of this module from one base, so that they share one connection pool and one
 * dispatcher (architektur 7.1, 7.12).
 *
 * All clients: no automatic redirects (see [perform]), https only (guard interceptor and connection specs: the modern TLS
 * spec only, which excludes TLS 1.0 and 1.1 and every cleartext spec), one User-Agent, no cookies, no cache. The Nextcloud
 * client adds Basic authentication and
 * refuses every other origin. The GitHub client has no authentication, a host allow list and a reduced User-Agent
 * (app name and version only, no device data). The OpenStreetMap client (TE-03) is the same with the project address added to that User-Agent.
 *
 * Nothing here relaxes certificate checks: the default trust of the platform is used. Tests hand in a base
 * client that trusts their own test certificate (internal constructor only).
 */
internal class OkHttpFactory(
    base: OkHttpClient,
    private val userAgent: String,
    private val githubUserAgent: String = reduced(userAgent),
    private val osmUserAgent: String = UserAgent.openStreetMap(userAgent),
) {

    private val shared: OkHttpClient = base.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
        .addInterceptor(HttpsOnlyInterceptor)
        .build()

    /** Client without authentication: Login Flow, status.php, wipe check. */
    fun anonymous(timeouts: HttpTimeouts): OkHttpClient =
        shared.newBuilder().addInterceptor(UserAgentInterceptor(userAgent)).build().withTimeouts(timeouts)

    /** Client with Basic authentication that only talks to [origin]. */
    fun nextcloud(origin: HttpUrl, credentials: RemoteCredentials, timeouts: HttpTimeouts): OkHttpClient =
        shared.newBuilder()
            .addInterceptor(UserAgentInterceptor(userAgent))
            .addInterceptor(BasicAuthInterceptor(origin, credentials))
            .build()
            .withTimeouts(timeouts)

    /** Client without authentication that refuses every host outside [hostPolicy]. */
    fun github(timeouts: HttpTimeouts, hostPolicy: HostPolicy): OkHttpClient =
        shared.newBuilder()
            .addInterceptor(UserAgentInterceptor(githubUserAgent))
            .addInterceptor(HostPolicyInterceptor(hostPolicy))
            .build()
            .withTimeouts(timeouts)

    /**
     * Client for the OpenStreetMap services (Nominatim, tiles): no authentication, a host allow list and the User-Agent of
     * [UserAgent.openStreetMap]. The interceptor replaces a User-Agent that the caller set (the map library sets its own).
     */
    fun osm(timeouts: HttpTimeouts, hostPolicy: HostPolicy): OkHttpClient =
        shared.newBuilder()
            .addInterceptor(UserAgentInterceptor(osmUserAgent))
            .addInterceptor(HostPolicyInterceptor(hostPolicy))
            .build()
            .withTimeouts(timeouts)

    private fun OkHttpClient.withTimeouts(timeouts: HttpTimeouts): OkHttpClient = newBuilder()
        .connectTimeout(timeouts.connect)
        .readTimeout(timeouts.read)
        .writeTimeout(timeouts.write)
        .callTimeout(timeouts.call)
        .build()

    companion object {
        /** `NC Kalender/0.1.0 (Android 15; Model)` becomes `NC Kalender/0.1.0`. */
        fun reduced(userAgent: String): String = userAgent.substringBefore(" (").trim().ifEmpty { userAgent }
    }
}
