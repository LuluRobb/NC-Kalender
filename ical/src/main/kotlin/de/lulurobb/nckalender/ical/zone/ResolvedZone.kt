package de.lulurobb.nckalender.ical.zone

import java.time.ZoneId

/**
 * The result of resolving a TZID (TE-12).
 *
 * @param exact true if the zone is the one the TZID names (IANA name, Windows name, or a VTIMEZONE that
 * matches a platform zone). False for a fixed offset taken from a VTIMEZONE or for the device zone used as
 * last resort: an editor then rewrites changed times in the device zone (6.3).
 */
data class ResolvedZone(val zoneId: ZoneId, val exact: Boolean)
