package de.lulurobb.nckalender.model.search

import de.lulurobb.nckalender.model.Occurrence

/**
 * The hits of a search (SU-01, SU-02): [hits] ordered by start, at most the cap of the search. [truncated] is true when
 * more occurrences matched than are listed (the screen shows a "refine the search" note). [firstUpcomingIndex] is the index
 * of the first hit that has not started yet at the time of the search (the list scrolls there), or -1 when there is none.
 */
data class SearchResult(
    val hits: List<Occurrence>,
    val truncated: Boolean = false,
    val firstUpcomingIndex: Int = -1,
) {
    companion object {
        val EMPTY = SearchResult(emptyList())
    }
}
