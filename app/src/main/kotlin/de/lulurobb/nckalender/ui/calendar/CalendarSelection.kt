package de.lulurobb.nckalender.ui.calendar

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
 * saved event ([onOccurrences] drops it as soon as an emission carries the new time, or, after the save went through,
 * any other time: an undo); a refusal, an error or a cancelled series question removes it at once. A timer
 * ([SAFETY_MILLIS]) is only the safety net for a platform that never emits. All calls come from the main thread.
 *
 * Effects for the screen that a call without a pointer event produces (ending a selection by back, tab, background or
 * a view change: `AutoScroll(0)`, haptics) are published in [effects]; the route hands them to the adapter.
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

    private val mutableEffects = MutableSharedFlow<GestureEffect>(extraBufferCapacity = 32)

    /** The effects for the screen of calls that do not come from a pointer event (see the class comment). */
    val effects: SharedFlow<GestureEffect> = mutableEffects.asSharedFlow()

    private var machine: WeekGestureMachine? = null
    private var configDensity = Float.NaN
    private var configInset = Float.NaN
    private var configDuration = -1
    private var geometryProvider: (() -> GridGeometry)? = null
    private var lastGeometry: GridGeometry? = null
    private val committed = HashMap<OccurrenceRef, EventTime>()

    /** Changes whose save went through: the next emission of such an event that does not carry the new time is an undo. */
    private val saved = HashSet<OccurrenceRef>()
    private var scopeLookups = 0
    private val afterSettled = ArrayList<() -> Unit>()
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
        for (effect in run(input, geometry, machine).effects) mutableEffects.tryEmit(effect)
    }

    private fun machineFor(densityPx: Float, bottomInsetPx: Float): WeekGestureMachine {
        val settings = platform.settings.value
        val current = machine
        if (current != null && densityPx == configDensity && bottomInsetPx == configInset && settings.defaultDurationMinutes == configDuration) return current
        val config = GestureConfig.fromDensity(densityPx, settings.defaultDurationMinutes)
            .copy(autoScrollBottomInsetPx = bottomInsetPx)
        configDensity = densityPx
        configInset = bottomInsetPx
        configDuration = settings.defaultDurationMinutes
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
        saved.remove(effect.ref)
        if (!effect.isRecurring) {
            save(effect.ref, SeriesScope.THIS, effect.newTime)
            return
        }
        scopeLookups++
        scope.launch {
            try {
                val dayShift = dayOf(effect.newTime, zone) != dayOf(effect.oldTime, zone)
                val allowed = platform.allowedScopes(effect.ref, dayShift)
                if (allowed.isEmpty()) {
                    messages.post(UiMessage.ChangeRejected(ChangeRejection.SCOPE_NOT_ALLOWED))
                    forget(effect.ref)
                } else {
                    mutableQuestion.value = SeriesQuestion(effect.ref, effect.newTime, effect.oldTime, allowed)
                }
            } catch (e: CancellationException) {
                forget(effect.ref)
                throw e
            } catch (e: Exception) {
                // The platform failed: the change is dropped and the user is told (9.9).
                messages.post(UiMessage.ChangeFailed)
                forget(effect.ref)
            } finally {
                scopeLookups--
                settle()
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
        } else {
            save(question.ref, chosen, question.newTime)
        }
        settle()
    }

    /** "Abbrechen": the event goes back to its old state (WH-05). */
    fun cancelQuestion() {
        val question = mutableQuestion.value ?: return
        mutableQuestion.value = null
        forget(question.ref)
        settle()
    }

    /**
     * Runs [action] when no series question is open or about to be asked: at once without a recurring change, else after the
     * question was answered or cancelled (the menu and the plus button wait for it, 9.7). A refused lookup runs it too.
     */
    fun whenSettled(action: () -> Unit) {
        if (scopeLookups == 0 && mutableQuestion.value == null) action() else afterSettled += action
    }

    private fun settle() {
        if (scopeLookups > 0 || mutableQuestion.value != null || afterSettled.isEmpty()) return
        val actions = afterSettled.toList()
        afterSettled.clear()
        actions.forEach { it() }
    }

    private fun save(ref: OccurrenceRef, scopeOfChange: SeriesScope, newTime: EventTime) {
        scope.launch {
            val result: ChangeResult = try {
                platform.moveEvent(ref, scopeOfChange, newTime)
            } catch (e: CancellationException) {
                forget(ref, newTime)
                throw e
            } catch (e: Exception) {
                messages.post(UiMessage.ChangeFailed)
                forget(ref, newTime)
                return@launch
            }
            messages.post(result.toMessage(ChangeKind.CHANGED))
            if (result is ChangeResult.Rejected) {
                forget(ref, newTime)
            } else {
                // The data arrives on its own and drops the override ([onOccurrences]); the timer is only the safety net.
                if (committed[ref] == newTime) saved += ref
                delay(SAFETY_MILLIS)
                forget(ref, newTime)
            }
        }
    }

    /**
     * The platform delivered [occurrences]: an override whose occurrence now carries the new time is no longer needed, and after a
     * successful save any other time of that occurrence means the change was undone, so the override goes as well.
     */
    fun onOccurrences(occurrences: List<Occurrence>) {
        if (committed.isEmpty()) return
        var changed = false
        for (occurrence in occurrences) {
            val pending = committed[occurrence.ref] ?: continue
            if (sameTime(occurrence.time, pending) || occurrence.ref in saved) {
                committed.remove(occurrence.ref)
                saved.remove(occurrence.ref)
                changed = true
            }
        }
        if (changed) publishOverrides()
    }

    /** The undo of a change was done: nothing is pending any more (the data delivers the old time again). */
    fun onUndone() {
        if (committed.isEmpty()) return
        committed.clear()
        saved.clear()
        publishOverrides()
    }

    private fun sameTime(a: EventTime, b: EventTime): Boolean = when {
        a is EventTime.Timed && b is EventTime.Timed -> a.start == b.start && a.end == b.end
        a is EventTime.AllDay && b is EventTime.AllDay -> a == b
        else -> false
    }

    /** Drops the committed override of [ref]; with [expected] only when it still is that time (a newer change stays). */
    private fun forget(ref: OccurrenceRef, expected: EventTime? = null) {
        if (expected == null || committed[ref] == expected) {
            committed.remove(ref)
            saved.remove(ref)
        }
        publishOverrides()
    }

    private companion object {
        /** The safety net: how long the changed time stays as an override after a successful save when no data arrives. */
        const val SAFETY_MILLIS = 10_000L
    }
}
