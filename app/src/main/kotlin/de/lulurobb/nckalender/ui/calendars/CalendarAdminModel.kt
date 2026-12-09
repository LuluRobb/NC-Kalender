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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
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

/** A colour choice that is on its way to the server (see [CalendarAdminModel.pendingColor]). */
data class PendingColor(val id: CalendarId, val color: Int)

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
 */
class CalendarAdminModel(
    private val platform: AppPlatform,
    private val controller: AppController,
    private val scope: CoroutineScope,
) {
    private val busyFlag = MutableStateFlow(false)

    /** True while a server action runs. */
    val busy: StateFlow<Boolean> = busyFlag.asStateFlow()

    private val pendingColorFlow = MutableStateFlow<PendingColor?>(null)

    /**
     * The colour the user picked last while it is still being sent to the server. The settings screen shows it as the
     * selected circle at once, so the ring does not wait for the round trip (and does not jump back on a failure,
     * where the colour stays on the device instead). Null when nothing is on its way.
     */
    val pendingColor: StateFlow<PendingColor?> = pendingColorFlow.asStateFlow()

    /** The latest colour tapped while another server action ran; it is sent when that action is over (latest wins). */
    private var queuedColor: PendingColor? = null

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
     * other calendar (shared, system, subscription), only the device colour is set. The device colour is deliberately
     * not written before the server call: the two writes would race.
     */
    fun pickColor(id: CalendarId, color: Int, alsoOnServer: Boolean) {
        val current = current(id) ?: return
        if (!alsoOnServer || !current.own) {
            platform.setCalendarColor(id, color)
            return
        }
        sendServerColor(PendingColor(id, color))
    }

    /** Sends [target] unless an action runs; then it is remembered and sent afterwards (a newer tap replaces it). */
    private fun sendServerColor(target: PendingColor) {
        pendingColorFlow.value = target
        if (!busyFlag.compareAndSet(expect = false, update = true)) {
            queuedColor = target
            return
        }
        scope.launch {
            val result = try {
                platform.setCalendarServerColor(target.id, target.color and RGB)
            } catch (e: CancellationException) {
                busyFlag.value = false
                pendingColorFlow.value = null
                throw e
            } catch (_: Exception) {
                CalendarActionResult.FAILED
            }
            busyFlag.value = false
            val next = queuedColor
            queuedColor = null
            if (result == CalendarActionResult.DONE) {
                if (next != null) sendServerColor(next) else pendingColorFlow.value = null
            } else {
                // Fallback: keep the latest choice on this device, tell why the server did not get it.
                val keep = next ?: target
                platform.setCalendarColor(keep.id, keep.color)
                pendingColorFlow.value = null
                showPrompt(CalendarPrompt.Failed(result))
            }
        }
    }

    /** Sends a colour that was tapped while another action ran, once that action is over. */
    private fun drainQueuedColor() {
        val next = queuedColor ?: return
        queuedColor = null
        sendServerColor(next)
    }

    fun resetLocalColor(id: CalendarId) = platform.setCalendarColor(id, null)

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
            if (result == CalendarActionResult.DONE) onDone() else showPrompt(CalendarPrompt.Failed(result))
            drainQueuedColor()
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

    /** KA-08: the switch "Farbe auch auf dem Server ändern" was turned on: sends the colour shown now. */
    fun pushColorToServer(id: CalendarId) {
        val current = current(id) ?: return
        if (!current.own) return
        sendServerColor(PendingColor(id, current.color))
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
    }
}
