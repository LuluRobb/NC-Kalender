package de.lulurobb.nckalender.core.store

import de.lulurobb.nckalender.core.calendar.CalendarPalette
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.event.EventColors
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.store.db.Account
import de.lulurobb.nckalender.store.db.Calendar
import de.lulurobb.nckalender.store.db.SelectInRange
import de.lulurobb.nckalender.store.db.SelectObjectById
import java.time.Instant
import java.time.LocalDate
import de.lulurobb.nckalender.store.db.Notice as NoticeRow

// Mapping between the text and number columns of :store and the types of :model (3.3). :store knows no :model
// type, so the enums and ids are converted here. Unknown text from the database never crashes a list: it falls
// back to a harmless value (documented per function), except object states, which only this module writes.

private const val OPAQUE: Int = 0xFF000000.toInt()

/** The stored colour (ARGB in a 64 bit column) as an opaque Android style ARGB int. */
internal fun Long.toArgb(): Int = toInt() or OPAQUE

/** An ARGB int as the value stored in `color_override`: opaque, no sign extension. */
internal fun Int.toStoredColor(): Long = (this or OPAQUE).toLong() and 0xFFFFFFFFL

private inline fun <reified E : Enum<E>> String.toEnumOr(default: E): E =
    enumValues<E>().firstOrNull { it.name == this } ?: default

/** Unknown component text counts as [ComponentType.OTHER]. */
internal fun String.toComponentType(): ComponentType = toEnumOr(ComponentType.OTHER)

/** Unknown state text is a programming error (only this module writes the column), so it fails loudly. */
internal fun String.toObjectState(): ObjectState =
    enumValues<ObjectState>().firstOrNull { it.name == this }
        ?: throw IllegalStateException("Unknown object state in the database")

/** Like object states, queue operations and conflict kinds are written only by this module: unknown text fails loudly. */
internal fun String.toQueueOp(): QueueOp =
    enumValues<QueueOp>().firstOrNull { it.name == this } ?: throw IllegalStateException("Unknown queue operation in the database")

internal fun String.toConflictKind(): ConflictKind =
    enumValues<ConflictKind>().firstOrNull { it.name == this } ?: throw IllegalStateException("Unknown conflict kind in the database")

/**
 * `"VEVENT,VTODO"` as a set. An empty text means "all components allowed" (RFC 4791, 5.2) and gives every
 * type except [ComponentType.OTHER]. Unknown names are skipped.
 */
internal fun parseComponents(text: String): Set<ComponentType> {
    val named = text.split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapNotNull { name -> ComponentType.entries.firstOrNull { it.name == name } }
        .toSet()
    return if (text.isBlank()) ComponentType.entries.filter { it != ComponentType.OTHER }.toSet() else named
}

/** Compares collection paths ignoring a trailing slash (the default calendar href comes from a different request). */
internal fun sameCollection(a: String?, b: String?): Boolean =
    a != null && b != null && a.trimEnd('/') == b.trimEnd('/')

/**
 * KA-01, KA-03, KA-07, TE-14, TE-15: a calendar row as the UI shows it. The colour is the override, else the
 * server colour, else the palette colour of the calendar.
 *
 * @param defaultCalendarHref `account.default_calendar_href`, marks [CalendarInfo.isServerDefault].
 */
internal fun Calendar.toInfo(defaultCalendarHref: String?): CalendarInfo =
    CalendarInfo(
        id = CalendarId(id),
        displayName = display_name,
        color = color_override?.toArgb() ?: server_color?.toArgb() ?: CalendarPalette.colorFor(id),
        serverColor = server_color?.toArgb(),
        colorOverride = color_override?.toArgb(),
        kind = kind.toEnumOr(CalendarKind.OWN),
        shareKind = share_kind.toEnumOr(ShareKind.NONE),
        ownerName = owner_display_name,
        rights = CalendarRights(canCreate = can_create, canModify = can_modify, canDelete = can_delete),
        components = parseComponents(components),
        hidden = hidden,
        order = sort_order.toInt(),
        isServerDefault = sameCollection(href, defaultCalendarHref),
        notifyChanges = notify_changes,
        subscriptionSource = subscription_source,
        lastSyncedAt = last_synced_at?.let(java.time.Instant::ofEpochMilli),
        syncEnabled = sync_enabled,
    )

