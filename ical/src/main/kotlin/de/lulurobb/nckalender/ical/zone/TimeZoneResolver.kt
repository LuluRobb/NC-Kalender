package de.lulurobb.nckalender.ical.zone

import de.lulurobb.nckalender.ical.text.IcsDocument
import de.lulurobb.nckalender.ical.text.IcsWriter
import java.time.DateTimeException
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.zone.ZoneRules
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves a TZID to a platform zone (TE-12, docs/architektur.md 6.3). The order is:
 *
 * 1. IANA name through `ZoneId.of`, after removing spaces, quotes and known path prefixes such as
 *    `/mozilla.org/20050126_1/`
 * 2. Windows name through the [WindowsZoneMapper] port (case-insensitive as far as the mapper allows: the
 *    name is also tried in title case), then the old abbreviations of the JDK (`PST`, `JST`, ...)
 * 3. the VTIMEZONE of the document: a platform zone with the same offset changes in the year of the event
 *    counts as exact; otherwise the rules built from the VTIMEZONE's own observances convert (summer time
 *    included, not exact, see [ResolvedZone.rules]); only if they cannot be read, a fixed standard offset
 * 4. the device zone (not exact)
 *
 * Among several platform zones that match a VTIMEZONE equally the device zone wins, then a zone whose city is
 * named in the TZID, then a short list of common zones, then alphabetical order.
 *
 * Hostile VTIMEZONEs cannot hang the call: rules are bounded (see `RuleIteration`) and the work of one
 * resolution has a time budget (a monotonic clock is injected, tests pass a fake).
 *
 * No state besides caches of VTIMEZONE results; safe to share between threads.
 *
 * @param nanoClock monotonic time source for the budget
 * @param budgetNanos time one call to [resolve] may spend on a VTIMEZONE
 */
class TimeZoneResolver(
    private val windowsZones: WindowsZoneMapper,
    private val nanoClock: () -> Long = System::nanoTime,
    private val budgetNanos: Long = DEFAULT_BUDGET_NANOS,
) {

    private data class MatchKey(val vtimezoneText: String, val year: Int, val preferred: ZoneId)

    private val matches = ConcurrentHashMap<MatchKey, ResolvedZone>()
    private val ruleCache = ConcurrentHashMap<String, Optional<ZoneRules>>()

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
                val text = IcsWriter.writeComponent(vtimezone)
                val key = MatchKey(text, year, deviceZone)
                matches[key]?.let { return it }
                val budget = Budget(nanoClock, budgetNanos)
                val result = matchObservances(tzid, text, observances, year, deviceZone, budget)
                if (!budget.expired()) matches[key] = result
                return result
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
        for (candidate in windowsCandidates(cleaned)) {
            windowsZones.ianaId(candidate)?.let { iana -> ianaZone(iana)?.let { return it } }
        }
        // The old abbreviations of the JDK (PST, JST, ...); IANA ids such as CET were found above.
        ZoneId.SHORT_IDS[cleaned.uppercase()]?.let { ianaZone(it)?.let { zone -> return zone } }
        return null
    }

    /** The name as written, then in title case, then in title case with a short first word in capitals (`GMT`, `US`). */
    private fun windowsCandidates(name: String): List<String> {
        val words = name.split(' ').filter { it.isNotEmpty() }
        val title = words.joinToString(" ") { it.lowercase().replaceFirstChar { c -> c.uppercase() } }
        val shortFirst = words.mapIndexed { index, word ->
            if (index == 0 && word.length <= 3 && !word.endsWith(".")) word.uppercase() else word.lowercase().replaceFirstChar { c -> c.uppercase() }
        }.joinToString(" ")
        return listOf(name, title, shortFirst).distinct()
    }

    private fun matchObservances(
        tzid: String,
        text: String,
        observances: List<Observance>,
        year: Int,
        deviceZone: ZoneId,
        budget: Budget,
    ): ResolvedZone {
        val from = ZonedDateTime.of(year, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC).toInstant()
        val to = from.atZone(ZoneOffset.UTC).plusYears(1).toInstant()
        val wanted = VTimeZoneReader.transitions(observances, from, to, budget)
        val standard = VTimeZoneReader.standardOffset(observances, year)
        val midYear = from.plusSeconds((to.epochSecond - from.epochSecond) / 2)

        val hits = ZoneIds.regionIds.filter { id ->
            if (budget.expired()) return@filter false
            val rules = ZoneId.of(id).rules
            if (wanted.isEmpty()) {
                rules.getOffset(midYear) == standard && VTimeZoneReader.transitions(rules, from, to).isEmpty()
            } else {
                VTimeZoneReader.transitions(rules, from, to) == wanted
            }
        }
        if (hits.isEmpty()) {
            val cached = ruleCache[text]
            val rules = if (cached != null) {
                cached.orElse(null)
            } else {
                val built = VTimeZoneReader.rules(observances, budget)
                if (!budget.expired()) ruleCache[text] = Optional.ofNullable(built)
                built
            }
            return ResolvedZone(standard, false, rules)
        }

        val deviceId = deviceZone.id
        val tzidLower = clean(tzid).lowercase()
        val best = hits.firstOrNull { it == deviceId }
            ?: hits.firstOrNull { id -> tzidLower.contains(id.substringAfterLast('/').lowercase().replace('_', ' ')) }
            ?: COMMON_ZONES.firstOrNull { it in hits }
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
        /** Time one resolution may spend on a VTIMEZONE (two seconds). */
        const val DEFAULT_BUDGET_NANOS = 2_000_000_000L

        /** Preferred among equally matching platform zones, after the device zone and a city named in the TZID. */
        private val COMMON_ZONES = listOf(
            "Europe/Berlin", "Europe/London", "Europe/Paris", "Europe/Moscow", "America/New_York", "America/Chicago",
            "America/Denver", "America/Los_Angeles", "America/Sao_Paulo", "Asia/Kolkata", "Asia/Shanghai", "Asia/Tokyo",
            "Australia/Sydney", "Pacific/Auckland", "Africa/Johannesburg",
        )

        /** Removes spaces and double quotes around a TZID. */
        internal fun clean(tzid: String): String = tzid.trim().trim('"').trim()
    }
}
