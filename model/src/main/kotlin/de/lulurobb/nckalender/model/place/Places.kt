package de.lulurobb.nckalender.model.place

/** A point on the earth in WGS 84 degrees (TE-03). */
data class GeoPoint(val latitude: Double, val longitude: Double)

/** A rectangle in WGS 84 degrees (TE-03): [south] and [north] are latitudes, [west] and [east] longitudes. */
data class GeoBounds(val south: Double, val west: Double, val north: Double, val east: Double)

/**
 * One place found by the place search or the reverse lookup (TE-03).
 *
 * @property label short address that "Übernehmen" writes into the location field.
 * @property detail the long display name of the search service, shown as the second line of the result list.
 * @property bounds the extent of the place (a street, a city), or null for a single point.
 */
data class PlaceHit(val label: String, val detail: String, val point: GeoPoint, val bounds: GeoBounds?)

/**
 * Answer of a place search or reverse lookup (TE-03, like `AttendeeSearchResult`): [hits] may be empty, [offline] means no
 * network, [failed] means the service did not answer usefully (error, blocked, paused). Both flags false and no hits is "nothing found".
 */
data class PlaceResult(val hits: List<PlaceHit> = emptyList(), val offline: Boolean = false, val failed: Boolean = false) {
    companion object {
        val EMPTY = PlaceResult()
        val OFFLINE = PlaceResult(offline = true)
        val FAILED = PlaceResult(failed = true)
    }
}

/** Result of asking the device for its position (TE-03). */
sealed interface DeviceFix {
    /** [approximate] is true when only the coarse location permission is granted. */
    data class Found(val point: GeoPoint, val approximate: Boolean) : DeviceFix

    /** Neither the precise nor the approximate location permission is granted. */
    data object NoPermission : DeviceFix

    /** Location is switched off in the system settings. */
    data object LocationOff : DeviceFix

    /** No position within the time limit, or no provider. */
    data object Unavailable : DeviceFix
}
