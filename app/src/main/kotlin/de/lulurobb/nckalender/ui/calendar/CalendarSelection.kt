package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.ChangeKind
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.state.toMessage
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.viewlogic.gesture.ActiveSelection
import de.lulurobb.nckalender.viewlogic.gesture.EndReason
import de.lulurobb.nckalender.viewlogic.gesture.GestureConfig
import de.lulurobb.nckalender.viewlogic.gesture.GestureEffect
import de.lulurobb.nckalender.viewlogic.gesture.GestureInput
import de.lulurobb.nckalender.viewlogic.gesture.GestureResult
import de.lulurobb.nckalender.viewlogic.gesture.WeekGestureMachine
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * The question "which events of the series are changed?" after a gesture changed a recurring event (WH-05, GE-03,
 * 9.9): [allowed] are the scopes the platform offers for this change ([de.lulurobb.nckalender.state.AppPlatform.allowedScopes]).
 * "Abbrechen" ([CalendarModel.cancelSeriesQuestion]) keeps the old state ([oldTime]).
 */
data class SeriesQuestion(
    val ref: OccurrenceRef,
    val newTime: EventTime,
    val oldTime: EventTime,
    val allowed: Set<SeriesScope>,
)

/**
 * The selection part of the [CalendarModel] (AP-19b, 9.7, 9.2, 9.9): it owns the [WeekGestureMachine], applies the
 * effects that concern data (the selection to draw, saving a change with the series question and the "Termin geaendert"
 * message with undo, the persisted draft hint, paging) and hands the rest (haptics, swipe offset, zoom, auto-scroll,
 * opening the detail view or the form) back to the Compose adapter in the returned [GestureResult].
 *
 * Optimistic state (9.7): while a change is pending and after it was committed, [overrides] puts the changed time
 * into the layout of the other blocks (`WeekGridLayout.build(overrides = ...)`), until the platform delivers the
 * saved event; a refusal or a cancelled series question removes it. All calls come from the main thread.
 */
