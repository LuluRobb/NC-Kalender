package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.CalendarShare
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.ShareeCandidate
import de.lulurobb.nckalender.model.ShareeType
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.calendars.AddSubscriptionRoute
import de.lulurobb.nckalender.ui.calendars.AddSubscriptionScreen
import de.lulurobb.nckalender.ui.calendars.CalendarAdminModel
import de.lulurobb.nckalender.ui.calendars.CalendarSettingsRoute
import de.lulurobb.nckalender.ui.calendars.ShareModel
import de.lulurobb.nckalender.ui.calendars.autoSubscriptionName
import de.lulurobb.nckalender.ui.calendars.ShareSearchRoute
import de.lulurobb.nckalender.ui.calendars.SharesRoute
import de.lulurobb.nckalender.ui.calendars.shareAccessSheet
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.drawer.DrawerContent
import de.lulurobb.nckalender.ui.drawer.DrawerModel
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette

/**
 * Gallery scenarios of S2-5 (FR-01, FR-02, FR-04, FR-05): "Freigaben" with users and groups, the empty and the offline list,
 * the rights sheet, "Teilen mit" with hits, the subscription settings, "Abonnement hinzufügen" and the drawer with the group
 * "Abonnements". All run through the real `AppRoot`, `AppController`, drawer, [CalendarAdminModel] and [ShareModel] on a
 * [FakeAppPlatform], so tapping works (the fake answers DONE unless a scenario says otherwise).
 */
internal object SharingScenarios {

    private val ben = CalendarShare("principal:principals/users/ben", "Ben Beispiel", ShareeType.USER, readWrite = true)
    private val family = CalendarShare("principal:principals/groups/familie", "Familie", ShareeType.GROUP, readWrite = false)
    private val team = CalendarShare("principal:principals/circles/abc", "Vorstand", ShareeType.OTHER, readWrite = false)
    /** The hits of the fake server; without the signed-in user (Anna Muster), whom the real search leaves out. */
    private val people = listOf(
        ShareeCandidate("principal:principals/users/jana", "Jana Neumann", ShareeType.USER, "jana@example.org"),
        ShareeCandidate("principal:principals/users/hannah", "Hannah Test", ShareeType.USER, null),
        ShareeCandidate("principal:principals/groups/mannschaft", "Mannschaft", ShareeType.GROUP, null),
    )

    /** A subscription with an address (FR-04). */
    val holidays = CalendarInfo(
        id = CalendarId(7), displayName = "Schulferien Niedersachsen", color = CalendarPalette.colorAt(6), serverColor = CalendarPalette.colorAt(6),
        kind = CalendarKind.SUBSCRIPTION, shareKind = ShareKind.NONE, ownerName = null,
        rights = CalendarRights(canCreate = false, canModify = false, canDelete = false), components = setOf(ComponentType.VEVENT),
        hidden = false, order = 7, isServerDefault = false, subscriptionSource = "https://ics.example.org/ferien/niedersachsen.ics",
        lastSyncedAt = java.time.Instant.parse("2026-12-09T13:05:00Z"),
    )

    /** The contact birthdays: an own calendar without write rights (S2-3 review). */
    val birthdays = holidays.copy(
        id = CalendarId(8), displayName = "Geburtstage von Kontakten", kind = CalendarKind.OWN, subscriptionSource = null,
        lastSyncedAt = null, order = 8,
    )

