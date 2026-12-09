package de.lulurobb.nckalender.model.search

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import java.time.Instant
import java.text.Normalizer
import java.time.ZoneId
import java.util.Locale

/** The pure rules of the search (SU-01, SU-02): matching, the cap of the list and the scroll position. */
object SearchLogic {
    /** The shortest search text that is searched (characters, after trimming). */
    const val MIN_LENGTH = 2

    /** The longest list; more hits set [SearchResult.truncated]. */
    const val MAX_HITS = 500

    /** Of a capped list, at most this many past hits stay (the latest ones); the rest of the room is for upcoming hits. */
    const val MAX_PAST = 150

    /** Case-insensitive form of a text (composed form first, so a decomposed umlaut matches; no accent folding). */
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC).lowercase(Locale.ROOT)

    /** True when [needle] (already normalized) occurs in one of the texts. */
    fun matches(needle: String, title: String?, location: String?, description: String?): Boolean =
        title != null && normalize(title).contains(needle) ||
            location != null && normalize(location).contains(needle) ||
            description != null && normalize(description).contains(needle)

    /**
     * Applies the cap to [sorted] (ordered by start): everything when it fits, else the latest [maxPast] past hits plus
     * as many upcoming ones as fit. Upcoming = the start is not before [startOfToday]; an all-day event counts by its date in
     * [zone]. The scroll index is the first upcoming hit, or the latest hit when none is upcoming. [outside] is passed on.
     */
    fun limit(
        sorted: List<Occurrence>,
        startOfToday: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
        maxHits: Int = MAX_HITS,
        maxPast: Int = MAX_PAST,
        outside: Set<OccurrenceRef> = emptySet(),
    ): SearchResult {
        val firstUpcoming = sorted.indexOfFirst { startOf(it, zone) >= startOfToday }.let { if (it < 0) sorted.size else it }
        if (sorted.size <= maxHits) {
            return SearchResult(sorted, false, scrollIndex(sorted.size, firstUpcoming), outside)
        }
        val past = sorted.subList(0, firstUpcoming)
        val upcoming = sorted.subList(firstUpcoming, sorted.size)
        val keepPast = minOf(past.size, maxOf(maxPast, maxHits - upcoming.size))
        val keptPast = past.takeLast(keepPast)
        val keptUpcoming = upcoming.take(maxHits - keptPast.size)
        val hits = keptPast + keptUpcoming
        return SearchResult(hits, true, scrollIndex(hits.size, if (keptUpcoming.isNotEmpty()) keptPast.size else hits.size), outside)
    }

    private fun scrollIndex(size: Int, firstUpcoming: Int): Int = when {
        size == 0 -> -1
        firstUpcoming < size -> firstUpcoming
        else -> size - 1
    }

    private fun startOf(o: Occurrence, zone: ZoneId): Instant = when (val t = o.time) {
        is EventTime.Timed -> t.start
        is EventTime.AllDay -> t.start.atStartOfDay(zone).toInstant()
    }
}
