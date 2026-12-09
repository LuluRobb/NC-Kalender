package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NavItem
import de.lulurobb.nckalender.ui.components.NcBarTextButton
import de.lulurobb.nckalender.ui.components.NcFab
import de.lulurobb.nckalender.ui.components.NcNavigationBar
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.navigationBarHeight
import de.lulurobb.nckalender.ui.conflict.ConflictFlow
import de.lulurobb.nckalender.ui.drawer.DrawerContent
import de.lulurobb.nckalender.ui.drawer.DrawerModel
import de.lulurobb.nckalender.ui.drawer.colorSheet
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Gallery scenarios of AP-22b: the drawer with the calendar list (KA-07), the colour sheet (KA-03), the conflict dialog
 * (SY-08) and a notice as a snackbar (SY-07). All run through the real `AppRoot`, `AppController` and a
 * [FakeAppPlatform], so tapping works: the switch hides a calendar, a colour changes the dot, a conflict choice
 * moves on to the next conflict.
 */
internal object DrawerScenarios {

    val all: List<Scenario> = listOf(
        Scenario("drawer-calendars", "Seitenleiste", "Seitenleiste: eigene und geteilte Kalender, nur lesen, ein ausgeblendeter") {
            HostScenario(start = { _, _ -> openDrawer() })
        },
        Scenario("drawer-long-names", "Seitenleiste", "Seitenleiste mit sehr langen Namen") {
            HostScenario(prepare = { account.value = longAccount; calendars.value = longCalendars }, start = { _, _ -> openDrawer() })
        },
        Scenario("drawer-color-sheet", "Seitenleiste", "Farbauswahl (Sheet über der Seitenleiste)") {
            HostScenario(start = { model, _ ->
                openDrawer()
                showSheet(colorSheet(model, CalendarId(2), "Farbe wählen") { closeSheet() })
            })
        },
        Scenario("conflict-modified", "Konflikt", "Konflikt: auf dem Server geändert (beide Fassungen)") {
            HostScenario(prepare = { conflictList.value = listOf(modifiedDemo(11)) }, start = { _, flow -> flow.open() })
        },
        Scenario("conflict-deleted", "Konflikt", "Konflikt: auf dem Server gelöscht") {
            HostScenario(prepare = { conflictList.value = listOf(deletedDemo(12)) }, start = { _, flow -> flow.open() })
        },
        Scenario("conflict-local-delete", "Konflikt", "Konflikt: selbst gelöscht, auf dem Server geändert") {
            HostScenario(prepare = { conflictList.value = listOf(localDeleteDemo(13)) }, start = { _, flow -> flow.open() })
        },
        Scenario("conflict-sequence", "Konflikt", "Zwei Konflikte nacheinander (Wahl zeigt den nächsten, danach schließt der Dialog)") {
            HostScenario(
                prepare = { conflictList.value = listOf(modifiedDemo(11), deletedDemo(12)) },
                start = { _, flow -> flow.open() },
            )
        },
        Scenario("notice-snackbar", "Konflikt", "Notiz als Snackbar (einmal, dann in den Sync-Details)") {
            HostScenario(prepare = { notices.value = listOf(demoNotice) }, start = { _, _ -> })
        },
    )

    private val longAccount = AccountView(
        server = "https://nextcloud-mit-sehr-langem-namen.familie-beispiel-mustermann.example.org/",
        loginName = "maximilian",
        displayName = "Dr. Maximilian Alexander Beispielmann-Mustermann",
        state = de.lulurobb.nckalender.model.account.AccountState.ACTIVE,
    )

