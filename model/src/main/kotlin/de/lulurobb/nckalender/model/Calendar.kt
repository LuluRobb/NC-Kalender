package de.lulurobb.nckalender.model

/** Component type of a calendar object. */
enum class ComponentType { VEVENT, VTODO, VJOURNAL, OTHER }

/** Where a calendar comes from. Subscriptions are shown from stage 2 on (FR-04). */
enum class CalendarKind { OWN, SHARED, SUBSCRIPTION }

/**
 * How a SHARED calendar reached the user. UNKNOWN until the server shows a reliable signal (KA-07);
 * NONE for own calendars.
 */
enum class ShareKind { NONE, UNKNOWN, USER, GROUP }

/** Derived from DAV:current-user-privilege-set, never from names (TE-14). */
data class CalendarRights(val canCreate: Boolean, val canModify: Boolean, val canDelete: Boolean) {
    val readOnly: Boolean get() = !canCreate && !canModify && !canDelete
}

/** A calendar as the UI shows it (KA-01 to KA-03, KA-07). */
data class CalendarInfo(
    val id: CalendarId,
    val displayName: String,
    /** Effective ARGB: the server colour, else the palette colour of the calendar (never a device colour). */
    val color: Int,
    val serverColor: Int?,
    val kind: CalendarKind,
    /** KA-07. */
    val shareKind: ShareKind,
    val ownerName: String?,
    val rights: CalendarRights,
    val components: Set<ComponentType>,
    /** KA-02, this device only. */
    val hidden: Boolean,
    val order: Int,
    /** TE-15. */
    val isServerDefault: Boolean,
    /** ER-08: notify after a sync when someone else changed an event here; this device only, default off. */
    val notifyChanges: Boolean = false,
    /** FR-04: the subscribed ICS address of a [CalendarKind.SUBSCRIPTION], null for other calendars or when unknown. */
    val subscriptionSource: String? = null,
    /** FR-04: when the events of this calendar were last brought up to date by a sync, null if never. */
    val lastSyncedAt: java.time.Instant? = null,
    /**
     * FR-04: the events of this calendar are synced. False for a subscription whose cached copy the server does not serve
     * right now (its stored events stay) and for task-only lists.
     */
    val syncEnabled: Boolean = true,
)

/**
 * True if the colour of a calendar can be changed from the app (KA-03). The colour is always the one the server gives; a
 * change is a PROPPATCH of `calendar-color`. The Nextcloud server was checked (servercheck b2, b11, b12, b14):
 * - an own calendar with write rights takes it;
 * - a shared calendar takes it for the user, read only or not, for a user share and for a group share (the colour is per user
 *   on the server, the owner keeps theirs; the app stores [ShareKind.UNKNOWN] for all of them, so no share kind is asked);
 * - a subscription takes it as well (the request goes without the caching header);
 * - a system calendar (own, without write rights, e.g. contact birthdays) is not changeable by decision.
 */
fun colorChangeable(kind: CalendarKind, rights: CalendarRights): Boolean = when (kind) {
    CalendarKind.OWN -> !rights.readOnly
    CalendarKind.SHARED, CalendarKind.SUBSCRIPTION -> true
}

/** True if the colour of this calendar can be changed from the app ([colorChangeable]). */
val CalendarInfo.colorChangeable: Boolean
    get() = colorChangeable(kind, rights)