    val all: List<Scenario> = listOf(
        Scenario("shares-list", "Teilen und Abonnements", "Freigaben: Nutzer mit Lesen und Schreiben, Gruppe nur lesen, Team (nur im Webkalender)") {
            SharingHost(prepare = { sharesByCalendar[CalendarId(1)] = listOf(ben, family, team) }) { _, _ -> openShares(CalendarId(1)) }
        },
        Scenario("shares-empty", "Teilen und Abonnements", "Freigaben: noch mit niemandem geteilt") {
            SharingHost { _, _ -> openShares(CalendarId(1)) }
        },
        Scenario("shares-offline", "Teilen und Abonnements", "Freigaben ohne Verbindung (KA-06)") {
            SharingHost(prepare = { calendarActionResult = CalendarActionResult.OFFLINE }) { _, _ -> openShares(CalendarId(1)) }
        },
        Scenario("shares-access-sheet", "Teilen und Abonnements", "Berechtigung ändern oder Freigabe entfernen (Sheet)") {
            val title = stringResource(R.string.shares_access_title)
            SharingHost(prepare = { sharesByCalendar[CalendarId(1)] = listOf(ben, family) }) { shares, _ ->
                openShares(CalendarId(1))
                showSheet(shareAccessSheet(shares, CalendarId(1), family, title, ::closeSheet))
            }
        },
        Scenario("share-search", "Teilen und Abonnements", "Teilen mit: Suche nach \"an\" mit Nutzern und Gruppe") {
            SharingHost(prepare = { shareeDirectory = people }) { shares, _ ->
                openShares(CalendarId(1))
                openShareSearch(CalendarId(1))
                shares.onQuery(CalendarId(1), "an")
            }
        },
        Scenario("share-search-short", "Teilen und Abonnements", "Teilen mit: Hinweis bei weniger als zwei Zeichen") {
            SharingHost(prepare = { shareeDirectory = people }) { _, _ -> openShareSearch(CalendarId(1)) }
        },
        Scenario("calendar-settings-shares", "Teilen und Abonnements", "Kalender-Einstellungen mit Eintrag \"Freigaben\"") {
            SharingHost { _, _ -> openCalendarSettings(CalendarId(1)) }
        },
        Scenario("subscription-settings", "Teilen und Abonnements", "Kalender-Einstellungen eines Abonnements") {
            SharingHost { _, _ -> openCalendarSettings(holidays.id) }
        },
        Scenario("subscription-settings-unavailable", "Teilen und Abonnements", "Abonnement: Server liefert die Termine gerade nicht") {
            SharingHost(prepare = { calendars.value = calendars.value.map { if (it.id == holidays.id) it.copy(syncEnabled = false) else it } }) { _, _ ->
                openCalendarSettings(holidays.id)
            }
        },
        Scenario("calendar-settings-system", "Teilen und Abonnements", "Kalender-Einstellungen: Systemkalender Geburtstage (eigener Kalender nur lesen, kein Abschnitt Farbe)") {
            SharingHost { _, _ -> openCalendarSettings(birthdays.id) }
        },
        Scenario("subscription-remove-confirm", "Teilen und Abonnements", "Abonnement entfernen?") {
            SharingHost { _, admin ->
                openCalendarSettings(holidays.id)
                admin.requestRemoveSubscription(holidays.id)
            }
        },
        Scenario("subscription-add", "Teilen und Abonnements", "Abonnement hinzufügen (Vollbilddialog)") {
            SharingHost { _, _ -> openAddSubscription() }
        },
        Scenario("subscription-add-filled", "Teilen und Abonnements", "Abonnement hinzufügen: Adresse eingetragen, Name aus der Adresse") {
            val address = "https://ics.example.org/ferien/Schulferien_Niedersachsen.ics"
            AddSubscriptionScreen(
                address = address,
                // As the route does it while typing: the name from the address as real text.
                name = autoSubscriptionName("", address, ""),
                color = CalendarPalette.colorAt(6),
                busy = false,
                onAddress = {}, onName = {}, onColor = {}, onClose = {}, onAdd = {},
            )
        },
        Scenario("subscription-add-invalid", "Teilen und Abonnements", "Abonnement hinzufügen: Adresse nicht verwendbar") {
            AddSubscriptionScreen(
                address = "ics.example.org/ferien liste.ics",
                name = "Ferien",
                color = CalendarPalette.colorAt(2),
                busy = false,
                onAddress = {}, onName = {}, onColor = {}, onClose = {}, onAdd = {},
            )
        },
        Scenario("drawer-subscriptions", "Teilen und Abonnements", "Seitenleiste mit Gruppe \"Abonnements\" und \"Abonnement hinzufügen\"") {
            SharingHost { _, _ -> openDrawer() }
        },
    )
}

/**
 * `AppRoot` with the drawer and the sharing and subscription routes on a [FakeAppPlatform] with the demo calendars plus one
 * subscription. [prepare] sets the platform up, [start] runs once after the first frame.
 */
@Composable
private fun SharingHost(prepare: FakeAppPlatform.() -> Unit = {}, start: AppController.(ShareModel, CalendarAdminModel) -> Unit) {
    val scope = rememberCoroutineScope()
    val parts = remember {
        val platform = FakeAppPlatform().apply {
            account.value = FakeData.account
            calendars.value = FakeData.calendarInfos + SharingScenarios.holidays + SharingScenarios.birthdays
            prepare()
        }
        val controller = AppController(platform, scope)
        object {
            val controller = controller
            val drawer = DrawerModel(platform, scope)
            val admin = CalendarAdminModel(platform, controller, scope)
            val shares = ShareModel(platform, controller, scope, debounceMillis = 0)
        }
    }
    LaunchedEffect(Unit) { parts.controller.start(parts.shares, parts.admin) }
    val controller = parts.controller
    AppRoot(controller, drawerContent = { DrawerContent(parts.drawer, controller, onImportFile = {}) }) { route ->
        when (route) {
            is AppRoute.CalendarSettings -> CalendarSettingsRoute(route.id, parts.admin, controller)
            is AppRoute.Shares -> SharesRoute(route.id, parts.shares, parts.admin, controller)
            is AppRoute.ShareSearch -> ShareSearchRoute(route.id, parts.shares, controller)
            AppRoute.AddSubscription -> AddSubscriptionRoute(parts.admin, controller)
            is AppRoute.Main -> Box(Modifier.fillMaxSize()) {
                DemoBackdrop(Modifier.fillMaxSize(), topPadding = 140.dp, bottomPadding = 60.dp)
                NcTopBar(
                    title = "Dezember 2026",
                    navigation = NavAction(NcIcons.Menu, "Menü", controller::openDrawer),
                    separator = true,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
            else -> Unit
        }
    }
}
