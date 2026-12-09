package de.lulurobb.nckalender.core.event

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import de.lulurobb.nckalender.core.occurrence.OccurrenceMaterializer
import de.lulurobb.nckalender.core.store.LocalStore
import de.lulurobb.nckalender.core.store.ObjectContentUnavailableException
import de.lulurobb.nckalender.core.store.ObjectState
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.ical.event.EventContent
import de.lulurobb.nckalender.ical.event.EventReader
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.store.db.NcDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * What the views read (SY-03, 9.6): the occurrences of a time range as a flow, and the detail of one occurrence with the
 * rights of the user. Both work offline and only on the local database.
 *
 * - [occurrences] makes sure the expansion window covers the range before the query runs (5.3 rule 2), then follows
 *   every change of the result (a sync, a local edit, showing or hiding a calendar, KA-02). The flow holds no device
 *   zone: the zone of a timed occurrence is the zone of the event (TE-12).
 * - [detail] and [observeDetail] read the raw text of the object and parse it, so everything the form needs is there (title,
 *   description, location, reminders, recurrence). Edit and delete rights come from the calendar (TE-14) and are
 *   revoked for an invitation (14.1 Nr. 7). The detail does not depend on the occurrence row: an occurrence far outside the
 *   window can be opened, too.
 *
 * Methods that block are `suspend` and switch to the IO dispatcher of the store.
 */
class EventQueries(
    private val store: LocalStore,
    private val materializer: OccurrenceMaterializer,
    private val reader: EventReader,
    private val time: TimeSource,
) {
    private val database: NcDatabase get() = store.database

    /**
     * The occurrences of the visible calendars that overlap [from, to) (AN-04, AN-12, AN-15, WH-06, WH-07), sorted for display
     * (all-day first, then by start). Extends the window first if the range lies outside; emits again whenever the result
     * changes. A far away range (scrolled to 2031) works as well as the current month.
     */
    fun occurrences(from: Instant, to: Instant): Flow<List<Occurrence>> =
        flow {
            withContext(store.ioDispatcher) { materializer.ensureCovered(from, to) }
            emitAll(store.observeOccurrences(from, to))
        }

    /** The same as [occurrences], read once. */
    suspend fun occurrencesOnce(from: Instant, to: Instant): List<Occurrence> =
        withContext(store.ioDispatcher) {
            materializer.ensureCovered(from, to)
            store.occurrences(from, to)
        }

    /**
     * The detail of one occurrence, or null if it does not exist (object gone or deleted, unknown key, cancelled, not an
     * event, text unreadable).
     */
    suspend fun detail(ref: OccurrenceRef): EventDetail? = withContext(store.ioDispatcher) { load(ref) }

    /**
     * The detail as a flow: emits now and again when the object, its occurrences or a calendar (rights) changed, but only if
     * the detail itself is different. Null when the occurrence disappears (for example after a delete or a sync).
     */
    fun observeDetail(ref: OccurrenceRef): Flow<EventDetail?> =
        combine(
            database.occurrenceQueries.selectOccurrence(ref.objectId.value, ref.recurrenceKey).asFlow().mapToOneOrNull(store.ioDispatcher),
            database.calendarQueries.selectAllCalendars().asFlow().mapToList(store.ioDispatcher),
        ) { _, _ -> }
            .map { withContext(store.ioDispatcher) { load(ref) } }
            .distinctUntilChanged()

    // ---- reading ----

    private class Snapshot(
        val calendar: CalendarInfo,
        val state: ObjectState,
        val text: String,
        val addresses: List<String>,
        val zone: ZoneId,
    )

    private fun snapshot(ref: OccurrenceRef): Snapshot? =
        store.transaction {
            val obj = store.storedObject(ref.objectId)
            val calendar = obj?.let { store.calendar(it.calendarId) }
            val text = if (obj == null || obj.deleted || obj.component != ComponentType.VEVENT) {
                null
            } else {
                try {
                    store.objectContent(ref.objectId)
                } catch (_: ObjectContentUnavailableException) {
                    null
                }
            }
            if (obj == null || calendar == null || text == null) {
                null
            } else {
                val addresses = database.accountQueries.selectAccount().executeAsOneOrNull()?.user_addresses.orEmpty()
                    .lines().map { it.trim() }.filter { it.isNotEmpty() }
                Snapshot(calendar, obj.state, text, addresses, materializer.window()?.zone ?: time.zone())
            }
        }

    private fun load(ref: OccurrenceRef): EventDetail? {
        val snapshot = snapshot(ref) ?: return null
        return try {
            val document = IcsParser.parse(snapshot.text)
            val parsed = reader.parse(document, snapshot.zone) ?: return null
            if (reader.isCancelled(parsed.master)) return null
            val spec = reader.occurrence(parsed, ref.recurrenceKey, snapshot.zone) ?: return null
            if (reader.isCancelled(spec.source)) return null
            var content = reader.content(parsed, spec.source, spec.time, snapshot.zone, snapshot.addresses)
            if (spec.isOverride) content = inheritMissing(content, spec.source, parsed.master)
            content.toDetail(
                ref = ref,
                calendarId = snapshot.calendar.id,
                calendarCanModify = snapshot.calendar.rights.canModify,
                calendarCanDelete = snapshot.calendar.rights.canDelete,
                hasConflict = snapshot.state == ObjectState.CONFLICT,
                uploadRejected = snapshot.state == ObjectState.REJECTED,
            )
        } catch (_: Exception) {
            // Unreadable text: no detail. A broken object never breaks the screen (SY-03).
            null
        }
    }

    /**
     * An override that has no SUMMARY, LOCATION or DESCRIPTION of its own shows the one of the master, as the list does
     * (the materializer stores NULL for such a field, and the query then takes the object's text).
     */
    private fun inheritMissing(content: EventContent, override: IcsComponent, master: IcsComponent): EventContent =
        content.copy(
            title = if (override.property("SUMMARY") == null) master.property("SUMMARY")?.text().orEmpty() else content.title,
            description = if (override.property("DESCRIPTION") == null) master.property("DESCRIPTION")?.text()?.takeIf { it.isNotEmpty() } else content.description,
            location = if (override.property("LOCATION") == null) master.property("LOCATION")?.text()?.takeIf { it.isNotEmpty() } else content.location,
        )
}
