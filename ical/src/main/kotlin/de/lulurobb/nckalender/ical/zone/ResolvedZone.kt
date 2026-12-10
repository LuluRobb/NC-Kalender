package de.lulurobb.nckalender.ical.zone

import java.time.ZoneId
import java.time.zone.ZoneRules

/**
 * The result of resolving a TZID (TE-12).
 *
 * @param exact true if the zone is the one the TZID names (IANA name, Windows name, or a VTIMEZONE that
 * matches a platform zone). False for a zone taken from a VTIMEZONE that matches no platform zone, or for the
 * device zone used as last resort: an editor then rewrites changed times in the device zone (6.3).
 * @param rules for a VTIMEZONE that matches no platform zone: the offset rules built from its own observances
 * (also summer time), so times are converted with them; [zoneId] is then only the standard offset in effect,
 * for reporting. Null for every other result: [zoneId] converts.
 */
data class ResolvedZone(val zoneId: ZoneId, val exact: Boolean, val rules: ZoneRules? = null)
