package de.lulurobb.nckalender.remote.place

import de.lulurobb.nckalender.remote.http.HostPolicy
import java.util.Locale

/**
 * The two public OpenStreetMap services of the map in the event form (TE-03, SE-03): OpenFreeMap vector tiles and the
 * Nominatim search. Both are used without a key; the usage policy of Nominatim is kept by `PlaceLookup` in :core.
 */
object OsmHosts {
    /** OpenFreeMap: style, tile and font host (no key, no account). */
    const val TILES = "tiles.openfreemap.org"

    /** Nominatim: place search and reverse lookup. */
    const val NOMINATIM = "nominatim.openstreetmap.org"

    /** Style address handed to the map library. */
    const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
}

/** The standard https port: the public map services are only used there (SE-03). */
private const val HTTPS_PORT = 443

/** The tile host and nothing else, exact name (SE-03): no subdomains, no other OpenStreetMap hosts, port 443 only. */
internal object TileHostPolicy : HostPolicy {
    override fun allows(host: String): Boolean = host.lowercase(Locale.ROOT) == OsmHosts.TILES

    override fun allowsPort(port: Int): Boolean = port == HTTPS_PORT
}

/** The Nominatim host and nothing else, exact name (SE-03), port 443 only. */
internal object NominatimHostPolicy : HostPolicy {
    override fun allows(host: String): Boolean = host.lowercase(Locale.ROOT) == OsmHosts.NOMINATIM

    override fun allowsPort(port: Int): Boolean = port == HTTPS_PORT
}
