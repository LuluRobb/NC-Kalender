package de.lulurobb.nckalender.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.state.AppSheet
import de.lulurobb.nckalender.state.FormSessionId
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.state.MainTab
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.form.FormModel
import de.lulurobb.nckalender.ui.form.FormRoute
import de.lulurobb.nckalender.ui.form.FormTarget
import de.lulurobb.nckalender.ui.form.RecurrenceRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The entry of the event screens for the app (9.1): detail, form and recurrence screen with the app controller around
 * them. The wiring creates one instance next to the `AppController` (same lifetime, so an open form survives
 * rotation) and draws `EventRoute(route, screens)` for the routes [handles].
 *
 * - Opening: [openDetail] for a tap on an event, [openNewForm] for the plus button, the draft and the long press
 *   (GE-02, GE-08, GE-15), [openEditForm] after the scope question of the detail view.
 * - Form sessions: every open form is a [FormModel] under its [FormSessionId]; a session leaves when its screen leaves
 *   the stack. A route of a session this object does not know (a plain `controller.openForm(id)`) gets a new event.
 * - [onResolveConflict] is the link to the conflict dialog (SY-08, AP-22b); without it the conflict notice of the detail
 *   view opens the sync details, as the rejected-upload notice does.
 */
class EventScreens(
    val controller: AppController,
    private val scope: CoroutineScope,
    private val time: TimeSource = TimeSource(),
    private val onResolveConflict: ((OccurrenceRef) -> Unit)? = null,
) : EventHost {

    /** A form model with the job of its own coroutines, so the model's flows end when its screen has left the stack. */
    private class Session(val model: FormModel, val job: Job)

    private val sessions = mutableMapOf<FormSessionId, Session>()
    private var nextSession = FIRST_SESSION

    init {
        // A form that leaves the stack (saved, discarded) takes its state holder with it.
        scope.launch {
            controller.state
                .map { state -> state.stack.filterIsInstance<InAppScreen.Form>().map { it.session }.toSet() }
                .distinctUntilChanged()
                .collect { open ->
                    val gone = sessions.keys.filter { it !in open }
                    gone.forEach { sessions.remove(it)?.job?.cancel() }
                }
        }
    }

    /** The clock of the screens; the zone is read at every use (a changed system zone applies at once). */
    val timeSource: TimeSource get() = time

    val zone: () -> ZoneId = { time.zone }

    val today: () -> LocalDate = { time.today() }

    // ---- Opening ----

    fun openDetail(ref: OccurrenceRef) = controller.openDetail(ref)

    /**
     * Opens the form for a new event (TE-15, ER-02): [start] and [end] null = next full hour and the default duration. [prefill]
     * is for "Zum Kalender hinzufügen" (IM-03).
     */
    fun openNewForm(start: LocalDateTime? = null, end: LocalDateTime? = null, allDay: Boolean = false, prefill: EventFields? = null) {
        openForm(FormTarget.New(start, end, allDay, prefill))
    }

    /** Opens the form for an existing event in [scope] (WH-05); [SeriesScope.ALL] for an event that is not a series. */
    fun openEditForm(ref: OccurrenceRef, scope: SeriesScope) = openForm(FormTarget.Edit(ref, scope))

    private fun openForm(target: FormTarget) {
        val session = FormSessionId(nextSession++)
        sessions[session] = newSession(target)
        controller.openForm(session)
    }

    private fun newSession(target: FormTarget): Session {
        val job = SupervisorJob(scope.coroutineContext[Job])
        val model = FormModel(controller.platform, CoroutineScope(scope.coroutineContext + job), time, controller.messages, target)
        return Session(model, job)
    }

    /** The form model of [session]; an unknown session gets a new event (the gallery and `controller.openForm` use this). */
    fun formModel(session: FormSessionId): FormModel = sessions.getOrPut(session) { newSession(FormTarget.New()) }.model

    /** The detail model of [ref] on [scope] (the scope of the screen, so its flows end with the screen). */
    fun detailModel(ref: OccurrenceRef, scope: CoroutineScope): DetailModel =
        DetailModel(controller.platform, scope, time, controller.messages, ref)

    /** The form on the stack (the last one): the form itself, or the one below the recurrence screen. */
    fun currentForm(): FormModel? {
        val session = controller.state.value.stack.filterIsInstance<InAppScreen.Form>().lastOrNull()?.session ?: return null
        return formModel(session)
    }

    /** True for the routes this object draws. */
    fun handles(route: AppRoute): Boolean = route is AppRoute.Detail || route is AppRoute.Form || route is AppRoute.Recurrence

    // ---- EventHost ----

    override fun back() = controller.popScreen()

    override fun closeForm() {
        controller.onBack()
    }

    override fun formDone() = controller.popScreen()

    override fun setFormDirty(dirty: Boolean) = controller.setFormDirty(dirty)

    override fun openRecurrence() = controller.openRecurrence()

    override fun showDialog(dialog: AppDialog) = controller.showDialog(dialog)

    override fun showSheet(sheet: AppSheet) = controller.showSheet(sheet)

    override fun closeSheet() = controller.closeSheet()

    override fun openForm(ref: OccurrenceRef, scope: SeriesScope) = openEditForm(ref, scope)

    override fun openSyncDetails() {
        // The detail screen is the top of the stack: leave it, then the settings tab with the sync page (SY-10).
        controller.popScreen()
        controller.selectTab(MainTab.SETTINGS)
        controller.openSettingsPage(SettingsPage.SYNC)
    }

    override fun resolveConflict(ref: OccurrenceRef) {
        val handler = onResolveConflict
        if (handler != null) handler(ref) else openSyncDetails()
    }

    private companion object {
        const val FIRST_SESSION = 1L
    }
}

/**
 * Draws the detail, the form or the recurrence screen of [route] (9.1). The caller draws everything else; ask
 * [EventScreens.handles] first. The models are created per route entry: the detail model with the screen, the form model
 * with its session, the recurrence screen shows the model of the form below it.
 */
@Composable
fun EventRoute(route: AppRoute, screens: EventScreens, modifier: Modifier = Modifier) {
    when (route) {
        is AppRoute.Detail -> {
            val scope = rememberCoroutineScope()
            val model = remember(route.ref, screens) { screens.detailModel(route.ref, scope) }
            DetailRoute(model, screens, modifier, screens.zone)
        }
        is AppRoute.Form -> FormRoute(screens.formModel(route.session), screens, modifier, screens.today, screens.zone)
        AppRoute.Recurrence -> screens.currentForm()?.let { RecurrenceRoute(it.recurrence, screens, modifier, screens.zone) }
        else -> Unit
    }
}
