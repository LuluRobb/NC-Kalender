package de.lulurobb.nckalender.ui.calendars

import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarDeleteInfo
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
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
import kotlinx.coroutines.launch

/**
 * What the calendar settings screen shows for one calendar (KA-08, DESIGN 6.1).
 *
 * @property own an own calendar the user may manage: name field, the switch "Farbe auch auf dem Server ändern",
 *   "Freigaben", delete.
 *   Shared and group calendars ([own] false) show the name as text with owner and rights, colour and visibility only.
 * @property system an own calendar without any write right (contact birthdays, app calendars such as Deck): colour and
 *   visibility only, nothing that needs the server (S2-3 review, S2-5 review m4).
 * @property color the effective colour (ARGB); [hasColorOverride] true when it was set on this device only (KA-03).
 */
data class CalendarSettingsState(
    val id: CalendarId,
    val name: String,
    val color: Int,
    val hasColorOverride: Boolean,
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
    hasColorOverride = info.colorOverride != null,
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

/** A colour change: [color] null removes the device colour; [server] true sends it to the server. */
private data class ColorOp(val id: CalendarId, val color: Int?, val server: Boolean)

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
 * DONE shows a dialog and changes nothing (KA-06: never queued). Device-local changes (visibility, colour) go straight to
 * the platform and work offline.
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
     * (and does not jump back on a failure, where the colour stays on the device instead). It stays until the calendars
     * flow shows the colour. A calendar without an entry shows its real colour.
     */
    val pendingColors: StateFlow<Map<CalendarId, Int>> = pendingColorsFlow.asStateFlow()

    /** The colour change per calendar that waits while a server action runs; applied when it is over (latest wins). */
    private val queuedColors = LinkedHashMap<CalendarId, ColorOp>()

    /** The latest colour change per calendar that is not settled yet (absent when the screen shows the real state). */
    private val latestColors = HashMap<CalendarId, ColorOp>()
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

    // ---- device local (KA-02, KA-03) ----

    fun setVisible(id: CalendarId, visible: Boolean) = platform.setCalendarHidden(id, !visible)

    /** True if the system lets the app show notifications; otherwise switching on starts the permission flow. */
    fun notificationsAllowed(): Boolean = platform.permissions.value.notificationsAllowed

    /** ER-08: the switch "Bei Änderungen durch andere benachrichtigen" of a shared or group calendar; this device only. */
    fun setNotifyChanges(id: CalendarId, enabled: Boolean) = platform.setCalendarNotifyChanges(id, enabled)

    /**
     * KA-03, KA-08: a colour was picked in the calendar settings. With [alsoOnServer] on an own calendar the colour goes
     * to the server (the platform drops the device colour on success). If that does not work (offline, refused) the
     * colour is kept on the device as a fallback and the KA-06 prompt says why. Without [alsoOnServer], or on any
     * other calendar (shared, system, subscription), only the device colour is set.
     *
     * All colour changes (server pick, device pick, [resetLocalColor], [pushColorToServer]) run one at a time behind the
     * busy flag. Per calendar there is one waiting change: while a server action runs, a new choice for the same calendar
     * replaces it and is applied when the action is over, so a device colour is never lost to a server call that finishes
     * later. The device colour is deliberately not written before a server call: the two writes would race. Picking the
     * colour that is already shown does nothing.
     */
    fun pickColor(id: CalendarId, color: Int, alsoOnServer: Boolean) {
        val current = current(id) ?: return
        val server = alsoOnServer && current.own
        val wanted = if (id in pendingColorsFlow.value) latestColors[id] else null
        if (wanted != null) {
            if (wanted.server == server && wanted.color != null && sameRgb(wanted.color, color)) return
        } else if (sameRgb(current.color, color) && (!server || !current.hasColorOverride)) {
            return
        }
        submitColor(ColorOp(id, color, server))
    }

    /** "Ursprüngliche Farbe wiederherstellen": removes the colour of this device (same queue as a pick). */
    fun resetLocalColor(id: CalendarId) {
        if (current(id) == null) return
        submitColor(ColorOp(id, null, server = false))
    }

    /** Takes a colour change: now if nothing runs, else as the one waiting for its calendar (the latest wins). */
    private fun submitColor(op: ColorOp) {
        settleJobs.remove(op.id)?.cancel()
        latestColors[op.id] = op
        setPending(op.id, pendingOf(op))
        if (op.server) {
            if (busyFlag.compareAndSet(expect = false, update = true)) sendServerColor(op) else queuedColors[op.id] = op
        } else if (busyFlag.value) {
            queuedColors[op.id] = op
        } else {
            platform.setCalendarColor(op.id, op.color)
            settle(op)
        }
    }

    private fun sendServerColor(op: ColorOp) {
        scope.launch {
            val result = try {
                platform.setCalendarServerColor(op.id, requireNotNull(op.color) and RGB)
            } catch (e: CancellationException) {
                busyFlag.value = false
                queuedColors.clear()
                latestColors.clear()
                settleJobs.values.forEach { it.cancel() }
                settleJobs.clear()
                pendingColorsFlow.value = emptyMap()
                throw e
            } catch (_: Exception) {
                CalendarActionResult.FAILED
            }
            busyFlag.value = false
            try {
                afterServerColor(op, result)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A platform write failed after the call: do not leave the colour of this calendar pending.
                clearPending(op.id)
            } finally {
                drainQueuedColors()
            }
        }
    }

    /** What follows a finished server colour call: the next change of that calendar, or the fallback on a failure. */
    private fun afterServerColor(op: ColorOp, result: CalendarActionResult) {
        // Only a change for the calendar of this call can follow it directly; the others are drained afterwards.
        val queued = queuedColors.remove(op.id)
        val next = queued?.takeIf { current(it.id) != null }
        if (result == CalendarActionResult.DONE) {
            if (next != null) {
                submitColor(next)
            } else if (queued != null) {
                // The waiting change was for a calendar that is gone: nothing is pending for it any more.
                clearPending(queued.id)
            } else {
                settle(op)
            }
        } else {
            // Fallback: keep the latest choice on this device, tell why the server did not get it.
            val keep = (next ?: op).copy(server = false)
            try {
                if (current(keep.id) != null) {
                    platform.setCalendarColor(keep.id, keep.color)
                    latestColors[keep.id] = keep
                    settle(keep)
                } else {
                    clearPending(keep.id)
                }
            } finally {
                showPrompt(CalendarPrompt.Failed(result))
            }
        }
    }

    /** Applies the colour changes that waited while another action ran, once that action is over. */
    private fun drainQueuedColors() {
        if (queuedColors.isEmpty()) return
        val ops = queuedColors.values.toList()
        queuedColors.clear()
        for (op in ops) {
            try {
                if (current(op.id) == null) clearPending(op.id) else submitColor(op)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One change must not strand the others: drop its pending state and go on.
                clearPending(op.id)
            }
        }
    }

    /** The colour the screen should show for [op] until the real state has caught up; null if it is not known. */
    private fun pendingOf(op: ColorOp): Int? = op.color ?: platform.calendars.value.firstOrNull { it.id == op.id }?.serverColor

    /**
     * The platform writes arrive asynchronously (a database write, then the calendars flow). The pending colour stays until
     * the calendars show it (or a short timeout, if they never do), so the ring does not flash back to the old colour.
     */
    private fun settle(op: ColorOp) {
        val target = pendingOf(op)
        if (target == null) {
            clearPending(op.id)
            return
        }
        // Lazy: the entry exists before the job can run and remove itself.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                withTimeoutOrNull(SETTLE_TIMEOUT_MILLIS) {
                    platform.calendars.first { list ->
                        list.firstOrNull { it.id == op.id }?.let { sameRgb(it.color, target) } ?: true
                    }
                }
                if (pendingColorsFlow.value[op.id] == target) {
                    setPending(op.id, null)
                    latestColors.remove(op.id)
                }
            } finally {
                settleJobs.remove(op.id, coroutineContext[Job])
            }
        }
        settleJobs[op.id] = job
        job.start()
    }

    private fun setPending(id: CalendarId, color: Int?) {
        pendingColorsFlow.value = if (color == null) pendingColorsFlow.value - id else pendingColorsFlow.value + (id to color)
    }

    private fun clearPending(id: CalendarId) {
        settleJobs.remove(id)?.cancel()
        setPending(id, null)
        latestColors.remove(id)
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

    /** KA-08: the switch "Farbe auch auf dem Server ändern" was turned on: sends the colour shown now (also one still on its way). */
    fun pushColorToServer(id: CalendarId) {
        val current = current(id) ?: return
        if (!current.own) return
        val shown = pendingColorsFlow.value[id] ?: current.color
        submitColor(ColorOp(id, shown, server = true))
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
