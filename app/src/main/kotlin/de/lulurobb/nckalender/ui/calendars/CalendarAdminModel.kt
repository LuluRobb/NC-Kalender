package de.lulurobb.nckalender.ui.calendars

import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarDeleteInfo
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.colorChangeable
import de.lulurobb.nckalender.model.SubscriptionAddress
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * What the calendar settings screen shows for one calendar (KA-08, DESIGN 6.1).
 *
 * @property own an own calendar the user may manage: name field, colour, "Freigaben", delete.
 *   Shared and group calendars ([own] false) show the name as text with owner and rights, and visibility.
 * @property system an own calendar without any write right (contact birthdays, app calendars such as Deck): visibility
 *   only, nothing that needs the server (S2-3 review, S2-5 review m4).
 * @property color the effective colour (ARGB): the colour the server gives, or the palette colour if it gives none.
 * @property canChangeColor the colour can be changed here (it is then written to the server); the "Farbe" section is only
 *   shown if this is true ([colorChangeable]).
 */
data class CalendarSettingsState(
    val id: CalendarId,
    val name: String,
    val color: Int,
    val canChangeColor: Boolean,
    val hidden: Boolean,
    val own: Boolean,
    val readOnly: Boolean,
    val ownerName: String?,
    /** ER-08: notify after a sync when someone else changes an event here (shared and group calendars; default off). */
    val notifyChanges: Boolean = false,
    /** FR-04: a subscription (read only; address, colour, visibility and "Abonnement entfernen"). */
    val subscription: Boolean = false,
    /** FR-04: the subscribed address of a subscription, null if unknown. */
    val source: String? = null,
    val system: Boolean = false,
    /** FR-04: when the events were last brought up to date ("Zuletzt aktualisiert am ..."), null if never. */
    val lastUpdated: java.time.Instant? = null,
    /** FR-04: the server does not serve the cached copy of this subscription right now; the stored events stay. */
    val cacheUnavailable: Boolean = false,
)

fun calendarSettingsState(info: CalendarInfo): CalendarSettingsState = CalendarSettingsState(
    id = info.id,
    name = info.displayName,
    color = info.color,
    canChangeColor = info.colorChangeable,
    hidden = info.hidden,
    own = info.kind == CalendarKind.OWN && !info.rights.readOnly,
    readOnly = info.rights.readOnly,
    ownerName = info.ownerName?.takeIf { it.isNotBlank() },
    notifyChanges = info.notifyChanges,
    subscription = info.kind == CalendarKind.SUBSCRIPTION,
    source = info.subscriptionSource,
    system = info.kind == CalendarKind.OWN && info.rights.readOnly,
    lastUpdated = info.lastSyncedAt,
    cacheUnavailable = info.kind == CalendarKind.SUBSCRIPTION && !info.syncEnabled,
)

/** A question or message of the calendar management that needs a dialog. */
sealed interface CalendarPrompt {
    /** An action did not happen (KA-06): offline, not allowed, gone or failed. */
    data class Failed(val result: CalendarActionResult) : CalendarPrompt

    /** "Kalender löschen?" (KA-05) with name and the changes that would be lost. */
    data class ConfirmDelete(val id: CalendarId, val info: CalendarDeleteInfo) : CalendarPrompt

    /** "Abonnement entfernen?" (FR-04) with the name of the subscription. */
    data class ConfirmUnsubscribe(val id: CalendarId, val name: String) : CalendarPrompt
}

/**
 * State holder of calendar management (KA-04 to KA-08): the settings screen, "Neuer Kalender" and the delete question.
 * Actions that need the server run one at a time ([busy]); while one runs, further ones are ignored. A result other than
 * DONE shows a dialog and changes nothing (KA-06: never queued). Only the visibility and the notification switch are
 * device-local now (they go straight to the platform and work offline); the calendar colour is always the server colour,
 * a change is sent to the server (KA-03, KA-08).
 *
 * After "Anlegen" succeeded the dialog closes with "Kalender angelegt"; after a delete the settings screen closes with
 * "Kalender gelöscht". [showPrompt] shows a [CalendarPrompt]; the default puts it into the controller as a dialog
 * ([calendarPromptDialog]), tests replace it.
 *
 * All state is confined to the single app-scope dispatcher (main); there is no locking.
 */
