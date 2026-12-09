package de.lulurobb.nckalender.model.search

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import java.time.Instant
import java.util.Locale

/** The pure rules of the search (SU-01, SU-02): matching, the cap of the list and the scroll position. */
object SearchLogic {
    /** The shortest search text that is searched (characters, after trimming). */
    const val MIN_LENGTH = 2

    /** The longest list; more hits set [SearchResult.truncated]. */
    const val MAX_HITS = 500

    /** Of a capped list, at most this many past hits stay (the latest ones); the rest of the room is for upcoming hits. */
    const val MAX_PAST = 150

    /** Case-insensitive form of a text (umlauts and sharp s included, no accent folding). */
    fun normalize(text: String): String = text.lowercase(Locale.ROOT)

    /** True when [needle] (already normalized) occurs in one of the texts. */
    fun matches(needle: String, title: String?, location: String?, description: String?): Boolean =
        title != null && normalize(title).contains(needle) ||
            location != null && normalize(location).contains(needle) ||
            description != null && normalize(description).contains(needle)

    /**
     * Applies the cap to [sorted] (ordered by start): everything when it fits, else the latest [MAX_PAST] past hits plus
     * as many upcoming ones as fit. Upcoming = the start is not before [startOfToday].
     */
    fun limit(sorted: List<Occurrence>, startOfToday: Instant, maxHits: Int = MAX_HITS, maxPast: Int = MAX_PAST): SearchResult {
        val firstUpcoming = sorted.indexOfFirst { startOf(it) >= startOfToday }.let { if (it < 0) sorted.size else it }
        if (sorted.size <= maxHits) {
            return SearchResult(sorted, false, if (firstUpcoming < sorted.size) firstUpcoming else -1)
        }
        val past = sorted.subList(0, firstUpcoming)
        val upcoming = sorted.subList(firstUpcoming, sorted.size)
        val keepPast = minOf(past.size, maxOf(maxPast, maxHits - upcoming.size))
        val keptPast = past.takeLast(keepPast)
        val keptUpcoming = upcoming.take(maxHits - keptPast.size)
        val hits = keptPast + keptUpcoming
        return SearchResult(hits, true, if (keptUpcoming.isNotEmpty()) keptPast.size else -1)
    }

    private fun startOf(o: Occurrence): Instant = when (val t = o.time) {
        is EventTime.Timed -> t.start
        // Midnight UTC of the date: off by the zone offset only, which matters for the split at the day border at most.
        is EventTime.AllDay -> t.start.atStartOfDay(java.time.ZoneOffset.UTC).toInstant()
    }
}
