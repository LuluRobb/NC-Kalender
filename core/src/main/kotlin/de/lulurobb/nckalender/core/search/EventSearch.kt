package de.lulurobb.nckalender.core.search

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.store.occurrenceColor
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.text.IcsParser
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
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * The search over all events (SU-01, SU-02): a case-insensitive substring match over title, location and description,
 * past and future, only on the local database (offline). Hidden calendars are not searched (KA-02). The flow follows every
 * change of the data (a sync, a local edit).
 *
 * The match is made per object on the stored text columns of the master (one row per event, not per occurrence), and on the
 * own texts of the overrides of a series (read from the object text, cached per object version). Only then the occurrence
 * rows of the matching objects are read. A matching object without any row in the stored window (an old event, a series
 * beyond the window) is listed once, at its first start, and marked in [SearchResult.outsideWindow].
 *
 * Accents are not folded: "a" does not match an umlaut, but "A" with umlaut matches the lower case one.
 *
 * @param zone the device zone (all-day dates, the parse of floating times)
 */
class EventSearch(
    private val store: LocalStore,
    private val reader: EventReader,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private class Texts(val summary: String?, val location: String?, val description: String?)

    private class Obj(
        val id: Long,
        val calendarId: Long,
        val master: Texts,
        val firstStart: Long?,
        val lastEnd: Long?,
        val version: Long,
        val state: String,
        val recurring: Boolean,
        val invitation: Boolean,
        val colorOverride: Long?,
        val serverColor: Long?,
        val canModify: Boolean,
        val hasOverride: Boolean,
    )

    private class Row(
        val objectId: Long,
        val key: String,
        val start: Long,
        val end: Long,
        val allDay: Boolean,
        val startDay: Long,
        val endDay: Long,
        val zoneId: String?,
        val ownSummary: String?,
        val ownLocation: String?,
        val isOverride: Boolean,
        val eventColor: String?,
    )

    /** Own texts of the overrides of one object by recurrence key, valid for one object version (`updated_at`). */
    private val overrideCache = ConcurrentHashMap<Long, Pair<Long, Map<String, Texts>>>()

    /**
     * The hits for [query] (trimmed; shorter than [SearchLogic.MIN_LENGTH] gives no hits and no query). [startOfToday]
     * (midnight in the device zone) splits past and upcoming hits for the cap and the scroll position.
     */
    fun search(query: String, startOfToday: () -> Instant): Flow<SearchResult> {
        val needle = SearchLogic.normalize(query.trim())
        if (needle.length < SearchLogic.MIN_LENGTH) return flowOf(SearchResult.EMPTY)
        return store.database.occurrenceQueries
            .selectSearchObjects { id, calendarId, summary, location, description, firstStart, lastEnd, updatedAt, state, recurring,
                                   invitation, colorOverride, serverColor, canModify, hasOverride ->
                Obj(
                    id, calendarId, Texts(summary, location, description), firstStart, lastEnd, updatedAt, state, recurring, invitation,
                    colorOverride, serverColor, canModify, hasOverride != 0L,
                )
            }
            .asFlow().mapToList(store.ioDispatcher)
            .map { objects -> withContext(store.ioDispatcher) { collect(needle, objects, startOfToday()) } }
    }

    private fun collect(needle: String, objects: List<Obj>, startOfToday: Instant): SearchResult {
        val deviceZone = zone()
        // Step 1: the matching objects. A master text that matches is enough; objects with overrides are read for their own texts.
        val candidates = HashMap<Long, Obj>()
        val overrides = HashMap<Long, Map<String, Texts>>()
        for (obj in objects) {
            val masterHit = hit(needle, obj.master)
            val own = if (obj.hasOverride) overridesOf(obj, deviceZone) else emptyMap()
            if (masterHit || own.values.any { hit(needle, inherit(it, obj.master)) }) {
                candidates[obj.id] = obj
                if (own.isNotEmpty()) overrides[obj.id] = own
            }
        }
        if (candidates.isEmpty()) return SearchResult.EMPTY
        // Step 2: the rows of the matching objects only.
        val rowsByObject = HashMap<Long, MutableList<Row>>()
        for (chunk in candidates.keys.chunked(CHUNK)) {
            store.database.occurrenceQueries
                .selectSearchRows(chunk) { objectId, key, start, end, allDay, startDay, endDay, zoneId, ownSummary, ownLocation,
                                           isOverride, eventColor ->
                    Row(objectId, key, start, end, allDay, startDay, endDay, zoneId, ownSummary, ownLocation, isOverride, eventColor)
                }
                .executeAsList().forEach { rowsByObject.getOrPut(it.objectId) { ArrayList() } += it }
        }
        val hits = ArrayList<Occurrence>()
        val outside = HashSet<OccurrenceRef>()
        for ((id, obj) in candidates) {
            val rows = rowsByObject[id]
            if (rows.isNullOrEmpty()) {
                synthesized(obj, deviceZone)?.let { hits += it; outside += it.ref }
                continue
            }
            val own = overrides[id].orEmpty()
            val masterHit = hit(needle, obj.master)
            for (row in rows) {
                val texts = if (row.isOverride) {
                    val ov = own[row.key]
                    Texts(row.ownSummary ?: ov?.summary ?: obj.master.summary, row.ownLocation ?: ov?.location ?: obj.master.location, ov?.description ?: obj.master.description)
                } else {
                    obj.master
                }
                if (if (row.isOverride) hit(needle, texts) else masterHit) hits += occurrence(obj, row, texts)
            }
        }
        val sorted = hits.sortedWith(compareBy<Occurrence>({ startMillis(it) }, { -endMillis(it) }, { it.ref.objectId.value }, { it.ref.recurrenceKey }))
        return SearchLogic.limit(sorted, startOfToday, deviceZone, outside = outside)
    }

    private fun inherit(own: Texts, master: Texts) = Texts(own.summary ?: master.summary, own.location ?: master.location, own.description ?: master.description)

    private fun hit(needle: String, t: Texts): Boolean = SearchLogic.matches(needle, t.summary, t.location, t.description)

    /** The own texts of the overrides (SUMMARY, LOCATION, DESCRIPTION as written; null = not set, so inherited). */
    private fun overridesOf(obj: Obj, deviceZone: ZoneId): Map<String, Texts> {
        overrideCache[obj.id]?.let { if (it.first == obj.version) return it.second }
        val map = try {
            val text = store.objectContent(ObjectId(obj.id))
            val parsed = text?.let { reader.parse(IcsParser.parse(it), deviceZone) }
            parsed?.overrides?.mapValues { (_, c) ->
                Texts(c.property("SUMMARY")?.text(), c.property("LOCATION")?.text(), c.property("DESCRIPTION")?.text())
            }.orEmpty()
        } catch (_: Exception) {
            emptyMap()
        }
        overrideCache[obj.id] = obj.version to map
        return map
    }

    private fun colorOf(obj: Obj, eventColor: String?): Int =
        occurrenceColor(eventColor, obj.colorOverride, obj.serverColor, obj.calendarId)

    private fun occurrence(obj: Obj, row: Row, texts: Texts): Occurrence =
        Occurrence(
            ref = OccurrenceRef(ObjectId(obj.id), row.key),
            calendarId = CalendarId(obj.calendarId),
            title = texts.summary.orEmpty(),
            location = texts.location?.takeIf { it.isNotEmpty() },
            time = if (row.allDay) {
                EventTime.AllDay(LocalDate.ofEpochDay(row.startDay), LocalDate.ofEpochDay(row.endDay))
            } else {
                EventTime.Timed(Instant.ofEpochMilli(row.start), Instant.ofEpochMilli(row.end), row.zoneId)
            },
            color = colorOf(obj, row.eventColor),
            isRecurring = obj.recurring,
            readOnly = !obj.canModify || obj.invitation,
            hasConflict = obj.state == ObjectState.CONFLICT.name,
        )

    /**
     * The single entry of a matching object that has no row in the window: at the first start of the series (an old event, or a
     * series that begins beyond the window). An entry that starts and ends on whole local days counts as all-day.
     */
    private fun synthesized(obj: Obj, deviceZone: ZoneId): Occurrence? {
        val first = obj.firstStart ?: return null
        val start = Instant.ofEpochMilli(first)
        val end = Instant.ofEpochMilli(maxOf(obj.lastEnd ?: first, first))
        val startLocal = start.atZone(deviceZone)
        val endLocal = end.atZone(deviceZone)
        val wholeDays = startLocal.toLocalTime().toSecondOfDay() == 0 && endLocal.toLocalTime().toSecondOfDay() == 0 && end > start
        val time = if (wholeDays) {
            EventTime.AllDay(startLocal.toLocalDate(), endLocal.toLocalDate().minusDays(1))
        } else {
            EventTime.Timed(start, end, deviceZone.id)
        }
        return Occurrence(
            ref = OccurrenceRef(ObjectId(obj.id), ""),
            calendarId = CalendarId(obj.calendarId),
            title = obj.master.summary.orEmpty(),
            location = obj.master.location?.takeIf { it.isNotEmpty() },
            time = time,
            color = colorOf(obj, null),
            isRecurring = obj.recurring,
            readOnly = !obj.canModify || obj.invitation,
            hasConflict = obj.state == ObjectState.CONFLICT.name,
        )
    }

    private fun startMillis(o: Occurrence): Long = when (val t = o.time) {
        is EventTime.Timed -> t.start.toEpochMilli()
        is EventTime.AllDay -> t.start.atStartOfDay(zone()).toInstant().toEpochMilli()
    }

    private fun endMillis(o: Occurrence): Long = when (val t = o.time) {
        is EventTime.Timed -> t.end.toEpochMilli()
        is EventTime.AllDay -> t.endInclusive.plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli()
    }

    private companion object {
        const val CHUNK = 500
    }
}
