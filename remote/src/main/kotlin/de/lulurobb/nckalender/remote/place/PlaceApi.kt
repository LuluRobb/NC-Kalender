package de.lulurobb.nckalender.remote.place

import de.lulurobb.nckalender.remote.http.DavResult

/**
 * Place search and reverse lookup at Nominatim (TE-03). Read only, no authentication, no personal data in the request
 * beyond the search text or the coordinates. The caller keeps the usage policy of the service (one request per second,
 * no search while typing, stop when blocked); this interface sends exactly what it is asked to.
 */
interface PlaceApi {
    /**
     * `GET /search?q=...&format=jsonv2&addressdetails=1&limit=5&accept-language=<language>`. With [near] the answer is
     * ranked towards that box (`viewbox=west,north,east,south&bounded=0`), results outside it are still allowed.
     * No hit gives `Ok(emptyList())`.
     *
     * @param language BCP 47 language tag for the names, for example `de`.
     */
    suspend fun search(query: String, language: String, near: NominatimViewbox?): DavResult<List<NominatimPlace>>

    /**
     * `GET /reverse?lat=...&lon=...&format=jsonv2&addressdetails=1&zoom=18&accept-language=<language>`. A point without an
     * address (open sea) gives `Ok(null)`.
     */
    suspend fun reverse(latitude: Double, longitude: Double, language: String): DavResult<NominatimPlace?>
}

/**
 * One place of a Nominatim answer, reduced to what the app uses.
 *
 * @property displayName the full name, comma separated.
 * @property name the name of the place itself (a shop, a building), null when it has none.
 * @property category Nominatim class (`amenity`, `place`, `highway` ...), null when missing.
 * @property type Nominatim type within the category.
 * @property countryCode lower case ISO 3166-1 alpha-2 code, null when missing.
 * @property address the address parts by key (`road`, `house_number`, `postcode`, `city` ...), text values only.
 * @property boundingBox in the order of Nominatim: south latitude, north latitude, west longitude, east longitude; null when missing or unusable.
 */
data class NominatimPlace(
    val latitude: Double,
    val longitude: Double,
    val displayName: String,
    val name: String?,
    val category: String?,
    val type: String?,
    val countryCode: String?,
    val address: Map<String, String>,
    val boundingBox: List<Double>?,
)

/** The box that ranks a search towards the visible map (TE-03). */
data class NominatimViewbox(val west: Double, val south: Double, val east: Double, val north: Double)
