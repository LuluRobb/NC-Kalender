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
import de.lulurobb.nckalender.ical.event.EventSharing
import de.lulurobb.nckalender.ical.text.IcsComponent
import de.lulurobb.nckalender.ical.text.IcsParser
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.LocationSuggestions
import de.lulurobb.nckalender.model.event.LocationUse
import de.lulurobb.nckalender.store.db.NcDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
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
 *   revoked for an invitation (14.1 Nr. 7). The detail lists the organizer and the attendees with their answers (TN-02); an invitation that
 *   the user can answer has `canAnswer` (TN-03: writable calendar, not an imported foreign invitation). The detail does not depend on the occurrence row: an occurrence far outside the
 *   window can be opened, too.
 *
 * [occurrencesIncomplete] tells the detail screen that rows of the object may be missing (the expander's limits, 5.3).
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
            cover(from, to)
            emitAll(store.observeOccurrences(from, to))
        }

    /** The same as [occurrences], read once. */
    suspend fun occurrencesOnce(from: Instant, to: Instant): List<Occurrence> {
        cover(from, to)
        return withContext(store.ioDispatcher) { store.occurrences(from, to) }
    }

    /**
     * Extends the window for the range (step by step, each step its own transaction; a cancelled collector stops after the
     * current step). A failure of the extension (not a cancellation) never kills the view: the rows that are there are
     * shown, the objects that could not be expanded are marked incomplete (see [occurrencesIncomplete]).
     */
    private suspend fun cover(from: Instant, to: Instant) {
        try {
            withContext(store.ioDispatcher) { materializer.ensureCovered(from, to) { isActive } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The current rows are emitted.
        }
    }

    /**
     * True if rows of this object may be missing in the materialized window (the expander reported a truncated, timed out
     * or invalid expansion, or the object could not be expanded): the detail screen shows a hint. False for an unknown object.
     * [EventDetail] has no field for it, so it is read here.
     */
    suspend fun occurrencesIncomplete(objectId: ObjectId): Boolean =
        withContext(store.ioDispatcher) {
            database.calendarObjectQueries.selectOccurrencesIncomplete(objectId.value).executeAsOneOrNull() ?: false
        }

    /** The same as [occurrencesIncomplete] as a flow: emits now and again when the marker changes. */
    fun observeOccurrencesIncomplete(objectId: ObjectId): Flow<Boolean> =
        database.calendarObjectQueries.selectOccurrencesIncomplete(objectId.value).asFlow().mapToOneOrNull(store.ioDispatcher)
            .map { it ?: false }
            .distinctUntilChanged()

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
        val suppressScheduling: Boolean,
    )

    /**
     * Plain reads, no transaction: a detail read must not take the write lock on every related write (m11). A write between
     * two reads can only give a mixed snapshot for one emission; the next change re-emits.
     */
    private fun snapshot(ref: OccurrenceRef): Snapshot? {
        val obj = store.storedObject(ref.objectId) ?: return null
        val calendar = store.calendar(obj.calendarId) ?: return null
        if (obj.deleted || obj.component != ComponentType.VEVENT) return null
        val text: String? = try {
            store.objectContent(ref.objectId)
        } catch (_: ObjectContentUnavailableException) {
            null
        }
        if (text == null) return null
        val addresses = database.accountQueries.selectAccount().executeAsOneOrNull()?.user_addresses.orEmpty()
            .lines().map { it.trim() }.filter { it.isNotEmpty() }
        return Snapshot(calendar, obj.state, text, addresses, materializer.window()?.zone ?: time.zone(), obj.suppressScheduling)
    }

    private fun load(ref: OccurrenceRef): EventDetail? {
        return try {
            val snapshot = snapshot(ref) ?: return null
            val document = IcsParser.parse(snapshot.text)
            val parsed = reader.parse(document, snapshot.zone) ?: return null
            if (reader.isCancelled(parsed.master)) return null
            val spec = reader.occurrence(parsed, ref.recurrenceKey, snapshot.zone) ?: return null
            if (reader.isCancelled(spec.source)) return null
            var content = reader.content(parsed, spec.source, spec.time, snapshot.zone, snapshot.addresses)
            if (spec.source !== parsed.master) content = inheritMissing(content, spec.source, parsed.master)
            content.toDetail(
                ref = ref,
                calendarId = snapshot.calendar.id,
                calendarCanModify = snapshot.calendar.rights.canModify,
                calendarCanDelete = snapshot.calendar.rights.canDelete,
                hasConflict = snapshot.state == ObjectState.CONFLICT,
                uploadRejected = snapshot.state == ObjectState.REJECTED,
            ).let { detail ->
                if (detail.isInvitation) {
                    // TN-03: answering needs a writable calendar and an organizer the server's scheduling reaches (not an imported invitation).
                    val canAnswer = detail.ownAnswer != null && snapshot.calendar.rights.canModify && !snapshot.suppressScheduling
                    detail.copy(organizerName = organizerName(spec.source, parsed.master), canAnswer = canAnswer)
                } else {
                    detail
                }
            }
        } catch (_: Exception) {
            // Unreadable text: no detail. A broken object never breaks the screen (SY-03).
            null
        }
    }

    /**
     * The location suggestions for [input] (TE-04): locations of stored events, ranked by [LocationSuggestions]. Local only. Empty for a blank input.
     */
    suspend fun locationSuggestions(input: String): List<String> =
        if (input.isBlank()) {
            emptyList()
        } else {
            withContext(store.ioDispatcher) {
                val uses = database.calendarObjectQueries.selectLocationUses().executeAsList()
                    .map { LocationUse(it.location.orEmpty(), it.uses.toInt(), it.latest ?: 0L) }
                LocationSuggestions.suggest(input, uses)
            }
        }

    /**
     * The text of the object of [ref] as a file to share (TE-10, [EventSharing]), or null if the event is not there or unreadable.
     */
    suspend fun shareIcs(ref: OccurrenceRef): String? =
        withContext(store.ioDispatcher) {
            val obj = store.storedObject(ref.objectId)
            if (obj == null || obj.deleted || obj.component != ComponentType.VEVENT) {
                null
            } else {
                try {
                    store.objectContent(ref.objectId)?.let { EventSharing.icsFor(it) }
                } catch (_: ObjectContentUnavailableException) {
                    null
                }
            }
        }

    /** The organizer of an invitation as the detail names it: the `CN`, else the address without `mailto:` (null if there is none). */
    private fun organizerName(event: IcsComponent, master: IcsComponent): String? {
        val organizer = event.property("ORGANIZER") ?: master.property("ORGANIZER") ?: return null
        val name = organizer.paramValue("CN")?.trim()?.removeSurrounding("\"")?.trim()
        if (!name.isNullOrEmpty()) return name
        val address = organizer.value.trim().let { if (it.startsWith("mailto:", ignoreCase = true)) it.substring(MAILTO.length) else it }
        return address.ifEmpty { null }
    }

    /**
     * A component other than the master (an override, a range override that moved the instance, a standalone override) that
     * has no SUMMARY, LOCATION or DESCRIPTION of its own shows the one of the master, as the list does (the materializer
     * stores NULL for such a field, and the query then takes the object's text).
     */
    private fun inheritMissing(content: EventContent, override: IcsComponent, master: IcsComponent): EventContent =
        content.copy(
            title = if (override.property("SUMMARY") == null) master.property("SUMMARY")?.text().orEmpty() else content.title,
            description = if (override.property("DESCRIPTION") == null) master.property("DESCRIPTION")?.text()?.takeIf { it.isNotEmpty() } else content.description,
            location = if (override.property("LOCATION") == null) master.property("LOCATION")?.text()?.takeIf { it.isNotEmpty() } else content.location,
            color = if (override.property("COLOR") == null) master.property("COLOR")?.value?.trim()?.takeIf { it.isNotEmpty() } else content.color,
            visibility = if (override.property("CLASS") == null) EventVisibility.fromIcs(master.property("CLASS")?.value) else content.visibility,
        )

    private companion object {
        const val MAILTO = "mailto:"
    }
}
