package de.lulurobb.nckalender.ui.search

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.search.SearchResult
import java.time.LocalDate
import java.time.ZoneId

/** One entry of the hit list (SU-02): a day heading or a hit. */
internal sealed interface SearchItem {
    data class Header(val day: LocalDate) : SearchItem
    data class Hit(val occurrence: Occurrence) : SearchItem
}

/** The list of [items] and the index to scroll to (the heading of the first upcoming hit, 0 if there is none). */
internal data class SearchItems(val items: List<SearchItem>, val scrollIndex: Int, val keys: List<String>)

/** The day a hit is listed under: the day it starts, in [zone] for a timed event. */
internal fun startDay(occurrence: Occurrence, zone: ZoneId): LocalDate = when (val t = occurrence.time) {
    is EventTime.AllDay -> t.start
    is EventTime.Timed -> t.start.atZone(zone).toLocalDate()
}

/** Groups the hits by start day like the day list (SU-02): a heading before the first hit of each day. */
internal fun buildSearchItems(result: SearchResult, zone: ZoneId): SearchItems {
    val items = ArrayList<SearchItem>(result.hits.size * 2)
    var last: LocalDate? = null
    var scrollIndex = 0
    result.hits.forEachIndexed { index, hit ->
        val day = startDay(hit, zone)
        if (day != last) {
            items += SearchItem.Header(day)
            last = day
        }
        if (index == result.firstUpcomingIndex) scrollIndex = items.size - 1
        items += SearchItem.Hit(hit)
    }
    return SearchItems(items, scrollIndex, searchKeys(items))
}

/** A key per item: the day for a heading, object and occurrence key for a hit; a repeated hit gets a counter, so the list never sees a duplicate. */
internal fun searchKeys(items: List<SearchItem>): List<String> {
    val seen = HashSet<String>()
    return items.map { item ->
        val base = when (item) {
            is SearchItem.Header -> "h" + item.day.toEpochDay()
            is SearchItem.Hit -> "o" + item.occurrence.ref.objectId.value + "|" + item.occurrence.ref.recurrenceKey
        }
        var key = base
        var n = 1
        while (!seen.add(key)) key = base + "#" + n++
        key
    }
}
