package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.detail.DetailModel
import de.lulurobb.nckalender.ui.detail.DetailScreen
import de.lulurobb.nckalender.ui.detail.DetailState
import de.lulurobb.nckalender.ui.detail.EventRoute
import de.lulurobb.nckalender.ui.detail.EventScreens
import de.lulurobb.nckalender.ui.detail.rememberDetailScreenTexts
import de.lulurobb.nckalender.ui.detail.shareSheet
import de.lulurobb.nckalender.ui.form.FormModel
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The scenarios of the stage-2 event comfort features (S2-1): own colour (TE-05), visibility (TE-06), location suggestions (TE-04),
 * the "Mehr" menu (TE-09), "Duplizieren" and the share sheet (TE-10). Same fixed time and fake platform as the event scenarios; the data is
 * invented. Ids: `adb shell am start -n de.lulurobb.nckalender/.ui.gallery.GalleryActivity -e scenario <id>`.
 */
internal object ComfortScenarios {

    private const val GROUP = "Termin: Stufe 2"

    val all: List<Scenario> = listOf(
        Scenario("detail-color-busy", GROUP, "Detail: eigene Terminfarbe, nur als belegt anzeigen") {
            ComfortHost(it) { controller, _ -> controller.openDetail(Data.coloured.ref) }
        },
        Scenario("detail-private", GROUP, "Detail: privat, Terminfarbe außerhalb der Palette (nächste Palettenfarbe)") {
            ComfortHost(it) { controller, _ -> controller.openDetail(Data.privateEvent.ref) }
        },
        Scenario("detail-more-menu", GROUP, "Detail: Menü Mehr mit Duplizieren und Teilen") { MoreMenuScenario() },
        Scenario("sheet-share", GROUP, "Sheet: Termin teilen (Als .ics-Datei, Als Text)") {
            ComfortHost(it, configure = { controller, _ -> controller.showSheet(shareSheet("Termin teilen", {}, {})) }) { controller, _ ->
                controller.openDetail(Data.coloured.ref)
            }
        },
        Scenario("form-color-visibility", GROUP, "Formular: Terminfarbe gewählt, Sichtbarkeit nur belegt") {
            ComfortHost(it) { _, screens -> screens.openEditForm(Data.coloured.ref, de.lulurobb.nckalender.model.event.SeriesScope.ALL) }
        },
        Scenario("form-new-defaults", GROUP, "Formular: neuer Termin mit Kalenderfarbe und Sichtbarkeit öffentlich") {
            ComfortHost(it) { _, screens -> screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null) }
        },
        Scenario("form-location-suggestions", GROUP, "Formular: Ortsvorschläge beim Tippen (\"Be\")") {
            // Typing state: the focus in the field (ring, keyboard) and the suggestions below it.
            ComfortHost(it, configure = { _, screens ->
                formOf(screens).apply {
                    focusLocation()
                    setLocation("Be")
                }
            }) { _, screens ->
                screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null)
            }
        },
        Scenario("form-duplicate", GROUP, "Formular: Kopie eines Termins (Duplizieren) mit Farbe, Sichtbarkeit und Erinnerungen") {
            ComfortHost(it, configure = { controller, screens ->
                controller.platform.fieldsForDuplicate(Data.coloured.ref)?.let { fields -> screens.openDuplicate(fields) }
            }) { _, _ -> }
        },
    )

    private suspend fun formOf(screens: EventScreens): FormModel {
        val model = screens.currentForm() ?: error("no form on the stack")
        model.state.first { it.loaded }
        return model
    }
}

private val ZONE: ZoneId = ZoneId.of("Europe/Berlin")
private val NOW: Instant = LocalDateTime.of(2026, 12, 9, 10, 20).atZone(ZONE).toInstant()
private val NOW_LOCAL: LocalDateTime = LocalDateTime.of(2026, 12, 9, 10, 20)

private object Data {
    private fun at(day: Int, hour: Int, minute: Int): Instant = LocalDateTime.of(2026, 12, day, hour, minute).atZone(ZONE).toInstant()

    private fun detail(id: Long, calendar: Long, title: String, time: EventTime, location: String?, color: String?, visibility: EventVisibility) = EventDetail(
        ref = OccurrenceRef(ObjectId(id), ""),
        calendarId = CalendarId(calendar),
        title = title,
        time = time,
        description = "Unterlagen bitte vorher lesen.",
        location = location,
        reminders = listOf(ReminderSpec.BeforeStart(15)),
        recurrence = de.lulurobb.nckalender.model.event.RecurrenceInfo.None,
        canEdit = true,
        canDelete = true,
        isInvitation = false,
        hasConflict = false,
        uploadRejected = false,
        color = color,
        visibility = visibility,
    )

    val coloured = detail(
        31, 2, "Quartalsplanung", EventTime.Timed(at(10, 14, 0), at(10, 15, 30), ZONE.id), "Besprechungsraum 2", "seagreen", EventVisibility.BUSY,
    )

    /** "mediumvioletred" is not in the palette: it shows with the nearest palette colour and stays as it is in the file. */
    val privateEvent = detail(
        32, 1, "Arzttermin", EventTime.Timed(at(11, 8, 0), at(11, 9, 0), ZONE.id), "Berliner Praxis", "mediumvioletred", EventVisibility.PRIVATE,
    )

    private val earlier = detail(33, 1, "Besuch", EventTime.Timed(at(8, 16, 0), at(8, 17, 0), ZONE.id), "Beispielschule, Schulstraße 1", null, EventVisibility.PUBLIC)

    val all: List<EventDetail> = listOf(coloured, privateEvent, earlier)
}

@Composable
private fun MoreMenuScenario() {
    val view = remember { DetailModel.viewOf(Data.coloured, FakeData.calendarInfos, ZONE) }
    DetailScreen(
        state = DetailState(loading = false, view = view),
        texts = rememberDetailScreenTexts { ZONE },
        onBack = {},
        onEdit = {},
        onDelete = {},
        onOpenMap = {},
        onResolveConflict = {},
        onOpenSyncDetails = {},
        moreMenuOpen = true,
    )
}

@Composable
private fun ComfortHost(
    onBack: () -> Unit,
    configure: suspend (AppController, EventScreens) -> Unit = { _, _ -> },
    start: (AppController, EventScreens) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val env = remember {
        val time = TimeSource(Clock.fixed(NOW, ZONE)) { ZONE }
        val platform = FakeAppPlatform(time).apply {
            account.value = FakeData.account
            calendars.value = FakeData.calendarInfos
            details.value = Data.all.associateBy { it.ref }
        }
        val controller = AppController(platform, scope, time)
        val screens = EventScreens(controller, scope, time)
        start(controller, screens)
        controller to screens
    }
    val (controller, screens) = env
    LaunchedEffect(env) { configure(controller, screens) }
    AppRoot(controller) { route ->
        if (screens.handles(route)) {
            EventRoute(route, screens)
        } else {
            Column(
                Modifier.fillMaxSize().background(NcTheme.colors.bg).statusBarsPadding().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Hier läge die Hauptansicht.", style = NcTheme.type.body, color = NcTheme.colors.label2)
                NcButton("Zurück zur Galerie", onBack, style = NcButtonStyle.Outlined)
            }
        }
    }
}