/**
 * The colour a view shows for an occurrence (TE-05): the own colour of the event as the nearest palette colour, else the calendar colour
 * (device choice, server colour, palette fallback). The one place for every list that maps rows to [Occurrence] (range query, search).
 */
internal fun occurrenceColor(eventColor: String?, colorOverride: Long?, serverColor: Long?, calendarId: Long): Int =
    EventColors.displayArgb(eventColor) ?: colorOverride?.toArgb() ?: serverColor?.toArgb() ?: CalendarPalette.colorFor(calendarId)

/**
 * One row of the range query as an [Occurrence].
 *
 * The zone of a timed occurrence is `occurrence.zone_id`: null for a floating time, otherwise the zone of the event (TE-12).
 * It is never replaced by the device zone, because the gesture code passes it back with a change (TE-13).
 * A missing title becomes an empty text, an empty location becomes null. The occurrence is read only when the calendar is read only (TE-14) or the object is an
 * invitation (14.1 Nr. 7).
 */
internal fun SelectInRange.toOccurrence(): Occurrence =
    Occurrence(
        ref = OccurrenceRef(ObjectId(object_id), recurrence_key),
        calendarId = CalendarId(calendar_id),
        title = title.orEmpty(),
        location = location?.takeIf { it.isNotEmpty() },
        time = if (all_day) {
            EventTime.AllDay(LocalDate.ofEpochDay(start_day), LocalDate.ofEpochDay(end_day))
        } else {
            EventTime.Timed(Instant.ofEpochMilli(start_utc), Instant.ofEpochMilli(end_utc), zone_id)
        },
        color = occurrenceColor(event_color, color_override, server_color, calendar_id),
        isRecurring = is_recurring,
        readOnly = !can_modify || is_invitation,
        hasConflict = state == ObjectState.CONFLICT.name,
    )

internal fun SelectObjectById.toStoredObject(): StoredObject =
    StoredObject(
        id = ObjectId(id),
        calendarId = CalendarId(calendar_id),
        href = href,
        uid = uid,
        component = component.toComponentType(),
        etag = etag,
        state = state.toObjectState(),
        deleted = deleted,
        everSent = ever_sent,
        localVersion = local_version,
        rejectStatus = reject_status?.toInt(),
        derived = ObjectDerived(
            summary = summary,
            location = location,
            description = description,
            isRecurring = is_recurring,
            isInvitation = is_invitation,
            firstStartUtc = first_start_utc,
            lastEndUtc = last_end_utc,
        ),
        suppressScheduling = suppress_scheduling,
        updatedAt = Instant.ofEpochMilli(updated_at),
        largeContent = ics_file != null,
    )

/** Unknown notice kinds are skipped by the caller (null). */
internal fun NoticeRow.toNotice(): Notice? {
    val noticeKind = NoticeKind.entries.firstOrNull { it.name == kind } ?: return null
    return Notice(
        id = id,
        kind = noticeKind,
        calendarName = calendar_name,
        eventTitle = event_title,
        count = count.toInt(),
        createdAt = Instant.ofEpochMilli(created_at),
        snackbarShown = snackbar_shown,
        acknowledged = acknowledged,
    )
}

/** Unknown problem text means no known problem (null). */
internal fun String?.toSyncProblem(): SyncProblem? = this?.let { name -> SyncProblem.entries.firstOrNull { it.name == name } }

/** An unknown account state counts as [AccountState.AUTH_INVALID], the cautious reading (KO-04). */
internal fun Account.toView(): AccountView =
    AccountView(
        server = server_url,
        loginName = login_name,
        displayName = display_name,
        state = AccountState.entries.firstOrNull { it.name == state } ?: AccountState.AUTH_INVALID,
    )
