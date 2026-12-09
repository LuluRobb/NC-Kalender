package de.lulurobb.nckalender.ical.zone

import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsWriter
import java.time.DateTimeException
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves a TZID to a platform zone (TE-12, docs/architektur.md 6.3). The order is:
 *
 * 1. IANA name through `ZoneId.of`, after removing spaces, quotes and known path prefixes such as
 *    `/mozilla.org/20050126_1/`
 * 2. Windows name through the [WindowsZoneMapper] port
 * 3. the VTIMEZONE of the document: a platform zone with the same offset changes in the year of the event
 *    counts as exact; otherwise a fixed offset from the STANDARD observance is used (not exact)
 * 4. the device zone (not exact)
 *
 * No state besides a cache of VTIMEZONE matches; safe to share between threads.
 */
class TimeZoneResolver(private val windowsZones: WindowsZoneMapper) {

    private data class MatchKey(val vtimezoneText: String, val year: Int, val preferred: ZoneId)

    private val matches = ConcurrentHashMap<MatchKey, ResolvedZone>()

    /**
     * @param tzid the raw TZID parameter value
     * @param document the document that may contain the VTIMEZONE, or null
     * @param year the year of the event (the offset changes of this year are compared in step 3)
     * @param deviceZone the zone used as last resort and preferred among equal matches
     */
    fun resolve(tzid: String, document: IcsDocument?, year: Int, deviceZone: ZoneId): ResolvedZone {
        resolveName(tzid)?.let { return ResolvedZone(it, true) }
        val vtimezone = document?.let { VTimeZoneReader.find(it, tzid) }
        if (vtimezone != null) {
            val observances = VTimeZoneReader.observances(vtimezone)
            if (observances.isNotEmpty()) {
                val key = MatchKey(IcsWriter.writeComponent(vtimezone), year, deviceZone)
                return matches.getOrPut(key) { matchObservances(tzid, observances, year, deviceZone) }
            }
        }
        return ResolvedZone(deviceZone, false)
    }

    /** Steps 1 and 2 only: the zone named by the TZID as IANA or Windows name, or null. */
    fun resolveName(tzid: String): ZoneId? {
        val cleaned = clean(tzid)
        if (cleaned.isEmpty()) return null
        for (candidate in ianaCandidates(cleaned)) {
            ianaZone(candidate)?.let { return it }
        }
        val iana = windowsZones.ianaId(cleaned) ?: return null
        return ianaZone(iana)
    }

    private fun matchObservances(
        tzid: String,
        observances: List<Observance>,
        year: Int,
        deviceZone: ZoneId,
    ): ResolvedZone {
        val from = ZonedDateTime.of(year, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant()
        val to = from.atZone(ZoneOffset.UTC).plusYears(1).toInstant()
        val wanted = VTimeZoneReader.transitions(observances, from, to)
        val standard = VTimeZoneReader.standardOffset(observances)
        val midYear = from.plusSeconds((to.epochSecond - from.epochSecond) / 2)

        val hits = ZoneIds.regionIds.filter { id ->
            val rules = ZoneId.of(id).rules
            if (wanted.isEmpty()) {
                rules.getOffset(midYear) == standard && VTimeZoneReader.transitions(rules, from, to).isEmpty()
            } else {
                VTimeZoneReader.transitions(rules, from, to) == wanted
            }
        }
        if (hits.isEmpty()) return ResolvedZone(standard, false)

        val deviceId = deviceZone.id
        val tzidLower = clean(tzid).lowercase()
        val best = hits.firstOrNull { it == deviceId }
            ?: hits.firstOrNull { id -> tzidLower.contains(id.substringAfterLast('/').lowercase().replace('_', ' ')) }
            ?: hits.first()
        return ResolvedZone(ZoneId.of(best), true)
    }

    private fun ianaZone(name: String): ZoneId? =
        try {
            ZoneId.of(name)
        } catch (_: DateTimeException) {
            ZoneIds.byLowerCase[name.lowercase()]?.let { ZoneId.of(it) }
        }

    /** The text itself, and for a leading slash every suffix after a slash (`/mozilla.org/20050126_1/Europe/Berlin`). */
    private fun ianaCandidates(cleaned: String): List<String> {
        if (!cleaned.startsWith("/")) return listOf(cleaned)
        val result = ArrayList<String>()
        var index = cleaned.indexOf('/')
        while (index >= 0 && index < cleaned.length - 1) {
            result.add(cleaned.substring(index + 1))
            index = cleaned.indexOf('/', index + 1)
        }
        return result
    }

    /** Sorted platform region ids (with a slash, not `Etc/`), computed once. */
    private object ZoneIds {
        val regionIds: List<String> by lazy {
            ZoneId.getAvailableZoneIds()
                .filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }
                .sorted()
        }
        val byLowerCase: Map<String, String> by lazy {
            ZoneId.getAvailableZoneIds().associateBy { it.lowercase() }
        }
    }

    companion object {
        /** Removes spaces and double quotes around a TZID. */
        internal fun clean(tzid: String): String = tzid.trim().trim('"').trim()
    }
}
