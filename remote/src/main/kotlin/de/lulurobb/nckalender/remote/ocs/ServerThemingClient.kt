package de.lulurobb.nckalender.remote.ocs

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.objectOrNull
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.http.readJsonObject
import de.lulurobb.nckalender.remote.http.stringOrNull
import de.lulurobb.nckalender.remote.login.child
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The part of the Nextcloud theming that the app uses: the primary color (DA-01, architektur 9.5). Nothing else of the
 * theming block (name, slogan, url, logo) is read or kept (SE-02, DA-07).
 *
 * @property color opaque ARGB (alpha 0xFF), or null when the server sent no usable color. The color is public design data, so
 *   the generated `toString` may show it; it holds nothing else, so no name, slogan or address can leak through it.
 */
data class ServerTheming(val color: Int?)

/** Reads the theming color of the account's server from the OCS capabilities (DA-01). */
interface ServerThemingApi {
    /**
     * `GET {base}/ocs/v2.php/cloud/capabilities` with Basic authentication, `OCS-APIRequest: true` and
     * `Accept: application/json`. Reads only `ocs.data.capabilities.theming.color`; only `#rgb` and `#rrggbb` are
     * accepted. Result: `Ok(null)` when the answer has no theming block (the theming app is off), `Ok(ServerTheming(null))`
     * when the block has no valid color, a failure class otherwise (401 is [RemoteFailure.AuthInvalid], handled by the caller).
     */
    suspend fun theming(): DavResult<ServerTheming?>
}

/** OkHttp implementation of [ServerThemingApi]. [client] carries the Basic authentication for [base]. */
internal class ServerThemingClient(
    private val client: OkHttpClient,
    private val base: HttpUrl,
) : ServerThemingApi {

    override suspend fun theming(): DavResult<ServerTheming?> {
        val request = Request.Builder()
            .url(base.child("ocs/v2.php/cloud/capabilities"))
            .get()
            .header("OCS-APIRequest", "true")
            .header("Accept", "application/json")
            .build()
        return client.perform(request) { response ->
            if (!response.isSuccessful) return@perform DavResult.Failed(failureOf(response))
            val capabilities = response.readJsonObject()
                ?.objectOrNull("ocs")?.objectOrNull("data")?.objectOrNull("capabilities")
                ?: return@perform DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))
            val theming = capabilities.objectOrNull("theming")
            DavResult.Ok(theming?.let { ServerTheming(parseCssHex(it.stringOrNull("color"))) })
        }
    }
}

/** `#rgb` or `#rrggbb` (any case, ASCII digits only) as opaque ARGB, or null for anything else. */
internal fun parseCssHex(text: String?): Int? {
    if (text == null || text.length !in intArrayOf(4, 7) || text[0] != '#') return null
    val digits = text.substring(1)
    if (digits.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
    val full = if (digits.length == 3) digits.map { "$it$it" }.joinToString("") else digits
    return 0xFF000000.toInt() or full.toInt(16)
}
