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
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.MonthlyMode
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.discardChangesDialog
import de.lulurobb.nckalender.ui.detail.EventRoute
import de.lulurobb.nckalender.ui.detail.EventScreens
import de.lulurobb.nckalender.state.ScopePurpose
import de.lulurobb.nckalender.ui.detail.deleteEventDialog
import de.lulurobb.nckalender.ui.detail.seriesScopeDialog
import de.lulurobb.nckalender.ui.form.EndKind
import de.lulurobb.nckalender.ui.form.FormModel
import de.lulurobb.nckalender.ui.form.MonthlyOption
import de.lulurobb.nckalender.ui.form.reminderSheet
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * The scenarios of the event screens (AP-23a, AP-23b, 9.10): detail, series scope question, delete confirmation, form,
 * reminder sheet, recurrence screen and discard dialog, all on a [FakeAppPlatform] with the fixed time Wednesday 9
 * December 2026, 10:20 in Europe/Berlin. The data is invented. They run in an `AppRoot` with a real controller, so
 * back, dialogs, the sheet and the snackbar with "Rückgängig" behave like in the app. The ids are
 * `adb shell am start -n de.lulurobb.nckalender/.ui.gallery.GalleryActivity -e scenario <id>`.
 */
internal object EventScenarios {

    private const val GROUP_DETAIL = "Termin: Detail"
    private const val GROUP_DIALOGS = "Termin: Dialoge"
    private const val GROUP_FORM = "Termin: Formular"
    private const val GROUP_RECURRENCE = "Termin: Wiederholung"