internal class CalendarSelectionPart(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val time: TimeSource,
    private val messages: AppMessages,
    private val pageBy: (Int) -> Unit,
) {
    private val mutableSelection = MutableStateFlow<ActiveSelection?>(null)
    private val mutableQuestion = MutableStateFlow<SeriesQuestion?>(null)
    private val mutableOverrides = MutableStateFlow<Map<OccurrenceRef, EventTime>>(emptyMap())

    /** The draft, event or bar to draw (GE-02, GE-03, GE-09), null without one. */
    val selection: StateFlow<ActiveSelection?> = mutableSelection.asStateFlow()

    /** The open series question, null without one. */
    val seriesQuestion: StateFlow<SeriesQuestion?> = mutableQuestion.asStateFlow()

    /** Changed times that the layout applies before the data arrives. */
    val overrides: StateFlow<Map<OccurrenceRef, EventTime>> = mutableOverrides.asStateFlow()

    private var machine: WeekGestureMachine? = null
    private var configKey: List<Any> = emptyList()
    private var geometryProvider: (() -> GridGeometry)? = null
    private var lastGeometry: GridGeometry? = null
    private val committed = HashMap<OccurrenceRef, EventTime>()
    private var selectionOverride: Pair<OccurrenceRef, EventTime>? = null

    fun attachGeometry(provider: () -> GridGeometry) {
        geometryProvider = provider
    }

    fun detachGeometry(provider: () -> GridGeometry) {
        if (geometryProvider === provider) geometryProvider = null
    }

    /**
     * Feeds one input of the adapter. The geometry must be the one of this very moment. [densityPx] and
     * [bottomInsetPx] (the navigation bar over the time axis, for auto-scroll) become the thresholds of the machine.
     */
    fun onInput(input: GestureInput, geometry: GridGeometry, densityPx: Float, bottomInsetPx: Float): GestureResult {
        lastGeometry = geometry
        return run(input, geometry, machineFor(densityPx, bottomInsetPx))
    }

    /** Ends the selection for [reason] (GE-01, GE-03). Without a selection nothing happens. */
    fun end(reason: EndReason) {
        if (mutableSelection.value == null) return
        send(GestureInput.EndSelection(reason))
    }

    /** The app comes back: a changed series event that was kept asks its question now (9.2, 14.1 Nr. 5). */
    fun resume() {
        if (mutableSelection.value == null) return
        send(GestureInput.Resume)
    }

    val hasSelection: Boolean get() = mutableSelection.value != null

    private fun send(input: GestureInput) {
        val geometry = geometryProvider?.invoke() ?: lastGeometry ?: return
        val machine = machine ?: return
        run(input, geometry, machine)
    }

    private fun machineFor(densityPx: Float, bottomInsetPx: Float): WeekGestureMachine {
        val settings = platform.settings.value
        val key = listOf(densityPx, bottomInsetPx, settings.defaultDurationMinutes)
        val current = machine
        if (current != null && key == configKey) return current
        val config = GestureConfig.fromDensity(densityPx, settings.defaultDurationMinutes)
            .copy(autoScrollBottomInsetPx = bottomInsetPx)
        configKey = key
        if (current != null) {
            current.config = config
            return current
        }
        return WeekGestureMachine(config, settings.draftHintDone).also { machine = it }
    }

    private fun run(input: GestureInput, geometry: GridGeometry, machine: WeekGestureMachine): GestureResult {
        val result = machine.onInput(input, geometry, time.zone)
        val ui = ArrayList<GestureEffect>(result.effects.size)
        for (effect in result.effects) {
            when (effect) {
                is GestureEffect.ShowSelection -> show(effect.selection)
                is GestureEffect.CommitChange -> commit(effect, time.zone)
                GestureEffect.DraftHintDone -> platform.updateSettings { if (it.draftHintDone) it else it.copy(draftHintDone = true) }
                is GestureEffect.Page -> pageBy(effect.delta)
                else -> ui += effect
            }
        }
        publishOverrides()
        return GestureResult(ui, result.consume)
    }

    private fun show(selection: ActiveSelection?) {
        mutableSelection.value = selection
        selectionOverride = when (selection) {
            is ActiveSelection.Event -> selection.pendingTime?.let { selection.ref to it }
            is ActiveSelection.Bar -> selection.pendingTime?.let { selection.ref to it }
            else -> null
        }
    }

    private fun publishOverrides() {
        val own = selectionOverride
        val all = if (own == null) committed.toMap() else committed.toMap() + own
        if (all != mutableOverrides.value) mutableOverrides.value = all
    }

    // ---- Saving (9.7, 9.9) ----

    private fun commit(effect: GestureEffect.CommitChange, zone: ZoneId) {
        committed[effect.ref] = effect.newTime
        if (!effect.isRecurring) {
            save(effect.ref, SeriesScope.THIS, effect.newTime)
            return
        }
        scope.launch {
            val dayShift = dayOf(effect.newTime, zone) != dayOf(effect.oldTime, zone)
            val allowed = platform.allowedScopes(effect.ref, dayShift)
            if (allowed.isEmpty()) {
                messages.post(UiMessage.ChangeRejected(ChangeRejection.SCOPE_NOT_ALLOWED))
                forget(effect.ref)
            } else {
                mutableQuestion.value = SeriesQuestion(effect.ref, effect.newTime, effect.oldTime, allowed)
            }
        }
    }

    private fun dayOf(time: EventTime, zone: ZoneId) = when (time) {
        is EventTime.Timed -> time.start.atZone(zone).toLocalDate()
        is EventTime.AllDay -> time.start
    }

    /** "Nur dieser Termin" and the other answers of the series question. */
    fun answer(chosen: SeriesScope) {
        val question = mutableQuestion.value ?: return
        mutableQuestion.value = null
        if (chosen !in question.allowed) {
            forget(question.ref)
            return
        }
        save(question.ref, chosen, question.newTime)
    }

    /** "Abbrechen": the event goes back to its old state (WH-05). */
    fun cancelQuestion() {
        val question = mutableQuestion.value ?: return
        mutableQuestion.value = null
        forget(question.ref)
    }

    private fun save(ref: OccurrenceRef, scopeOfChange: SeriesScope, newTime: EventTime) {
        scope.launch {
            val result: ChangeResult = try {
                platform.moveEvent(ref, scopeOfChange, newTime)
            } catch (e: CancellationException) {
                forget(ref, newTime)
                throw e
            }
            messages.post(result.toMessage(ChangeKind.CHANGED))
            if (result is ChangeResult.Rejected) {
                forget(ref, newTime)
            } else {
                // The data usually arrives on its own; the override only bridges the gap.
                delay(SETTLE_MILLIS)
                forget(ref, newTime)
            }
        }
    }

    /** Drops the committed override of [ref]; with [expected] only when it still is that time (a newer change stays). */
    private fun forget(ref: OccurrenceRef, expected: EventTime? = null) {
        if (expected == null || committed[ref] == expected) committed.remove(ref)
        publishOverrides()
    }

    private companion object {
        /** How long the changed time stays as an override after a successful save when the data does not arrive. */
        const val SETTLE_MILLIS = 2_000L
    }
}
