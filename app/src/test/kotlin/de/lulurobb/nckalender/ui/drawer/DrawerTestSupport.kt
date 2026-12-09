package de.lulurobb.nckalender.ui.drawer

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import java.time.Instant

/** A calendar for the drawer tests; [readOnly] takes all write rights away. */
internal fun testCalendar(
    id: Long,
    name: String,
    kind: CalendarKind = CalendarKind.OWN,
    share: ShareKind = if (kind == CalendarKind.OWN) ShareKind.NONE else ShareKind.USER,
    readOnly: Boolean = false,
    hidden: Boolean = false,
    order: Int = id.toInt(),
    color: Int = 0xFF2D6FD6.toInt(),
    serverColor: Int? = color,
    override: Int? = null,
) = CalendarInfo(
    id = CalendarId(id),
    displayName = name,
    color = override ?: color,
    serverColor = serverColor,
    colorOverride = override,
    kind = kind,
    shareKind = share,
    ownerName = null,
    rights = CalendarRights(canCreate = !readOnly, canModify = !readOnly, canDelete = !readOnly),
    components = setOf(ComponentType.VEVENT),
    hidden = hidden,
    order = order,
    isServerDefault = id == 1L,
)

/** A timed event detail on 9 December 2026 (UTC), for the conflict tests. */
internal fun testDetail(
    objectId: Long,
    title: String,
    startHour: Int = 10,
    endHour: Int = 11,
    location: String? = null,
): EventDetail = EventDetail(
    ref = OccurrenceRef(ObjectId(objectId), ""),
    calendarId = CalendarId(1),
    title = title,
    time = EventTime.Timed(
        Instant.parse("2026-12-09T%02d:00:00Z".format(startHour)),
        Instant.parse("2026-12-09T%02d:00:00Z".format(endHour)),
        "UTC",
    ),
    description = null,
    location = location,
    reminders = emptyList(),
    recurrence = RecurrenceInfo.None,
    canEdit = true,
    canDelete = true,
    isInvitation = false,
    hasConflict = true,
    uploadRejected = false,
)

/** Both versions changed. */
internal fun modifiedConflict(objectId: Long, mine: String = "Teamrunde", server: String = "Teamrunde (Server)") =
    ConflictView(ObjectId(objectId), mine = testDetail(objectId, mine), server = testDetail(objectId, server, startHour = 11, endHour = 12, location = "Raum 5"))

/** Deleted on the server. */
internal fun deletedOnServerConflict(objectId: Long, mine: String = "Elternabend") =
    ConflictView(ObjectId(objectId), mine = testDetail(objectId, mine), server = null)

/** The user deleted it, the server changed it. */
internal fun deletedLocallyConflict(objectId: Long, server: String = "Chorprobe") =
    ConflictView(ObjectId(objectId), mine = null, server = testDetail(objectId, server))