    val all: List<Scenario> = listOf(
        Scenario("detail-normal", GROUP_DETAIL, "Detail: normaler Termin mit Ort, Erinnerung, Beschreibung") {
            EventScenarioHost(it) { controller, _ -> controller.openDetail(EventData.normal.ref) }
        },
        Scenario("detail-series", GROUP_DETAIL, "Detail: Serientermin (jede Woche, bis Datum)") {
            EventScenarioHost(it) { controller, _ -> controller.openDetail(EventData.series.ref) }
        },
        Scenario("detail-read-only", GROUP_DETAIL, "Detail: nur lesbarer Kalender (kein Stift, kein Löschen)") {
            EventScenarioHost(it) { controller, _ -> controller.openDetail(EventData.readOnly.ref) }
        },
        Scenario("detail-invitation", GROUP_DETAIL, "Detail: Einladung (nur lesbar)") {
            EventScenarioHost(it) { controller, _ -> controller.openDetail(EventData.invitation.ref) }
        },
        Scenario("detail-conflict", GROUP_DETAIL, "Detail: Konflikt (Hinweis mit Lösen)") {
            EventScenarioHost(it) { controller, _ -> controller.openDetail(EventData.conflict.ref) }
        },
        Scenario("detail-rejected", GROUP_DETAIL, "Detail: nicht hochgeladen (Server hat abgelehnt)") {
            EventScenarioHost(it) { controller, _ -> controller.openDetail(EventData.rejected.ref) }
        },
        Scenario("detail-long", GROUP_DETAIL, "Detail: lange Texte, mehrtägig, benutzerdefinierte Regel, viele Erinnerungen") {
            EventScenarioHost(it) { controller, _ -> controller.openDetail(EventData.long.ref) }
        },
        Scenario("detail-flow", GROUP_DETAIL, "Ablauf: Detail, Bearbeiten, Serienfrage, Formular, Löschen mit Rückgängig") {
            EventScenarioHost(it) { controller, _ -> controller.openDetail(EventData.series.ref) }
        },
        Scenario("dialog-scope-edit", GROUP_DIALOGS, "Serienfrage: Was soll geändert werden? (alle drei Umfänge)") {
            EventScenarioHost(it) { controller, _ ->
                controller.openDetail(EventData.series.ref)
                controller.showDialog(seriesScopeDialog(ScopePurpose.EDIT, SeriesScope.entries) {})
            }
        },
        Scenario("dialog-scope-delete", GROUP_DIALOGS, "Serienfrage: Was soll gelöscht werden? (alle drei Umfänge)") {
            EventScenarioHost(it) { controller, _ ->
                controller.openDetail(EventData.series.ref)
                controller.showDialog(seriesScopeDialog(ScopePurpose.DELETE, listOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING, SeriesScope.ALL)) {})
            }
        },
        Scenario("dialog-delete", GROUP_DIALOGS, "Termin löschen? (Rückfrage)") {
            EventScenarioHost(it) { controller, _ ->
                controller.openDetail(EventData.normal.ref)
                controller.showDialog(deleteEventDialog(EventData.normal.title) {})
            }
        },
        Scenario("dialog-discard", GROUP_DIALOGS, "Änderungen verwerfen? (Formular mit Eingabe)") {
            EventScenarioHost(it, configure = { _, screens -> typeTitle(screens) }) { controller, screens ->
                screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null)
                controller.showDialog(discardChangesDialog {})
            }
        },
        Scenario("form-new", GROUP_FORM, "Formular: neuer Termin (Standarderinnerung, Wiederholung nie)") {
            EventScenarioHost(it) { _, screens -> screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null) }
        },
        Scenario("form-new-all-day", GROUP_FORM, "Formular: neuer ganztägiger Termin (Erinnerung Vortag 18 Uhr)") {
            EventScenarioHost(it) { _, screens ->
                screens.openNewForm(LocalDateTime.of(2026, 12, 12, 0, 0), LocalDateTime.of(2026, 12, 13, 0, 0), allDay = true)
            }
        },
        Scenario("form-edit", GROUP_FORM, "Formular: Termin bearbeiten (Ort, Beschreibung, benutzerdefinierte Erinnerung)") {
            EventScenarioHost(it) { _, screens -> screens.openEditForm(EventData.normal.ref, SeriesScope.ALL) }
        },
        Scenario("form-error", GROUP_FORM, "Formular: Fehler, Ende liegt vor dem Beginn") {
            EventScenarioHost(it, configure = { _, screens -> breakEnd(screens) }) { _, screens ->
                screens.openEditForm(EventData.normal.ref, SeriesScope.ALL)
            }
        },
        Scenario("form-locked", GROUP_FORM, "Formular: \"Nur dieser Termin\" (Kalender und Wiederholung gesperrt)") {
            EventScenarioHost(it) { _, screens -> screens.openEditForm(EventData.series.ref, SeriesScope.THIS) }
        },
        Scenario("form-shared", GROUP_FORM, "Formular: geteilter Kalender (Hinweis zu Erinnerungen), Serie, Karten-Knopf") {
            EventScenarioHost(it) { _, screens -> screens.openEditForm(EventData.shared.ref, SeriesScope.ALL) }
        },
        Scenario("form-custom-rule", GROUP_FORM, "Formular: benutzerdefinierte Wiederholung bleibt stehen") {
            EventScenarioHost(it) { _, screens -> screens.openEditForm(EventData.long.ref, SeriesScope.ALL) }
        },
        Scenario("form-removes-series", GROUP_FORM, "Formular: Wiederholung auf \"Nie\" (Warnung vor dem Speichern)") {
            EventScenarioHost(it, configure = { _, screens -> removeSeries(screens) }) { _, screens ->
                screens.openEditForm(EventData.series.ref, SeriesScope.ALL)
            }
        },
        Scenario("sheet-reminder", GROUP_FORM, "Sheet: Erinnerung hinzufügen (Termin mit Uhrzeit)") {
            EventScenarioHost(it, configure = { controller, screens -> showSheet(controller, screens) }) { _, screens ->
                screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null)
            }
        },
        Scenario("sheet-reminder-all-day", GROUP_FORM, "Sheet: Erinnerung hinzufügen (ganztägig)") {
            EventScenarioHost(it, configure = { controller, screens -> showSheet(controller, screens) }) { _, screens ->
                screens.openNewForm(LocalDateTime.of(2026, 12, 12, 0, 0), null, allDay = true)
            }
        },
        Scenario("recurrence-weekly", GROUP_RECURRENCE, "Wiederholung: wöchentlich, Montag und Mittwoch, alle 2 Wochen") {
            EventScenarioHost(it, configure = { _, screens -> weekly(screens) }) { controller, screens ->
                screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null)
                controller.openRecurrence()
            }
        },
        Scenario("recurrence-monthly-nth", GROUP_RECURRENCE, "Wiederholung: monatlich am zweiten Mittwoch") {
            EventScenarioHost(it, configure = { _, screens -> monthlyNth(screens) }) { controller, screens ->
                screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null)
                controller.openRecurrence()
            }
        },
        Scenario("recurrence-until", GROUP_RECURRENCE, "Wiederholung: täglich mit Enddatum") {
            EventScenarioHost(it, configure = { _, screens -> untilDate(screens) }) { controller, screens ->
                screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null)
                controller.openRecurrence()
            }
        },
        Scenario("recurrence-count", GROUP_RECURRENCE, "Wiederholung: jährlich, nach 5 Terminen") {
            EventScenarioHost(it, configure = { _, screens -> yearlyCount(screens) }) { controller, screens ->
                screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null)
                controller.openRecurrence()
            }
        },
        Scenario("recurrence-none", GROUP_RECURRENCE, "Wiederholung: nie") {
            EventScenarioHost(it) { controller, screens ->
                screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null)
                controller.openRecurrence()
            }
        },
        Scenario("recurrence-custom", GROUP_RECURRENCE, "Wiederholung: benutzerdefinierte Regel (keine Auswahl)") {
            EventScenarioHost(it) { controller, screens ->
                screens.openEditForm(EventData.long.ref, SeriesScope.ALL)
                controller.openRecurrence()
            }
        },
    )

    // ---- Settings that run once the form has loaded ----

    private suspend fun formOf(screens: EventScreens): FormModel {
        val model = screens.currentForm() ?: error("no form on the stack")
        model.state.first { it.loaded }
        return model
    }

    private suspend fun typeTitle(screens: EventScreens) = formOf(screens).setTitle("Zahnarzt")

    private suspend fun breakEnd(screens: EventScreens) {
        val model = formOf(screens)
        model.setEndTime(LocalTime.of(9, 0))
        model.save()
    }

    private suspend fun removeSeries(screens: EventScreens) = formOf(screens).recurrence.setFrequency(null)

    private suspend fun showSheet(controller: AppController, screens: EventScreens) {
        val model = formOf(screens)
        controller.showSheet(reminderSheet(model.reminderOptions(), "Erinnerung hinzufügen", { ZONE }) {})
    }

    private suspend fun weekly(screens: EventScreens) {
        val recurrence = formOf(screens).recurrence
        recurrence.setFrequency(Frequency.WEEKLY)
        recurrence.setInterval(2)
        recurrence.toggleWeekday(DayOfWeek.MONDAY)
    }

    private suspend fun monthlyNth(screens: EventScreens) {
        val recurrence = formOf(screens).recurrence
        recurrence.setFrequency(Frequency.MONTHLY)
        recurrence.setMonthly(MonthlyOption.NTH)
    }

    private suspend fun untilDate(screens: EventScreens) {
        val recurrence = formOf(screens).recurrence
        recurrence.setFrequency(Frequency.DAILY)
        recurrence.setEndKind(EndKind.UNTIL)
        recurrence.setUntil(LocalDate.of(2027, 1, 15))
    }

    private suspend fun yearlyCount(screens: EventScreens) {
        val recurrence = formOf(screens).recurrence
        recurrence.setFrequency(Frequency.YEARLY)
        recurrence.setEndKind(EndKind.COUNT)
        recurrence.setCount(5)
    }
}

