package de.lulurobb.nckalender.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import de.lulurobb.nckalender.ui.map.LocationPickerModel
import de.lulurobb.nckalender.ui.map.LocationPickerRoute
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
 * The entry of the event screens for the app (9.1): detail, form, recurrence and map screen with the app controller around
 * them. The wiring creates one instance next to the `AppController` (same lifetime, so an open form survives
 * rotation) and draws `EventRoute(route, screens)` for the routes [handles].
 *
 * - Opening: [openDetail] for a tap on an event, [openNewForm] for the plus button, the draft and the long press
 *   (GE-02, GE-08, GE-15), [openEditForm] after the scope question of the detail view.
 * - Sessions: every open form is a [FormModel] under its [FormSessionId], every detail screen a [DetailModel] under its event;
 *   both live on the app scope and leave when their entry leaves the stack. The map screen "Ort wählen" (TE-03) has at most one
 *   [LocationPickerModel], created when the screen has been pushed from the form on top and dropped when it leaves the stack;
 *   without that session [pickerModel] is null and the route draws nothing. A route of a session this object does not know (a plain `controller.openForm(id)`) gets a new event.
 * - [onResolveConflict] is the link to the conflict dialog (SY-08, AP-22b); without it the conflict notice of the detail
 *   view opens the sync details, as the rejected-upload notice does.
 */
