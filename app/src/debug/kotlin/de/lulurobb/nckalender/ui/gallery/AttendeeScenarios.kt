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
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeCandidate
import de.lulurobb.nckalender.model.event.AttendeeSource
import de.lulurobb.nckalender.model.event.AttendeeStatus
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.AppRoot
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.detail.EventRoute
import de.lulurobb.nckalender.ui.detail.EventScreens
import de.lulurobb.nckalender.ui.form.FormModel
import de.lulurobb.nckalender.ui.theme.NcTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The scenarios of attendees and invitations (S2-6, TN-01 to TN-04, DESIGN 6.8, 6.9): the form with attendees and the search dialog
 * (hits, typed mail address, offline), the detail with the answers, and an invitation in each answer state (open, accepted, maybe,
 * declined, series, imported and therefore read-only). Invented people with example.org addresses only.
 * Ids: `adb shell am start -n de.lulurobb.nckalender/.ui.gallery.GalleryActivity -e scenario <id>`.
 */
internal object AttendeeScenarios {

    private const val GROUP = "Termin: Teilnehmer und Einladungen"

    val all: List<Scenario> = listOf(
        Scenario("form-attendees", GROUP, "Formular: Teilnehmer mit Warnung zu externen Adressen") {
            // Added after the form is on screen, like in the dialog: the form then scrolls to the warning below the chips.
            AttendeeHost(it, configure = { _, screens ->
                val form = formOf(screens)
                delay(500)
                form.attendees.add(AttendeeCandidate("lea.extern@example.org", null, AttendeeSource.CONTACT))
            }) { _, screens ->
                screens.openEditForm(People.own.ref, SeriesScope.ALL)
            }
        },
        Scenario("form-attendees-search", GROUP, "Dialog Teilnehmer hinzufügen: Treffer bei Nutzern und Kontakten (\"an\")") {
            AttendeeHost(it, configure = { _, screens ->
                formOf(screens).attendees.apply {
                    openPicker()
                    setQuery("an")
                }
            }) { _, screens -> screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null) }
        },
        Scenario("form-attendees-mail", GROUP, "Dialog Teilnehmer hinzufügen: eingetippte E-Mail-Adresse") {
            AttendeeHost(it, configure = { _, screens ->
                formOf(screens).attendees.apply {
                    openPicker()
                    setQuery("jonas@example.org")
                }
            }) { _, screens -> screens.openEditForm(People.own.ref, SeriesScope.ALL) }
        },
        Scenario("form-attendees-offline", GROUP, "Dialog Teilnehmer hinzufügen: ohne Verbindung, nur E-Mail-Adresse") {
            AttendeeHost(it, offline = true, configure = { _, screens ->
                formOf(screens).attendees.apply {
                    openPicker()
                    setQuery("mia@example.org")
                }
            }) { _, screens -> screens.openNewForm(NOW_LOCAL.plusHours(1).withMinute(0), null) }
        },
        Scenario("detail-attendees", GROUP, "Detail: eigener Termin, Antworten der Teilnehmer") {
            AttendeeHost(it) { controller, _ -> controller.openDetail(People.own.ref) }
        },
        Scenario("detail-invitation-open", GROUP, "Detail: Einladung, noch nicht beantwortet") {
            AttendeeHost(it) { controller, _ -> controller.openDetail(People.invitation(41, AttendeeStatus.NEEDS_ACTION).ref) }
        },
        Scenario("detail-invitation-accepted", GROUP, "Detail: Einladung, zugesagt") {
            AttendeeHost(it) { controller, _ -> controller.openDetail(People.invitation(42, AttendeeStatus.ACCEPTED).ref) }
        },
        Scenario("detail-invitation-maybe", GROUP, "Detail: Einladung, vielleicht") {
            AttendeeHost(it) { controller, _ -> controller.openDetail(People.invitation(43, AttendeeStatus.TENTATIVE).ref) }
        },
        Scenario("detail-invitation-declined", GROUP, "Detail: Einladung, abgesagt") {
            AttendeeHost(it) { controller, _ -> controller.openDetail(People.invitation(44, AttendeeStatus.DECLINED).ref) }
        },
        Scenario("detail-invitation-series", GROUP, "Detail: Einladung zu einer Serie (Antwort gilt für alle)") {
            AttendeeHost(it) { controller, _ -> controller.openDetail(People.invitation(45, AttendeeStatus.NEEDS_ACTION, series = true).ref) }
        },
        Scenario("detail-invitation-imported", GROUP, "Detail: importierte Einladung, nur lesbar") {
            AttendeeHost(it) { controller, _ -> controller.openDetail(People.invitation(46, AttendeeStatus.NEEDS_ACTION, answerable = false).ref) }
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

private object People {
    private fun at(day: Int, hour: Int): Instant = LocalDateTime.of(2026, 12, day, hour, 0).atZone(ZONE).toInstant()

    val me = Attendee("anna@example.org", "Anna Muster", AttendeeStatus.ACCEPTED, isOrganizer = true, isUser = true)

    val directory = listOf(
        AttendeeCandidate("jan.beispiel@example.org", "Jan Beispiel", AttendeeSource.USER),
        AttendeeCandidate("hannah@example.org", "Hannah Probe", AttendeeSource.USER),
        AttendeeCandidate("andreas.kontakt@example.org", "Andreas Kontakt", AttendeeSource.CONTACT),
        AttendeeCandidate("praxis@example.org", "Praxis am Hang", AttendeeSource.CONTACT),
    )

    private fun detail(id: Long, title: String, day: Int, attendees: List<Attendee>) = EventDetail(
        ref = OccurrenceRef(ObjectId(id), ""),
        calendarId = CalendarId(1),
        title = title,
        time = EventTime.Timed(at(day, 14), at(day, 15), ZONE.id),
        description = null,
        location = "Besprechungsraum 2",
        reminders = listOf(ReminderSpec.BeforeStart(15)),
        recurrence = RecurrenceInfo.None,
        canEdit = true,
        canDelete = true,
        isInvitation = false,
        hasConflict = false,
        uploadRejected = false,
        attendees = attendees,
    )

    val own = detail(
        40, "Projektrunde", 10,
        listOf(
            me,
            Attendee("jan.beispiel@example.org", "Jan Beispiel", AttendeeStatus.ACCEPTED),
            Attendee("hannah@example.org", "Hannah Probe", AttendeeStatus.DECLINED),
            Attendee("andreas.kontakt@example.org", "Andreas Kontakt", AttendeeStatus.TENTATIVE),
            Attendee("gast@example.org", null, AttendeeStatus.NEEDS_ACTION),
        ),
    )

    fun invitation(id: Long, answer: AttendeeStatus, series: Boolean = false, answerable: Boolean = true): EventDetail {
        val organizer = Attendee("jan.beispiel@example.org", "Jan Beispiel", AttendeeStatus.ACCEPTED, isOrganizer = true)
        val recurrence = if (series) {
            RecurrenceInfo.Representable(de.lulurobb.nckalender.model.event.RecurrenceSpec(Frequency.WEEKLY))
        } else {
            RecurrenceInfo.None
        }
        return detail(
            id, if (series) "Wöchentliche Abstimmung" else "Planungstreffen", 11,
            listOf(organizer, Attendee("anna@example.org", "Anna Muster", answer, isUser = true), Attendee("hannah@example.org", "Hannah Probe", AttendeeStatus.ACCEPTED)),
        ).copy(
            canEdit = false,
            canDelete = false,
            isInvitation = true,
            organizerName = organizer.name,
            canAnswer = answerable,
            ownAnswer = answer,
            recurrence = recurrence,
        )
    }

    val all: List<EventDetail> by lazy {
        listOf(own) + (41L..46L).map { id ->
            when (id) {
                41L -> invitation(id, AttendeeStatus.NEEDS_ACTION)
                42L -> invitation(id, AttendeeStatus.ACCEPTED)
                43L -> invitation(id, AttendeeStatus.TENTATIVE)
                44L -> invitation(id, AttendeeStatus.DECLINED)
                45L -> invitation(id, AttendeeStatus.NEEDS_ACTION, series = true)
                else -> invitation(id, AttendeeStatus.NEEDS_ACTION, answerable = false)
            }
        }
    }
}

@Composable
private fun AttendeeHost(
    onBack: () -> Unit,
    offline: Boolean = false,
    configure: suspend (AppController, EventScreens) -> Unit = { _, _ -> },
    start: (AppController, EventScreens) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val env = remember {
        val time = TimeSource(Clock.fixed(NOW, ZONE)) { ZONE }
        val platform = FakeAppPlatform(time).apply {
            account.value = FakeData.account
            calendars.value = FakeData.calendarInfos
            details.value = People.all.associateBy { it.ref }
            attendeeDirectory = People.directory
            attendeeSearchOffline = offline
            if (offline) syncOverview.value = syncOverview.value.copy(offline = true)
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