private val ZONE: ZoneId = ZoneId.of("Europe/Berlin")
private val NOW: Instant = LocalDateTime.of(2026, 12, 9, 10, 20).atZone(ZONE).toInstant()
private val NOW_LOCAL: LocalDateTime = LocalDateTime.of(2026, 12, 9, 10, 20)

/** The invented events of the scenarios; calendar ids are those of `FakeData.calendarInfos` (1 Persönlich, 2 Arbeit, 4 Familie, 5 Ben Beispiel nur lesen). */
private object EventData {
    private fun at(day: Int, hour: Int, minute: Int): Instant = LocalDateTime.of(2026, 12, day, hour, minute).atZone(ZONE).toInstant()

    private fun ref(id: Long, key: String = "") = OccurrenceRef(ObjectId(id), key)

    private fun detail(
        id: Long,
        calendar: Long,
        title: String,
        time: EventTime,
        key: String = "",
        recurrence: RecurrenceInfo = RecurrenceInfo.None,
        reminders: List<ReminderSpec> = listOf(ReminderSpec.BeforeStart(15)),
        location: String? = null,
        description: String? = null,
        canEdit: Boolean = true,
        isInvitation: Boolean = false,
        hasConflict: Boolean = false,
        uploadRejected: Boolean = false,
    ) = EventDetail(
        ref = ref(id, key),
        calendarId = CalendarId(calendar),
        title = title,
        time = time,
        description = description,
        location = location,
        reminders = reminders,
        recurrence = recurrence,
        canEdit = canEdit,
        canDelete = canEdit,
        isInvitation = isInvitation,
        hasConflict = hasConflict,
        uploadRejected = uploadRejected,
    )

    val normal = detail(
        11, 2, "Teamrunde",
        EventTime.Timed(at(10, 10, 0), at(10, 11, 0), ZONE.id),
        location = "Besprechungsraum 2, Beispielstraße 5, Musterstadt",
        description = "Wochenplanung, Urlaubsvertretung und offene Punkte aus der letzten Runde.",
        reminders = listOf(ReminderSpec.BeforeStart(15), ReminderSpec.Kept("alarm-2", visible = true)),
    )

