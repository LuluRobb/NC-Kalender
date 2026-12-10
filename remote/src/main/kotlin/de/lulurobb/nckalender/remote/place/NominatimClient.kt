package de.lulurobb.nckalender.remote.place

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.ProtocolIssue
import de.lulurobb.nckalender.remote.http.RemoteFailure
import de.lulurobb.nckalender.remote.http.failureOf
import de.lulurobb.nckalender.remote.http.perform
import de.lulurobb.nckalender.remote.http.readJsonElement
import de.lulurobb.nckalender.remote.http.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale

/**
 * OkHttp implementation of [PlaceApi] (TE-03). [client] comes from `OkHttpFactory.osm`: https only, exact host list, the
 * OpenStreetMap User-Agent, no redirects (a redirect is a failure, never followed). The body is read up to 2 MB.
 *
 * Numbers go out with `Locale.ROOT` (a decimal point whatever the device language). Latitude, longitude and the bounding box
 * arrive as strings. `{"error": ...}` means "nothing found".
 */
internal class NominatimClient(
    private val client: OkHttpClient,
    private val base: HttpUrl,
) : PlaceApi {

    override suspend fun search(query: String, language: String, near: NominatimViewbox?): DavResult<List<NominatimPlace>> {
        val url = base.newBuilder()
            .addPathSegment("search")
            .addQueryParameter("q", query)
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("addressdetails", "1")
            .addQueryParameter("limit", LIMIT.toString())
            .addQueryParameter("accept-language", language)
            .apply {
                if (near != null) {
                    addQueryParameter("viewbox", listOf(near.west, near.north, near.east, near.south).joinToString(",") { number(it) })
                    addQueryParameter("bounded", "0")
                }
            }
            .build()
        return client.perform(Request.Builder().url(url).get().header("Accept", "application/json").build()) { response ->
            if (!response.isSuccessful) return@perform DavResult.Failed(failureOf(response))
            when (val body = response.readJsonElement()) {
                is JsonArray -> DavResult.Ok(body.mapNotNull { (it as? JsonObject)?.toPlace() })
                is JsonObject -> if (body.containsKey("error")) DavResult.Ok(emptyList()) else unreadable()
                else -> unreadable()
            }
        }
    }

    override suspend fun reverse(latitude: Double, longitude: Double, language: String): DavResult<NominatimPlace?> {
        val url = base.newBuilder()
            .addPathSegment("reverse")
            .addQueryParameter("lat", number(latitude))
            .addQueryParameter("lon", number(longitude))
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("addressdetails", "1")
            .addQueryParameter("zoom", ZOOM.toString())
            .addQueryParameter("accept-language", language)
            .build()
        return client.perform(Request.Builder().url(url).get().header("Accept", "application/json").build()) { response ->
            if (!response.isSuccessful) return@perform DavResult.Failed(failureOf(response))
            val body = response.readJsonElement() as? JsonObject ?: return@perform unreadable()
            if (body.containsKey("error")) return@perform DavResult.Ok(null)
            val place = body.toPlace() ?: return@perform DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.MISSING_FIELD))
            DavResult.Ok(place)
        }
    }

    private fun <T> unreadable(): DavResult<T> = DavResult.Failed(RemoteFailure.Protocol(ProtocolIssue.UNREADABLE))

    /** A place, or null when latitude, longitude or the display name is missing or not a valid number. */
    private fun JsonObject.toPlace(): NominatimPlace? {
        val lat = textOrNull("lat")?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
        val lon = textOrNull("lon")?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
        val display = stringOrNull("display_name") ?: return null
        val address = (this["address"] as? JsonObject).orEmpty().mapNotNull { (key, value) ->
            (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }?.let { key to it }
        }.toMap()
        return NominatimPlace(
            latitude = lat,
            longitude = lon,
            displayName = display,
            name = stringOrNull("name")?.takeIf { it.isNotBlank() },
            category = stringOrNull("category"),
            type = stringOrNull("type"),
            countryCode = address["country_code"]?.lowercase(Locale.ROOT),
            address = address,
            boundingBox = boundingBox(this["boundingbox"]),
        )
    }

    /** Four finite numbers in the order south, north, west, east with south <= north and west <= east, else null. */
    private fun boundingBox(element: JsonElement?): List<Double>? {
        val items = (element as? JsonArray)?.takeIf { it.size == 4 } ?: return null
        val values = items.map { ((it as? JsonPrimitive)?.content)?.toDoubleOrNull()?.takeIf { v -> v.isFinite() } ?: return null }
        if (values[0] > values[1] || values[2] > values[3]) return null
        if (values[0] < -90 || values[1] > 90 || values[2] < -180 || values[3] > 180) return null
        return values
    }

    /** A string or a number as text (Nominatim sends strings, other servers may send numbers). */
    private fun JsonObject.textOrNull(key: String): String? = (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }

    private fun number(value: Double): String = String.format(Locale.ROOT, "%.7f", value)

    private companion object {
        const val LIMIT = 5
        const val ZOOM = 18
    }
}
