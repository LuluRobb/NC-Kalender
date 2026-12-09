package de.lulurobb.nckalender.core.search

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import de.lulurobb.nckalender.core.calendar.CalendarPalette
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.search.SearchLogic
import de.lulurobb.nckalender.model.search.SearchResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate

/**
 * The search over all events (SU-01, SU-02): a case-insensitive substring match over title, location and description of the
 * occurrences of the visible calendars in the materialized window, past and future, only on the local database (offline).
 * Hidden calendars are not searched (KA-02). The flow follows every change of the data (a sync, a local edit).
 *
 * Accents are not folded: "a" does not match "ae" or "a" with umlaut, but "A" with umlaut matches the lower case one.
 */
class EventSearch(private val store: LocalStore) {

    /**
     * The hits for [query] (trimmed; shorter than [SearchLogic.MIN_LENGTH] gives no hits and no query). [startOfToday] (midnight in the device zone) splits past and
     * upcoming hits for the cap and the scroll position: a hit of today counts as upcoming.
     */
    fun search(query: String, startOfToday: () -> Instant): Flow<SearchResult> {
        val needle = SearchLogic.normalize(query.trim())
        if (needle.length < SearchLogic.MIN_LENGTH) return flowOf(SearchResult.EMPTY)
        return store.database.occurrenceQueries
            .selectSearchCandidates { objectId, key, calendarId, startUtc, endUtc, allDay, startDay, endDay, zoneId, title, location,
                                      description, colorOverride, serverColor, canModify, state, isRecurring, isInvitation ->
                val hit = SearchLogic.matches(needle, title, location, description)
                if (!hit) {
                    emptyList<Occurrence>()
                } else {
                    listOf(Occurrence(
                        ref = OccurrenceRef(ObjectId(objectId), key),
                        calendarId = CalendarId(calendarId),
                        title = title.orEmpty(),
                        location = location?.takeIf { it.isNotEmpty() },
                        time = if (allDay) {
                            EventTime.AllDay(LocalDate.ofEpochDay(startDay), LocalDate.ofEpochDay(endDay))
                        } else {
                            EventTime.Timed(Instant.ofEpochMilli(startUtc), Instant.ofEpochMilli(endUtc), zoneId)
                        },
                        color = colorOverride?.let { it.toInt() or OPAQUE_ALPHA } ?: serverColor?.let { it.toInt() or OPAQUE_ALPHA }
                            ?: CalendarPalette.colorFor(calendarId),
                        isRecurring = isRecurring,
                        readOnly = !canModify || isInvitation,
                        hasConflict = state == ObjectState.CONFLICT.name,
                    ))
                }
            }
            .asFlow().mapToList(store.ioDispatcher)
            .map { rows -> SearchLogic.limit(rows.flatten(), startOfToday()) }
    }

    private companion object {
        const val OPAQUE_ALPHA = 0xFF000000.toInt()
    }
}
