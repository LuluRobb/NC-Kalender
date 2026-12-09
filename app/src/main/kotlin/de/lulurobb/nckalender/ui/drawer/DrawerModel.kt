package de.lulurobb.nckalender.ui.drawer

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.state.AppPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * The groups of the drawer (KA-07, DESIGN 5.6). Group shares cannot be told apart, so all shares are [SHARED]; subscriptions
 * (FR-04) have their own group.
 */
enum class DrawerGroupKind { OWN, SHARED, SUBSCRIPTIONS }

/** The account head of the drawer: initials for the avatar, the name and the server without scheme. */
data class DrawerAccount(val initials: String, val name: String, val server: String)

/** One calendar row (KA-01 to KA-03). [hasColorOverride] is true when the colour was changed on this device. */
data class DrawerCalendar(
    val id: CalendarId,
    val name: String,
    /** Effective colour (ARGB). */
    val color: Int,
    /** "nur lesen" (TE-14), derived from the rights and never from the name. */
    val readOnly: Boolean,
    /** KA-02, this device only. */
    val hidden: Boolean,
    val hasColorOverride: Boolean,
    /** FR-04: a subscription; the row says "Abonnement" instead of "nur lesen". */
    val subscription: Boolean = false,
    /** ER-08: the bell is shown (shared and group calendars only). */
    val canNotify: Boolean = false,
    /** ER-08: change notifications are on for this calendar (this device only, default off). */
    val notifyChanges: Boolean = false,
)

class DrawerGroup(val kind: DrawerGroupKind, val calendars: List<DrawerCalendar>)

/** What the drawer shows: the account head and the non-empty groups in the order own, shared. */
data class DrawerState(val account: DrawerAccount?, val groups: List<DrawerGroup>) {

    /** The calendar with [id] in any group, null when it is not listed (gone). */
    fun calendar(id: CalendarId): DrawerCalendar? = groups.firstNotNullOfOrNull { group -> group.calendars.firstOrNull { it.id == id } }
}

/**
 * Builds the drawer content from the platform state (KA-07): own calendars under "Eigene Kalender", every shared
 * calendar (user or group share, [CalendarInfo.shareKind] is not needed) under "Geteilt", subscriptions under
 * "Abonnements" (FR-04). Inside a group the order of the server counts ([CalendarInfo.order]), then the
 * name. Empty groups are left out.
 */
fun buildDrawerState(account: AccountView?, calendars: List<CalendarInfo>): DrawerState {
    val sorted = calendars.sortedWith(compareBy<CalendarInfo> { it.order }.thenBy { it.displayName.lowercase() })
    val groups = buildList {
        for (kind in DrawerGroupKind.entries) {
            val wanted = when (kind) {
                DrawerGroupKind.OWN -> CalendarKind.OWN
                DrawerGroupKind.SHARED -> CalendarKind.SHARED
                DrawerGroupKind.SUBSCRIPTIONS -> CalendarKind.SUBSCRIPTION
            }
            val rows = sorted.filter { it.kind == wanted }.map { it.toRow() }
            if (rows.isNotEmpty()) add(DrawerGroup(kind, rows))
        }
    }
    return DrawerState(account?.toHead(), groups)
}

private fun CalendarInfo.toRow() = DrawerCalendar(
    id = id,
    name = displayName,
    color = color,
    readOnly = rights.readOnly,
    subscription = kind == CalendarKind.SUBSCRIPTION,
    hidden = hidden,
    hasColorOverride = colorOverride != null,
    canNotify = kind == CalendarKind.SHARED,
    notifyChanges = notifyChanges,
)

private fun AccountView.toHead(): DrawerAccount {
    val name = displayName?.takeIf { it.isNotBlank() } ?: loginName
    return DrawerAccount(initialsOf(name), name, serverWithoutScheme(server))
}

/** Up to two capital letters: first letters of the first and the last word; "?" for an empty name. */
fun initialsOf(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when (words.size) {
        0 -> "?"
        1 -> words[0].take(1).uppercase()
        else -> (words.first().take(1) + words.last().take(1)).uppercase()
    }
}

/** "https://nextcloud.example.org/" becomes "nextcloud.example.org" (DESIGN 5.6 shows the host). */
fun serverWithoutScheme(server: String): String =
    server.trim().replace(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://"), "").trimEnd('/')

/**
 * State holder of the drawer (9.1, KA-01 to KA-03, KA-07). It reads account and calendars from the platform and
 * forwards the two device-local changes: show or hide (KA-02) and colour (KA-03). Hidden calendars are still synced.
 * The scope must outlive the screen.
 */
class DrawerModel(private val platform: AppPlatform, scope: CoroutineScope) {

    val state: StateFlow<DrawerState> = combine(platform.account, platform.calendars, ::buildDrawerState)
        .stateIn(scope, SharingStarted.Eagerly, buildDrawerState(platform.account.value, platform.calendars.value))

    /** The switch of a row: [visible] true shows the calendar in the views (KA-02). */
    fun setVisible(id: CalendarId, visible: Boolean) = platform.setCalendarHidden(id, !visible)

    /** The bell of a shared or group calendar (ER-08): [enabled] true switches the change notifications on. */
    fun setNotify(id: CalendarId, enabled: Boolean) = platform.setCalendarNotifyChanges(id, enabled)

    /** True if the system lets the app show notifications; the bell then needs no permission flow (ER-07, ER-08). */
    fun notificationsAllowed(): Boolean = platform.permissions.value.notificationsAllowed

    /** A colour of the colour sheet (KA-03); applies on this device only. */
    fun setColor(id: CalendarId, color: Int) = platform.setCalendarColor(id, color)

    /** Removes the colour of this device again: the colour of the server (or the palette) counts. */
    fun resetColor(id: CalendarId) = platform.setCalendarColor(id, null)
}