class EventScreens(
    val controller: AppController,
    private val scope: CoroutineScope,
    private val time: TimeSource = TimeSource(),
    private val onResolveConflict: ((OccurrenceRef) -> Unit)? = null,
) : EventHost {

    /** A model with the job of its own coroutines, so its flows end when its screen has left the stack. */
    private class Session<M>(val model: M, val job: Job)

    private val sessions = mutableMapOf<FormSessionId, Session<FormModel>>()
    private val details = mutableMapOf<OccurrenceRef, Session<DetailModel>>()
    private var picker: Session<LocationPickerModel>? = null
    private var nextSession = FIRST_SESSION

    init {
        // A screen that leaves the stack (saved, discarded, deleted) takes its state holder with it. The models live on the app scope,
        // so a rotation keeps them: open dialogs and a running delete still reach their model.
        scope.launch {
            controller.state
                .map { state ->
                    Triple(
                        state.stack.filterIsInstance<InAppScreen.Form>().map { it.session }.toSet(),
                        state.stack.filterIsInstance<InAppScreen.Detail>().map { it.ref }.toSet(),
                        InAppScreen.LocationPicker in state.stack,
                    )
                }
                .distinctUntilChanged()
                .collect { (forms, refs, pickerOpen) ->
                    if (!pickerOpen) dropPicker()
                    sessions.keys.filter { it !in forms }.forEach { sessions.remove(it)?.job?.cancel() }
                    details.keys.filter { it !in refs }.forEach { details.remove(it)?.job?.cancel() }
                }
        }
    }

    /** The number of live models (tests check that nothing leaks). */
    internal val sessionCount: Int get() = sessions.size + details.size + (if (picker != null) 1 else 0)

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

    /** Opens the form "Neuer Termin" with the copy [fields] of an event (TE-09): the new event is saved only from the form. */
    override fun openDuplicate(fields: EventFields) {
        openForm(FormTarget.New(prefill = fields, duplicate = true))
    }

    /** Opens the form for an existing event in [scope] (WH-05); [SeriesScope.ALL] for an event that is not a series. */
    fun openEditForm(ref: OccurrenceRef, scope: SeriesScope) = openForm(FormTarget.Edit(ref, scope))

    /**
     * The session ids are unique for the life of this object (which lives as long as the controller) and never an id that is on the
     * stack or known. A push the controller refuses (the setup screens are showing) leaves no session behind.
     */
    private fun openForm(target: FormTarget) {
        val onStack = controller.state.value.stack.filterIsInstance<InAppScreen.Form>().map { it.session }
        while (FormSessionId(nextSession) in sessions || FormSessionId(nextSession) in onStack) nextSession++
        val session = FormSessionId(nextSession++)
        sessions[session] = newSession(target)
        controller.openForm(session)
        if (controller.state.value.stack.none { it == InAppScreen.Form(session) }) sessions.remove(session)?.job?.cancel()
    }

    private fun newSession(target: FormTarget): Session<FormModel> {
        val job = SupervisorJob(scope.coroutineContext[Job])
        val model = FormModel(controller.platform, CoroutineScope(scope.coroutineContext + job), time, controller.messages, target, saveScope = scope)
        return Session(model, job)
    }

    /** The form model of [session]; an unknown session gets a new event (the gallery and `controller.openForm` use this). */
    fun formModel(session: FormSessionId): FormModel = sessions.getOrPut(session) { newSession(FormTarget.New()) }.model

    /** The detail model of the stack entry [ref]: one per entry, kept while the entry is on the stack (rotation, a form above it). */
    fun detailModel(ref: OccurrenceRef): DetailModel = details.getOrPut(ref) {
        val job = SupervisorJob(scope.coroutineContext[Job])
        Session(DetailModel(controller.platform, CoroutineScope(scope.coroutineContext + job), time, controller.messages, ref), job)
    }.model

    /** The form on the stack (the last one): the form itself, or the one below the recurrence screen. */
    fun currentForm(): FormModel? {
        val session = controller.state.value.stack.filterIsInstance<InAppScreen.Form>().lastOrNull()?.session ?: return null
        return formModel(session)
    }

    /**
     * The model of the map screen while the screen is open, else null: the model is made by [openLocationPicker] only, never while a
     * screen is drawn (a screen that is on its way out would otherwise bring a new model, and its search, to life).
     */
    fun pickerModel(): LocationPickerModel? = picker?.model

    private fun newPicker(initialText: String): Session<LocationPickerModel> {
        val job = SupervisorJob(scope.coroutineContext[Job])
        return Session(LocationPickerModel(controller.platform, CoroutineScope(scope.coroutineContext + job), initialText), job)
    }

    private fun dropPicker() {
        picker?.job?.cancel()
        picker = null
    }

    /** True for the routes this object draws. */
    fun handles(route: AppRoute): Boolean =
        route is AppRoute.Detail || route is AppRoute.Form || route is AppRoute.Recurrence || route is AppRoute.LocationPicker

    // ---- EventHost ----

    override fun back() = controller.popScreen()

    override fun backFrom(screen: InAppScreen) {
        controller.popScreenIf(screen)
    }

    override fun closeForm() {
        controller.onBack()
    }

    override fun formDone() = controller.popScreen()

    override fun setFormDirty(dirty: Boolean) = controller.setFormDirty(dirty)

    override fun openRecurrence() = controller.openRecurrence()

    /**
     * Opens the map screen "Ort wählen" (TE-03) with the location text of the form on top; nothing happens when the top of the stack is not a form.
     * The model, which starts its search at once, is made only after the controller took the push: a push it refuses leaves no model
     * (and no request) behind.
     */
    override fun openLocationPicker() {
        if (controller.state.value.stack.lastOrNull() !is InAppScreen.Form) return
        val form = currentForm() ?: return
        val text = form.state.value.location
        dropPicker()
        controller.openLocationPicker()
        if (InAppScreen.LocationPicker !in controller.state.value.stack) return
        picker = newPicker(text)
    }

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
 * Draws the detail, the form, the recurrence or the map screen of [route] (9.1). The caller draws everything else; ask
 * [EventScreens.handles] first. The models are created per route entry: the detail model with the screen, the form model
 * with its session, the recurrence screen and the map screen (TE-03) work on the form below them.
 */
@Composable
fun EventRoute(route: AppRoute, screens: EventScreens, modifier: Modifier = Modifier) {
    when (route) {
        is AppRoute.Detail -> {
            DetailRoute(screens.detailModel(route.ref), screens, modifier, screens.zone)
        }
        is AppRoute.Form -> FormRoute(screens.formModel(route.session), screens, modifier, screens.today, screens.zone)
        AppRoute.Recurrence -> screens.currentForm()?.let { RecurrenceRoute(it.recurrence, screens, modifier, screens.zone) }
        AppRoute.LocationPicker -> {
            // The model leaves with the screen: the exit animation keeps showing the last one (its work is cancelled by then).
            val current = screens.pickerModel()
            var shown by remember { mutableStateOf(current) }
            if (current != null) shown = current
            val form = screens.currentForm()
            val model = shown
            if (form != null && model != null) {
                LocationPickerRoute(
                    model = model,
                    onBack = { screens.backFrom(InAppScreen.LocationPicker) },
                    onApply = {
                        form.applyPickedLocation(it)
                        screens.backFrom(InAppScreen.LocationPicker)
                    },
                    modifier = modifier,
                )
            }
        }
        else -> Unit
    }
}
