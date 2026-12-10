package de.lulurobb.nckalender.ui.gallery

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.core.sync.ChangeKind
import de.lulurobb.nckalender.core.sync.ChangeNotice
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.platform.notify.ChangeNotificationTexts
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.calendars.CalendarAdminModel
import de.lulurobb.nckalender.ui.calendars.CalendarSettingsRoute
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.drawer.DrawerContent
import de.lulurobb.nckalender.ui.drawer.DrawerModel
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Gallery scenarios of S2-7 (ER-08): the bell in the drawer rows of shared calendars (on and off), the notification switch of
 * the calendar settings, and a preview of the texts of the change notifications (the real strings of `:platform`). The first two
 * run through the real `AppRoot`, drawer and [CalendarAdminModel] on a [FakeAppPlatform], so the bell and the switch toggle.
 */
internal object ChangeNotificationScenarios {

    private val sharedIds = listOf(CalendarId(5), CalendarId(6))

    val all: List<Scenario> = listOf(
        Scenario("notify-drawer", "Änderungsbenachrichtigung", "Seitenleiste: Glocke an geteilten Kalendern, einer an, einer aus (eigene ohne Glocke)") {
            NotifyHost(prepare = { setCalendarNotifyChanges(sharedIds[0], true) }) { openDrawer() }
        },
        Scenario("notify-settings-off", "Änderungsbenachrichtigung", "Kalender-Einstellungen geteilt: Schalter aus (Standard)") {
            NotifyHost { openCalendarSettings(sharedIds[0]) }
        },
        Scenario("notify-settings-on", "Änderungsbenachrichtigung", "Kalender-Einstellungen geteilt: Schalter an") {
            NotifyHost(prepare = { setCalendarNotifyChanges(sharedIds[0], true) }) { openCalendarSettings(sharedIds[0]) }
        },
        Scenario("notify-texts", "Änderungsbenachrichtigung", "Vorschau der Benachrichtigungstexte: angelegt, geändert, gelöscht, ohne Autor") {
            TextsPreview()
        },
    )
}

@Composable
private fun NotifyHost(prepare: FakeAppPlatform.() -> Unit = {}, start: AppController.() -> Unit) {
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
    LaunchedEffect(Unit) { controller.start() }
    AppRoot(controller, drawerContent = { DrawerContent(drawer, controller, onImportFile = {}) }) { route ->
        when (route) {
            is AppRoute.CalendarSettings -> CalendarSettingsRoute(route.id, admin, controller)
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

/** The notification texts as the system would show them (DESIGN 5.14, 6.12), made by the real formatter of `:platform`. */
@Composable
private fun TextsPreview() {
    val context = LocalContext.current
    val colors = NcTheme.colors
    val zone = ZoneId.of("Europe/Berlin")
    val today = LocalDate.of(2026, 12, 9)
    val evening = EventTime.Timed(Instant.parse("2026-12-10T18:00:00Z"), Instant.parse("2026-12-10T19:30:00Z"), "Europe/Berlin")
    val allDay = EventTime.AllDay(LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 12))
    val samples = listOf(
        notice(ChangeKind.CHANGED, "Anna Muster", "Elternabend", evening),
        notice(ChangeKind.CREATED, "Anna Muster", "Weihnachtsfeier", allDay),
        notice(ChangeKind.DELETED, "Ben Beispiel", "Zahnarzt", evening),
        notice(ChangeKind.CHANGED, null, "Elternabend", evening),
    )
    Column(
        Modifier.fillMaxSize().background(colors.bg).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        for (sample in samples) {
            val (title, text) = texts(context, sample, today, zone)
            Column(
                Modifier.fillMaxWidth().background(colors.glassSolid, RoundedCornerShape(24.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(title, style = NcTheme.type.body, color = colors.label)
                Text(text, style = NcTheme.type.bodySmall, color = colors.label2)
            }
        }
    }
}

private fun texts(context: Context, notice: ChangeNotice, today: LocalDate, zone: ZoneId): Pair<String, String> =
    ChangeNotificationTexts.of(context, notice, today, zone)

private fun notice(kind: ChangeKind, author: String?, title: String, time: EventTime) =
    ChangeNotice(CalendarId(5), "Familie", kind, author, ObjectId(1), "uid", "", title, time)
