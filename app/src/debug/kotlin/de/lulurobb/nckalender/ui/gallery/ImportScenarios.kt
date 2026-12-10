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
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.importing.ImportItem
import de.lulurobb.nckalender.model.importing.ImportPreview
import de.lulurobb.nckalender.model.importing.ImportProblem
import de.lulurobb.nckalender.model.importing.ImportResult
import de.lulurobb.nckalender.model.importing.ImportTarget
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.ImportSource
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.detail.EventRoute
import de.lulurobb.nckalender.ui.detail.EventScreens
import de.lulurobb.nckalender.ui.importing.ExternalHint
import de.lulurobb.nckalender.ui.importing.ImportRoute
import de.lulurobb.nckalender.ui.importing.ImportScreens
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Gallery scenarios of AP-24: the import screen (IM-02, IM-04) with mixed counts, one event, an existing event in another calendar, without a
 * writable calendar, every problem of a file, the result as a snackbar, and the calls from other apps (IM-01, IM-03): "Zum Kalender hinzufuegen"
 * as the prefilled form and the hint without an account. They run through the real `AppRoot`, `ImportScreens` and `ImportModel` on a
 * [FakeAppPlatform], so the chips and "Importieren" work.
 */
internal object ImportScenarios {

    private const val GROUP = "Import"

    val all: List<Scenario> = listOf(
        Scenario("import-mixed", GROUP, "Import: neu, schon vorhanden (auch in anderem Kalender), älter übersprungen, Aufgaben") {
            ImportHost(it, mixedPreview, ImportResult(created = 3, updated = 1, olderSkipped = 1))
        },
        Scenario("import-single", GROUP, "Import: ein Termin") {
            ImportHost(it, preview(listOf(trip)), ImportResult(1, 0))
        },
        Scenario("import-existing", GROUP, "Import: Hin- und Rückfahrt, ein Termin schon vorhanden") {
            ImportHost(it, preview(listOf(trip, tripBack.copy(target = ImportTarget.Update(ObjectId(7), CalendarId(1))))), ImportResult(1, 1))
        },
        Scenario("import-all-day", GROUP, "Import: ganztägig und mehrtägig, ohne Titel") {
            ImportHost(it, preview(listOf(holiday, camp, trip.copy(title = ""))), ImportResult(3, 0))
        },
        Scenario("import-no-calendar", GROUP, "Import: kein beschreibbarer Kalender (Importieren gesperrt)") {
            ImportHost(it, preview(listOf(trip)), ImportResult(1, 0), readOnlyOnly = true)
        },
        Scenario("import-result", GROUP, "Import: Ergebnis als Snackbar (zwei neu, einer aktualisiert)") {
            ImportHost(it, preview(listOf(trip)), ImportResult(2, 1), afterStart = { _, controller -> controller.messages.post(UiMessage.Imported(2, 1)) }, open = false)
        },
        Scenario("import-error-no-events", GROUP, "Import: Die Datei enthält keine Termine") {
            ImportHost(it, ImportPreview(0, "leer.ics", emptyList(), 0, ImportProblem.NO_EVENTS), ImportResult(0, 0))
        },
        Scenario("import-error-unreadable", GROUP, "Import: Datei nicht lesbar") {
            ImportHost(it, mixedPreview, ImportResult(0, 0), source = ImportSource("", "kaputt.ics", ImportProblem.UNREADABLE))
        },
        Scenario("import-error-too-large", GROUP, "Import: Datei zu groß") {
            ImportHost(it, mixedPreview, ImportResult(0, 0), source = ImportSource("", "archiv.ics", ImportProblem.TOO_LARGE))
        },
        Scenario("import-error-session-gone", GROUP, "Import: Sitzung nicht mehr offen") {
            ImportHost(it, ImportPreview(5, "fahrkarte.ics", emptyList(), 0, ImportProblem.SESSION_GONE), ImportResult(0, 0))
        },
        Scenario("import-nothing-imported", GROUP, "Import: nichts importiert (Hinweis bleibt auf dem Bildschirm)") {
            ImportHost(it, preview(listOf(trip)), ImportResult(0, 0))
        },
        Scenario("external-insert-prefill", GROUP, "Zum Kalender hinzufügen: Formular mit den übergebenen Angaben") {
            InsertHost(it)
        },
        Scenario("external-no-account", GROUP, "Aufruf von außen ohne Konto: Hinweis mit Knopf zur App") {
            ExternalHint(text = "Melde dich zuerst in NC Kalender an. Danach kannst du den Termin oder die Datei noch einmal an die App übergeben.", openApp = true, onOpenApp = {}, onClose = it)
        },
    )

    // ---- Demo data (synthetic) ----

    private fun at(day: Int, hour: Int, minute: Int): Instant = LocalDateTime.of(2026, 12, day, hour, minute).atZone(ZONE).toInstant()

    private fun item(index: Int, title: String, time: EventTime, location: String?, target: ImportTarget = ImportTarget.New) =
        ImportItem(index, title, time, location, target)