class CalendarAdminModel(
    private val platform: AppPlatform,
    private val controller: AppController,
    private val scope: CoroutineScope,
) {
    private val busyFlag = MutableStateFlow(false)

    /** True while a server action runs. */
    val busy: StateFlow<Boolean> = busyFlag.asStateFlow()

    private val pendingColorsFlow = MutableStateFlow<Map<CalendarId, Int>>(emptyMap())

    /**
     * The colour the user picked last per calendar while it is still on its way (to the server or into the calendars
     * flow). The settings screen shows it as the selected circle at once, so the ring does not wait for the round trip
     * (a failure removes it again, and the real colour shows). It stays until the calendars flow shows the colour.
     * A calendar without an entry shows its real colour.
     */
    val pendingColors: StateFlow<Map<CalendarId, Int>> = pendingColorsFlow.asStateFlow()

    /** The colour change per calendar that waits while a server action runs; applied when it is over (latest wins). */
    private val queuedColors = LinkedHashMap<CalendarId, Int>()

    private val settleJobs = HashMap<CalendarId, Job>()

    /** Shows a prompt; replaced in tests. */
    internal var showPrompt: (CalendarPrompt) -> Unit = { controller.showDialog(calendarPromptDialog(it, this)) }

    /** The state of calendar [id], null once it is gone (deleted, or removed by a sync). */
    fun settings(id: CalendarId): Flow<CalendarSettingsState?> =
        platform.calendars.map { list -> list.firstOrNull { it.id == id }?.let(::calendarSettingsState) }.distinctUntilChanged()

    /** The current state of calendar [id], read once. */
    fun current(id: CalendarId): CalendarSettingsState? =
        platform.calendars.value.firstOrNull { it.id == id }?.let(::calendarSettingsState)

    /** The colour a new calendar starts with: the first palette colour no calendar uses yet, else the first. */
    fun suggestedColor(): Int {
        val used = platform.calendars.value.map { it.color and RGB }
        return CalendarPalette.COLORS.firstOrNull { (it and RGB) !in used } ?: CalendarPalette.COLORS.first()
    }

    // ---- device local (KA-02) ----

    fun setVisible(id: CalendarId, visible: Boolean) = platform.setCalendarHidden(id, !visible)

    /** True if the system lets the app show notifications; otherwise switching on starts the permission flow. */
    fun notificationsAllowed(): Boolean = platform.permissions.value.notificationsAllowed

    /** ER-08: the switch "Bei Änderungen durch andere benachrichtigen" of a shared or group calendar; this device only. */
    fun setNotifyChanges(id: CalendarId, enabled: Boolean) = platform.setCalendarNotifyChanges(id, enabled)

    /**
     * KA-03, KA-08: a colour was picked in the calendar settings (a preset or a custom colour). It goes to the server
     * ([AppPlatform.setCalendarServerColor]); the shown colour follows when the server has taken it. Where the colour
     * cannot be changed ([CalendarSettingsState.canChangeColor]) nothing happens. If the server does not take it (offline,
     * refused, failed) the KA-06 prompt says why, the pending colour goes away and the real colour shows again.
     *
     * Colour changes run one at a time behind the busy flag. Per calendar there is one waiting change: while a server
     * action runs, a new choice for the same calendar replaces it and is sent when the action is over (the latest wins).
     * Picking the colour the server already has (or that is already on its way) does nothing. A calendar without a server
     * colour shows a palette colour; picking that one still sends it, so the server gets a colour.
     */
    fun pickColor(id: CalendarId, color: Int) {
        val current = current(id) ?: return
        if (!current.canChangeColor) return
        val known = pendingColorsFlow.value[id] ?: platform.calendars.value.firstOrNull { it.id == id }?.serverColor
        if (known != null && sameRgb(known, color)) return
        submitColor(id, color)
    }

    /** Takes a colour change: now if nothing runs, else as the one waiting for its calendar (the latest wins). */
    private fun submitColor(id: CalendarId, color: Int) {
        settleJobs.remove(id)?.cancel()
        setPending(id, color)
        if (busyFlag.compareAndSet(expect = false, update = true)) sendColor(id, color) else queuedColors[id] = color
    }

    private fun sendColor(id: CalendarId, color: Int) {
        if (!scope.isActive) {
            // A cancelled scope never starts the job: do not leave the busy flag and the pending colours behind.
            resetColorState()
            return
        }
        scope.launch {
            val result = try {
                platform.setCalendarServerColor(id, color and RGB)
            } catch (e: CancellationException) {
                resetColorState()
                throw e
            } catch (_: Exception) {
                CalendarActionResult.FAILED
            }
            busyFlag.value = false
            try {
                afterColor(id, color, result)
            } catch (e: CancellationException) {
                resetColorState()
                throw e
            } catch (_: Exception) {
                // A platform write failed after the call: do not leave the colour of this calendar pending.
                clearPending(id)
            } finally {
                drainQueuedColors()
            }
        }
    }

    /** After a cancellation: no busy flag, no waiting pick, no pending colour and no settle job stays. */
    private fun resetColorState() {
        busyFlag.value = false
        queuedColors.clear()
        settleJobs.values.forEach { it.cancel() }
        settleJobs.clear()
        pendingColorsFlow.value = emptyMap()
    }

    /** What follows a finished colour call: the next change of that calendar, or the prompt on a failure. */
    private fun afterColor(id: CalendarId, color: Int, result: CalendarActionResult) {
        if (!scope.isActive) {
            // The scope was cancelled while the call ran: nothing started from here would ever run.
            resetColorState()
            return
        }
        if (result == CalendarActionResult.DONE) {
            // Only a change for the calendar of this call can follow it directly; the others are drained afterwards.
            val next = queuedColors.remove(id)
            when {
                next == null -> settle(id, color)
                sameRgb(next, color) -> settle(id, color)
                current(id)?.canChangeColor == true -> submitColor(id, next)
                else -> clearPending(id)
            }
        } else {
            // Nothing of the waiting changes is sent after a failure: the user sees the prompt and the real colours.
            val dropped = queuedColors.keys.toList()
            queuedColors.clear()
            clearPending(id)
            dropped.forEach(::clearPending)
            showPrompt(CalendarPrompt.Failed(result))
        }
    }

    /** Applies the colour changes that waited while another action ran, once that action is over. */
    private fun drainQueuedColors() {
        if (queuedColors.isEmpty()) return
        val waiting = queuedColors.entries.map { it.key to it.value }
        queuedColors.clear()
        for ((id, color) in waiting) {
            try {
                if (current(id)?.canChangeColor != true) clearPending(id) else submitColor(id, color)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One change must not strand the others: drop its pending state and go on.
                clearPending(id)
            }
        }
    }

    /**
     * The platform writes arrive asynchronously (a database write, then the calendars flow). The pending colour stays until
     * the calendars show it (or a short timeout, if they never do), so the ring does not flash back to the old colour.
     */
    private fun settle(id: CalendarId, target: Int) {
        // Lazy: the entry exists before the job can run and remove itself.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                withTimeoutOrNull(SETTLE_TIMEOUT_MILLIS) {
                    platform.calendars.first { list ->
                        list.firstOrNull { it.id == id }?.let { sameRgb(it.color, target) } ?: true
                    }
                }
                if (pendingColorsFlow.value[id]?.let { sameRgb(it, target) } == true) setPending(id, null)
            } finally {
                settleJobs.remove(id, coroutineContext[Job])
            }
        }
        settleJobs[id] = job
        job.start()
    }

    private fun setPending(id: CalendarId, color: Int?) {
        pendingColorsFlow.value = if (color == null) pendingColorsFlow.value - id else pendingColorsFlow.value + (id to color)
    }

    private fun clearPending(id: CalendarId) {
        settleJobs.remove(id)?.cancel()
        setPending(id, null)
    }

    private fun sameRgb(a: Int, b: Int): Boolean = (a and RGB) == (b and RGB)

    // ---- server (KA-04 to KA-06, KA-08) ----

    /**
     * Runs [action] unless another one runs; DONE calls [onDone], anything else (also an exception of the platform, which
     * counts as FAILED) shows [CalendarPrompt.Failed]. Returns false if it was ignored because one already runs.
     */
    private fun runAction(action: suspend () -> CalendarActionResult, onDone: () -> Unit = {}): Boolean {
        if (!busyFlag.compareAndSet(expect = false, update = true)) return false
        scope.launch {
            val result = try {
                action()
            } catch (e: CancellationException) {
                busyFlag.value = false
                throw e
            } catch (_: Exception) {
                CalendarActionResult.FAILED
            }
            busyFlag.value = false
            try {
                if (result == CalendarActionResult.DONE) onDone() else showPrompt(CalendarPrompt.Failed(result))
            } finally {
                drainQueuedColors()
            }
        }
        return true
    }

    /** KA-04: "Anlegen". A blank name does nothing (the button is disabled then). */
    fun create(name: String, color: Int) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        runAction({ platform.createCalendar(clean, color and RGB) }) {
            closeIfTop(InAppScreen.NewCalendar)
            controller.messages.post(UiMessage.CalendarCreated)
        }
    }

    /**
     * KA-04: the name field was left (DESIGN 12.3: saved when leaving the field). Blank or unchanged names send nothing;
     * the screen shows the stored name again after a failure.
     */
    fun rename(id: CalendarId, name: String) {
        val clean = name.trim()
        val current = current(id) ?: return
        if (!current.own || clean.isEmpty() || clean == current.name) return
        runAction({ platform.renameCalendar(id, clean) })
    }

    /** KA-05: "Kalender löschen" asks first, with the name and the changes that would be lost. */
    fun requestDelete(id: CalendarId) {
        val current = current(id) ?: return
        if (!current.own || busyFlag.value) return
        scope.launch {
            val info = try {
                platform.calendarDeleteInfo(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            showPrompt(if (info == null) CalendarPrompt.Failed(CalendarActionResult.NOT_FOUND) else CalendarPrompt.ConfirmDelete(id, info))
        }
    }

    /** KA-05: "Löschen" in the question. On success the settings screen closes. */
    fun confirmDelete(id: CalendarId) {
        runAction({ platform.deleteCalendar(id) }) {
            closeIfTop(InAppScreen.CalendarSettings(id))
            controller.messages.post(UiMessage.CalendarDeleted)
        }
    }

    // ---- subscriptions (FR-04, FR-05) ----

    /**
     * FR-05: "Hinzufügen". An address the app does not accept does nothing (the button is disabled then); a blank name takes
     * the name suggested from the address. On success the dialog closes with "Abonnement hinzugefügt".
     */
    fun addSubscription(address: String, name: String, color: Int) {
        if (SubscriptionAddress.normalize(address) == null) return
        val clean = name.trim().ifEmpty { SubscriptionAddress.suggestedName(address).orEmpty() }
        if (clean.isEmpty()) return
        runAction({ platform.addSubscription(address.trim(), clean, color and RGB) }) {
            closeIfTop(InAppScreen.AddSubscription)
            controller.messages.post(UiMessage.SubscriptionAdded)
        }
    }

    /** FR-04: "Abonnement entfernen" asks first. */
    fun requestRemoveSubscription(id: CalendarId) {
        val current = current(id) ?: return
        if (!current.subscription || busyFlag.value) return
        showPrompt(CalendarPrompt.ConfirmUnsubscribe(id, current.name))
    }

    /** FR-04: "Entfernen" in the question. On success the settings screen closes with "Abonnement entfernt". */
    fun confirmRemoveSubscription(id: CalendarId) {
        runAction({ platform.removeSubscription(id) }) {
            closeIfTop(InAppScreen.CalendarSettings(id))
            controller.messages.post(UiMessage.SubscriptionRemoved)
        }
    }

    /** Closes [screen] if it is the top screen (it may have closed itself already when its calendar vanished). */
    fun closeIfTop(screen: InAppScreen) {
        if (controller.state.value.stack.lastOrNull() == screen) controller.popScreen()
    }

    private companion object {
        const val RGB = 0x00FFFFFF
        const val SETTLE_TIMEOUT_MILLIS = 5_000L
    }
}
