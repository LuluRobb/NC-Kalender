package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.calendars.CalendarAdminModel
import de.lulurobb.nckalender.ui.calendars.CalendarPrompt
import de.lulurobb.nckalender.ui.calendars.CalendarSettingsRoute
import de.lulurobb.nckalender.ui.calendars.ColorPickerDialog
import de.lulurobb.nckalender.ui.calendars.NewCalendarRoute
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.drawer.DrawerContent
import de.lulurobb.nckalender.ui.drawer.DrawerModel
import de.lulurobb.nckalender.ui.icons.NcIcons
import kotlinx.coroutines.CompletableDeferred

/**
 * Gallery scenarios of S2-3 (KA-04 to KA-08): calendar settings of an own and of a shared calendar, "Neuer Kalender", the
 * delete question with lost changes, the offline message and the busy state. All run through the real `AppRoot`,
 * `AppController`, drawer and [CalendarAdminModel] on a [FakeAppPlatform], so tapping works (the drawer entry and the
 * calendar names open the screens; the fake answers DONE unless a scenario says otherwise).
 */
internal object CalendarAdminScenarios {

    val all: List<Scenario> = listOf(
        Scenario("calendar-settings-own", "Kalenderverwaltung", "Kalender-Einstellungen: eigener Kalender, Serverfarbe außerhalb der Palette (Kreis Eigene Farbe gewählt)") {
            AdminHost(prepare = { setServerColorOf(CalendarId(1), CUSTOM_DEMO_COLOR) }) { _ ->
                openCalendarSettings(CalendarId(1))
            }
        },
        Scenario("calendar-color-picker", "Kalenderverwaltung", "Eigene Farbe: Farbwähler (Dialog mit Vorschau, drei Reglern und Hex-Feld)") {
            Box(Modifier.fillMaxSize()) {
                DemoBackdrop(Modifier.fillMaxSize(), topPadding = 140.dp, bottomPadding = 60.dp)
                ColorPickerDialog(initial = CUSTOM_DEMO_COLOR, onPick = {}, onDismiss = {})
            }
        },
        Scenario("calendar-settings-shared", "Kalenderverwaltung", "Kalender-Einstellungen: geteilt, nur lesen (ohne Umbenennen und Löschen)") {
            AdminHost(prepare = { calendars.value = calendars.value.map { if (it.id == CalendarId(5)) it.copy(ownerName = "Ben Beispiel") else it } }) { _ ->
                openCalendarSettings(CalendarId(5))
            }
        },
        Scenario("calendar-settings-system", "Kalenderverwaltung", "Kalender-Einstellungen: Systemkalender ohne Schreibrechte (kein Abschnitt Farbe)") {
            AdminHost(prepare = {
                calendars.value = calendars.value.map {
                    if (it.id == CalendarId(5)) {
                        it.copy(
                            displayName = "Geburtstage", kind = CalendarKind.OWN, shareKind = ShareKind.NONE, ownerName = null,
                            rights = CalendarRights(canCreate = false, canModify = false, canDelete = false),
                        )
                    } else {
                        it
                    }
                }
            }) { _ -> openCalendarSettings(CalendarId(5)) }
        },
        Scenario("calendar-new", "Kalenderverwaltung", "Neuer Kalender (Vollbilddialog)") {
            AdminHost { _ -> openNewCalendar() }
        },
        Scenario("calendar-delete-confirm", "Kalenderverwaltung", "Kalender löschen? mit 3 nicht hochgeladenen Änderungen") {
            AdminHost(prepare = { pendingChangesByCalendar = mapOf(CalendarId(2) to 3) }) { model ->
                openCalendarSettings(CalendarId(2))
                model.requestDelete(CalendarId(2))
            }
        },
        Scenario("calendar-offline", "Kalenderverwaltung", "Ohne Verbindung: Meldung statt Vormerken (KA-06)") {
            AdminHost(prepare = { calendarActionResult = CalendarActionResult.OFFLINE }) { model ->
                openCalendarSettings(CalendarId(1))
                model.showPrompt(CalendarPrompt.Failed(CalendarActionResult.OFFLINE))
            }
        },
        Scenario("calendar-saving", "Kalenderverwaltung", "Kalender-Einstellungen: Änderung wird gespeichert") {
            AdminHost(prepare = { calendarActionGate = CompletableDeferred() }) { model ->
                openCalendarSettings(CalendarId(1))
                model.pickColor(CalendarId(1), FakeData.calendarInfos[3].color)
            }
        },
        Scenario("calendar-drawer-entry", "Kalenderverwaltung", "Seitenleiste mit \"Neuer Kalender\" (Stift öffnet die Einstellungen)") {
            AdminHost { _ -> openDrawer() }
        },
    )
}

/** A server colour that is not part of the palette (the circle "Eigene Farbe" is the selected one). */
private const val CUSTOM_DEMO_COLOR: Int = 0xFFD6336C.toInt()

/** The server gives calendar [id] the colour [argb] (the shown colour follows). */
private fun FakeAppPlatform.setServerColorOf(id: CalendarId, argb: Int) {
    calendars.value = calendars.value.map { if (it.id == id) it.copy(color = argb, serverColor = argb) else it }
}

/**
 * `AppRoot` with the drawer and the calendar management routes on a [FakeAppPlatform] with the demo calendars. [prepare]
 * sets the platform up, [start] runs once after the first frame.
 */
@Composable
private fun AdminHost(prepare: FakeAppPlatform.() -> Unit = {}, start: AppController.(CalendarAdminModel) -> Unit) {
    val scope = rememberCoroutineScope()
    val parts = remember {
        val platform = FakeAppPlatform().apply {
            account.value = FakeData.account
            calendars.value = FakeData.calendarInfos
            prepare()
        }
        val controller = AppController(platform, scope)
        Triple(controller, DrawerModel(platform, scope), CalendarAdminModel(platform, controller, scope))
    }
    val (controller, drawer, admin) = parts
    LaunchedEffect(Unit) { controller.start(admin) }
    AppRoot(controller, drawerContent = { DrawerContent(drawer, controller, onImportFile = {}) }) { route ->
        when (route) {
            is AppRoute.CalendarSettings -> CalendarSettingsRoute(route.id, admin, controller)
            AppRoute.NewCalendar -> NewCalendarRoute(admin, controller)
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
