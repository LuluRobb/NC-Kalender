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

internal fun String.toQueueOp(): QueueOp = toEnumOr(QueueOp.PUT)

internal fun String.toConflictKind(): ConflictKind = toEnumOr(ConflictKind.MODIFIED_ON_SERVER)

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
    )

/**
 * One row of the range query as an [Occurrence].
 *
 * The table holds no time zone of the event, so [zoneId] is whatever the caller passes (the device zone for the
 * calendar views, which show every event in the device zone). A missing title becomes an empty text, an empty
 * location becomes null. The occurrence is read only when the calendar is read only (TE-14) or the object is an
 * invitation (14.1 Nr. 7).
 */
internal fun SelectInRange.toOccurrence(zoneId: String?): Occurrence =
    Occurrence(
        ref = OccurrenceRef(ObjectId(object_id), recurrence_key),
        calendarId = CalendarId(calendar_id),
        title = title.orEmpty(),
        location = location?.takeIf { it.isNotEmpty() },
        time = if (all_day) {
            EventTime.AllDay(LocalDate.ofEpochDay(start_day), LocalDate.ofEpochDay(end_day))
        } else {
            EventTime.Timed(Instant.ofEpochMilli(start_utc), Instant.ofEpochMilli(end_utc), zoneId)
        },
        color = color_override?.toArgb() ?: server_color?.toArgb() ?: CalendarPalette.colorFor(calendar_id),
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