    private val longCalendars: List<CalendarInfo> = listOf(
        "Persönlicher Kalender von Maximilian mit allen privaten Terminen" to CalendarKind.OWN,
        "Arbeit" to CalendarKind.OWN,
        "Gemeinsamer Familienkalender der Großfamilie Beispielmann-Mustermann mit allen Geburtstagen und Feiern" to CalendarKind.SHARED,
        "Donaudampfschifffahrtsgesellschaftskapitaensmuetze" to CalendarKind.SHARED,
    ).mapIndexed { index, (name, kind) ->
        FakeData.calendarInfos[index % FakeData.calendarInfos.size].copy(
            id = CalendarId(index + 1L),
            displayName = name,
            kind = kind,
            shareKind = if (kind == CalendarKind.OWN) ShareKind.NONE else ShareKind.USER,
            color = CalendarPalette.colorAt(index),
            order = index,
            hidden = index == 1,
        )
    }

    private val demoNotice = Notice(
        id = 1,
        kind = NoticeKind.OBJECT_REJECTED,
        calendarName = "Persönlich",
        eventTitle = "Zahnarzt",
        count = 1,
        createdAt = Instant.now(),
        snackbarShown = false,
        acknowledged = false,
    )

    private fun detail(objectId: Long, title: String, hour: Int, location: String?): EventDetail {
        val zone = ZoneId.systemDefault()
        fun at(h: Int) = LocalDateTime.of(2026, 12, 10, h, 0).atZone(zone).toInstant()
        return EventDetail(
            ref = OccurrenceRef(ObjectId(objectId), ""),
            calendarId = CalendarId(1),
            title = title,
            time = EventTime.Timed(at(hour), at(hour + 1), zone.id),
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
    }

    private fun modifiedDemo(id: Long) = ConflictView(
        ObjectId(id),
        mine = detail(id, "Teamrunde", 9, null),
        server = detail(id, "Teamrunde Quartalsplanung", 10, "Besprechungsraum 5"),
    )

    private fun deletedDemo(id: Long) = ConflictView(ObjectId(id), mine = detail(id, "Elternabend", 19, "Grundschule"), server = null)

    private fun localDeleteDemo(id: Long) = ConflictView(ObjectId(id), mine = null, server = detail(id, "Chorprobe", 18, "Gemeindehaus"))
}

private val demoTabs = listOf(
    NavItem(NcIcons.Calendar, "Kalender"),
    NavItem(NcIcons.Search, "Suche"),
    NavItem(NcIcons.Settings, "Einstellungen"),
)

/**
 * `AppRoot` with the real drawer content and the conflict flow on a [FakeAppPlatform] with the demo calendars. [prepare]
 * sets the platform up, [start] runs once after the first frame (open the drawer, a sheet, the conflict dialog).
 */
@Composable
private fun HostScenario(
    prepare: FakeAppPlatform.() -> Unit = {},
    start: AppController.(DrawerModel, ConflictFlow) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val parts = remember {
        val platform = FakeAppPlatform().apply {
            account.value = FakeData.account
            calendars.value = FakeData.calendarInfos
            prepare()
        }
        val controller = AppController(platform, scope)
        Triple(controller, DrawerModel(platform, scope), ConflictFlow(controller, scope))
    }
    val (controller, model, flow) = parts
    LaunchedEffect(Unit) { controller.start(model, flow) }
    AppRoot(controller, drawerContent = { DrawerContent(model, controller, onImportFile = {}) }) { route ->
        if (route is AppRoute.Main) {
            Box(Modifier.fillMaxSize()) {
                DemoBackdrop(Modifier.fillMaxSize(), topPadding = 140.dp, bottomPadding = 160.dp)
                NcTopBar(
                    title = "Dezember 2026",
                    titleSecondary = "KW 50",
                    navigation = NavAction(NcIcons.Menu, "Menü", controller::openDrawer),
                    separator = true,
                    modifier = Modifier.align(Alignment.TopCenter),
                    actions = { NcBarTextButton("Heute", {}) },
                )
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = navigationBarHeight() + 16.dp)) {
                    NcFab(NcIcons.Add, "Termin anlegen", {})
                }
                Box(Modifier.align(Alignment.BottomCenter)) { NcNavigationBar(demoTabs, 0, {}) }
            }
        }
    }
}