    private val trip = item(0, "Zugfahrt Musterstadt - Beispielhausen", EventTime.Timed(at(14, 8, 12), at(14, 10, 47), ZONE.id), "Gleis 7, Hauptbahnhof Musterstadt")
    private val tripBack = item(1, "Zugfahrt Beispielhausen - Musterstadt", EventTime.Timed(at(16, 17, 5), at(16, 19, 40), ZONE.id), "Gleis 3, Bahnhof Beispielhausen")
    private val holiday = item(2, "Feiertag", EventTime.AllDay(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 25)), null)
    private val camp = item(3, "Winterlager der Pfadfinder", EventTime.AllDay(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 2)), "Jugendherberge Beispielthal")
    private val meeting = item(
        4, "Teamrunde", EventTime.Timed(at(10, 9, 0), at(11, 10, 30), ZONE.id), "Besprechungsraum 5",
        ImportTarget.Update(ObjectId(11), CalendarId(2)),
    )
    private val choir = item(5, "Chorprobe", EventTime.Timed(at(15, 19, 0), at(15, 21, 0), ZONE.id), "Gemeindehaus", ImportTarget.Update(ObjectId(12), CalendarId(1)))
    private val older = item(6, "Elternabend", EventTime.Timed(at(17, 19, 30), at(17, 21, 0), ZONE.id), "Grundschule", ImportTarget.Update(ObjectId(13), CalendarId(1)))

    private fun preview(items: List<ImportItem>) = ImportPreview(1, "fahrkarte-musterstadt-beispielhausen.ics", items, skippedTasks = 0, problem = null)

    private val mixedPreview = ImportPreview(
        sessionId = 1,
        fileName = "einladungen-dezember.ics",
        items = listOf(trip, tripBack, holiday, meeting, choir, older),
        skippedTasks = 2,
        problem = null,
        olderSkipped = 1,
    )

    private val insertFields = EventFields(
        title = "Zahnarzt Kontrolle",
        time = EventTime.Timed(at(15, 14, 30), at(15, 15, 15), ZONE.id),
        calendarId = CalendarId(1),
        description = "Bitte Bonusheft mitbringen.",
        location = "Praxis am Markt, Musterstraße 12",
        reminders = listOf(ReminderSpec.BeforeStart(15)),
        recurrence = RecurrenceChoice.None,
    )

    // ---- Hosts ----

    @Composable
    private fun ImportHost(
        onBack: () -> Unit,
        preview: ImportPreview,
        result: ImportResult,
        source: ImportSource = ImportSource("BEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n", preview.fileName),
        readOnlyOnly: Boolean = false,
        open: Boolean = true,
        afterStart: (FakeAppPlatform, AppController) -> Unit = { _, _ -> },
    ) {
        val scope = rememberCoroutineScope()
        val env = remember {
            val time = TimeSource(Clock.fixed(NOW, ZONE)) { ZONE }
            val platform = FakeAppPlatform(time).apply {
                account.value = FakeData.account
                calendars.value = if (readOnlyOnly) FakeData.calendarInfos.filter { it.rights.readOnly } else FakeData.calendarInfos
                importPreview = preview
                importResult = result
            }
            val controller = AppController(platform, scope, time)
            val imports = ImportScreens(controller, scope)
            if (open) imports.open(source)
            Triple(platform, controller, imports)
        }
        val (platform, controller, imports) = env
        LaunchedEffect(env) { afterStart(platform, controller) }
        AppRoot(controller) { route ->
            if (imports.handles(route)) {
                ImportRoute(route as AppRoute.Import, imports, today = { TODAY }, zone = { ZONE })
            } else {
                Placeholder(onBack, onAgain = { imports.open(source) })
            }
        }
    }

    /** "Zum Kalender hinzufuegen" (IM-03): the platform turns the extras into form fields, the form opens prefilled. */
    @Composable
    private fun InsertHost(onBack: () -> Unit) {
        val scope = rememberCoroutineScope()
        val env = remember {
            val time = TimeSource(Clock.fixed(NOW, ZONE)) { ZONE }
            val platform = FakeAppPlatform(time).apply {
                account.value = FakeData.account
                calendars.value = FakeData.calendarInfos
                insertPrefillResult = insertFields
            }
            val controller = AppController(platform, scope, time)
            Triple(platform, controller, EventScreens(controller, scope, time))
        }
        val (platform, controller, screens) = env
        LaunchedEffect(env) {
            screens.openNewForm(prefill = platform.insertPrefill(mapOf("title" to "Zahnarzt Kontrolle")))
            screens.currentForm()?.state?.first { it.loaded }
        }
        AppRoot(controller) { route ->
            if (screens.handles(route)) EventRoute(route, screens) else Placeholder(onBack, onAgain = null)
        }
    }
}

private val ZONE: ZoneId = ZoneId.of("Europe/Berlin")
private val NOW: Instant = LocalDateTime.of(2026, 12, 9, 10, 20).atZone(ZONE).toInstant()
private val TODAY: LocalDate = LocalDate.of(2026, 12, 9)

@Composable
private fun Placeholder(onBack: () -> Unit, onAgain: (() -> Unit)?) {
    Column(
        Modifier.fillMaxSize().background(NcTheme.colors.bg).statusBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Hier läge die Hauptansicht.", style = NcTheme.type.body, color = NcTheme.colors.label2)
        if (onAgain != null) NcButton("Import noch einmal öffnen", onAgain, style = NcButtonStyle.Tonal)
        NcButton("Zurück zur Galerie", onBack, style = NcButtonStyle.Outlined)
    }
}