    val series = detail(
        12, 1, "Chorprobe",
        EventTime.Timed(at(10, 18, 30), at(10, 20, 0), ZONE.id),
        key = "20261210T183000",
        recurrence = RecurrenceInfo.Representable(
            RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.THURSDAY), end = RecurrenceEnd.Until(LocalDate.of(2027, 6, 30))),
        ),
        reminders = listOf(ReminderSpec.BeforeStart(15), ReminderSpec.BeforeStart(1440)),
        location = "Gemeindehaus",
    )

    val readOnly = detail(
        13, 5, "Schulfest",
        EventTime.Timed(at(12, 14, 0), at(12, 18, 0), ZONE.id),
        canEdit = false,
        reminders = emptyList(),
        location = "Beispielschule, Schulstraße 1",
    )

    val invitation = detail(
        14, 4, "Elternabend",
        EventTime.Timed(at(14, 19, 0), at(14, 21, 0), ZONE.id),
        canEdit = false,
        isInvitation = true,
        description = "Einladung von Anna Muster.",
    )

    val conflict = detail(
        15, 1, "Zahnarzt",
        EventTime.Timed(at(11, 9, 30), at(11, 10, 15), ZONE.id),
        hasConflict = true,
    )

    val rejected = detail(
        16, 2, "Projektbesprechung",
        EventTime.Timed(at(15, 13, 0), at(15, 14, 30), ZONE.id),
        uploadRejected = true,
        location = "Raum 4",
    )

    /** Long title, location and description; several days; a rule the form cannot show; a lot of reminders. */
    val long = detail(
        17, 1,
        "Jahresplanung der Abteilung mit allen Standorten, Gästen aus den Partnerfirmen und dem gemeinsamen Abendessen am Ende",
        EventTime.AllDay(LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 16)),
        recurrence = RecurrenceInfo.Custom("FREQ=YEARLY;BYMONTH=12;BYDAY=2MO"),
        reminders = listOf(
            ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)),
            ReminderSpec.AllDayAt(7, LocalTime.of(9, 0)),
            ReminderSpec.Kept("custom", visible = true),
            ReminderSpec.Kept("mail", visible = false),
        ),
        location = "Konferenzzentrum Beispielhausen, Hauptgebäude, Erdgeschoss, Saal Nord, Zufahrt über die Musterallee",
        description = "Bitte vorher lesen: Jahresbericht, Budgetentwurf, Personalplanung und die Liste der offenen Anfragen. " +
            "Unterlagen liegen im gemeinsamen Ordner. Rückfragen bitte bis Freitag an das Sekretariat.\n\nParkplätze sind begrenzt.",
    )

    val shared = detail(
        18, 4, "Familienabend",
        EventTime.Timed(at(13, 19, 0), at(13, 22, 0), ZONE.id),
        key = "20261213T190000",
        recurrence = RecurrenceInfo.Representable(RecurrenceSpec(Frequency.MONTHLY, monthlyMode = MonthlyMode.ByNthWeekday(2, DayOfWeek.SUNDAY))),
        location = "Zuhause",
    )

    val all: List<EventDetail> = listOf(normal, series, readOnly, invitation, conflict, rejected, long, shared)
}

/**
 * A placeholder for the main view below the screens: the scenarios only show the event screens. It can open the series
 * and a new form again, so the effect of a deletion and of "Rückgängig" can be seen.
 */
@Composable
private fun MainPlaceholder(screens: EventScreens, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(NcTheme.colors.bg).statusBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Hier läge die Hauptansicht.", style = NcTheme.type.body, color = NcTheme.colors.label2)
        NcButton("Chorprobe öffnen", { screens.openDetail(EventData.series.ref) }, style = NcButtonStyle.Tonal)
        NcButton("Neuer Termin", { screens.openNewForm() }, style = NcButtonStyle.Tonal)
        NcButton("Zurück zur Galerie", onBack, style = NcButtonStyle.Outlined)
    }
}

/**
 * `AppRoot` with the event screens on a fake platform with the fixed time. [start] opens the screen (and an overlay) before
 * the first frame; [configure] runs once the first screen exists (a form has loaded after it).
 */
@Composable
private fun EventScenarioHost(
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
            details.value = EventData.all.associateBy { it.ref }
        }
        val controller = AppController(platform, scope, time)
        val screens = EventScreens(controller, scope, time)
        start(controller, screens)
        controller to screens
    }
    val (controller, screens) = env
    LaunchedEffect(env) { configure(controller, screens) }
    AppRoot(controller) { route ->
        if (screens.handles(route)) EventRoute(route, screens) else MainPlaceholder(screens, onBack)
    }
}
