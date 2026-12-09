package de.lulurobb.nckalender.model.search

import de.lulurobb.nckalender.model.Occurrence

/**
 * The hits of a search (SU-01, SU-02): [hits] ordered by start, at most the cap of the search. [truncated] is true when
 * more occurrences matched than are listed (the screen shows a "refine the search" note). [firstUpcomingIndex] is the index
 * of the first hit that has not started yet (the list scrolls there); when every hit lies in the past it is the index of the
 * latest hit, and -1 only for an empty list. [outsideWindow] holds the hits that are not occurrences of the stored window but the
 * single entry of an event or series whose occurrences lie outside it (shown with a hint).
 */
data class SearchResult(
    val hits: List<Occurrence>,
    val truncated: Boolean = false,
    val firstUpcomingIndex: Int = -1,
    val outsideWindow: Set<de.lulurobb.nckalender.model.OccurrenceRef> = emptySet(),
) {
    companion object {
        val EMPTY = SearchResult(emptyList())
    }
}
