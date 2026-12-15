package de.lulurobb.nckalender.ui.gallery

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette

/**
 * Synthetic data of the gallery: invented people and events, the server is an example.org host. Nothing here
 * comes from a real calendar or server.
 */
internal object FakeData {

    const val SERVER_HOST = "nextcloud.example.org"

    val account = AccountView(
        server = "https://$SERVER_HOST",
        loginName = "anna",
        displayName = "Anna Muster",
        state = AccountState.ACTIVE,
    )

    /** The accounts of the list under Einstellungen > Konten: [account] active, two more (one with an expired login). */
    val accountItems: List<AccountListItem> = listOf(
        AccountListItem(1, "https://$SERVER_HOST", "anna", "Anna Muster", active = true, authInvalid = false, userId = "anna"),
        AccountListItem(2, "https://work.example.org", "ben", "Ben Beispiel", active = false, authInvalid = false, userId = "ben"),
        AccountListItem(3, "https://club.example.org", "carla", null, active = false, authInvalid = true, userId = "carla"),
    )

    /** A calendar of the gallery: name, palette index, note ("nur lesen") and group heading. */
    data class DemoCalendar(val name: String, val color: Int, val note: String?, val group: String, val visible: Boolean = true)

    val demoCalendars: List<DemoCalendar> = listOf(
        DemoCalendar("Persönlich", CalendarPalette.colorAt(0), null, "Eigene Kalender"),
        DemoCalendar("Arbeit", CalendarPalette.colorAt(1), null, "Eigene Kalender"),
        DemoCalendar("Verein", CalendarPalette.colorAt(2), null, "Eigene Kalender", visible = false),
        DemoCalendar("Familie", CalendarPalette.colorAt(3), null, "Geteilt"),
        DemoCalendar("Ben Beispiel", CalendarPalette.colorAt(4), "nur lesen", "Geteilt"),
        DemoCalendar("Projektteam", CalendarPalette.colorAt(5), "nur lesen", "Gruppen"),
    )

    /** The same calendars as model objects, for the fake platform of the app root scenario. */
    val calendarInfos: List<CalendarInfo> = demoCalendars.mapIndexed { index, calendar ->
        val readOnly = calendar.note != null
        CalendarInfo(
            id = CalendarId(index + 1L),
            displayName = calendar.name,
            color = calendar.color,
            serverColor = calendar.color,
            kind = if (calendar.group == "Eigene Kalender") CalendarKind.OWN else CalendarKind.SHARED,
            shareKind = if (calendar.group == "Geteilt") ShareKind.USER else if (calendar.group == "Gruppen") ShareKind.GROUP else ShareKind.NONE,
            ownerName = null,
            rights = CalendarRights(canCreate = !readOnly, canModify = !readOnly, canDelete = !readOnly),
            components = setOf(ComponentType.VEVENT),
            hidden = !calendar.visible,
            order = index,
            isServerDefault = index == 0,
        )
    }

    /** A block of the backdrop that stands for an event of the week grid. */
    data class DemoEvent(val title: String, val detail: String, val column: Int, val startHour: Float, val hours: Float, val colorIndex: Int)

    val demoEvents: List<DemoEvent> = listOf(
        DemoEvent("Teamrunde", "09:00", 0, 9f, 1f, 1),
        DemoEvent("Zahnarzt", "10:30", 1, 10.5f, 1f, 0),
        DemoEvent("Mittagessen mit Anna Muster", "12:00", 2, 12f, 1.5f, 2),
        DemoEvent("Elternabend", "19:00", 0, 19f, 2f, 3),
        DemoEvent("Projektbesprechung", "14:00", 1, 14f, 2f, 4),
        DemoEvent("Chorprobe", "18:30", 2, 18.5f, 1.5f, 5),
        DemoEvent("Bahnfahrt Beispielstadt", "08:12", 1, 8.2f, 1.5f, 6),
        DemoEvent("Wochenplanung", "15:00", 0, 15f, 1f, 7),
        DemoEvent("Sport", "17:00", 1, 17f, 1.25f, 1),
        DemoEvent("Telefonat Ben Beispiel", "11:00", 0, 11f, 0.75f, 2),
        DemoEvent("Geburtstag Clara Test", "16:00", 2, 16f, 2f, 4),
    )
}
