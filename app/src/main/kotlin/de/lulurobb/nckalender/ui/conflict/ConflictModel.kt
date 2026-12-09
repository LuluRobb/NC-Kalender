package de.lulurobb.nckalender.ui.conflict

import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the two versions of a conflict look like (SY-08, 7.7); it decides the wording and the buttons of the dialog. */
enum class ConflictKind {
    /** Both sides changed the event: the user keeps the own version or takes the one of the server. */
    BOTH_CHANGED,

    /** The event was deleted on the server: "Eigene Fassung behalten" or "Löschung übernehmen". */
    DELETED_ON_SERVER,

    /** The user deleted the event, but it was changed on the server: keep the deletion or take the server version. */
    DELETED_LOCALLY,
}

/** The kind of this conflict: a missing server version wins over a missing own version. */
val ConflictView.kind: ConflictKind
    get() = when {
        server == null -> ConflictKind.DELETED_ON_SERVER
        mine == null -> ConflictKind.DELETED_LOCALLY
        else -> ConflictKind.BOTH_CHANGED
    }

/**
 * The conflict the dialog shows now. [position] counts from 1 over all conflicts of the session ([total], the ones
 * already decided included). [busy] is true while a choice is being saved; the buttons do nothing then.
 */
data class ConflictStep(
    val conflict: ConflictView,
    val kind: ConflictKind,
    val position: Int,
    val total: Int,
    val busy: Boolean,
)

/**
 * State holder of the conflict dialog (SY-08, 7.7, 9.1). One session offers all open conflicts one after another:
 *
 * - [open] takes the conflicts the platform lists now and shows the first. While the session runs the model follows
 *   `AppPlatform.conflicts()`: a conflict that disappears by itself (the sync found both sides equal) is skipped, a
 *   changed server version is shown at once, a conflict that comes up later is added to the end of the line.
 * - [choose] saves the choice for the current conflict and moves on. After the last one the session ends by itself
 *   and calls [onFinished] (the dialog is closed then). A conflict decided in this session is not offered again in
 *   it, even if the platform still lists it for a moment.
 * - [later] is "Später", back and tap outside: the session ends, all undecided conflicts stay (the sync hint keeps
 *   offering them, 7.7 "jeder Konflikt: Später").
 * - The snackbar for the last choice is posted when the session ends, so it is not hidden behind the dialog.
 *
 * All calls come from the main thread. A failing platform call becomes the message "Änderung konnte nicht gespeichert
 * werden" and keeps the conflict open; it never crashes.
 */
class ConflictModel(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val messages: AppMessages,
    private val onFinished: () -> Unit = {},
) {
    private val mutableStep = MutableStateFlow<ConflictStep?>(null)

    /** The conflict to show; null when no session runs. */
    val step: StateFlow<ConflictStep?> = mutableStep.asStateFlow()

    /** True while a session runs. */
    val isOpen: Boolean get() = session != null

    private var session: Job? = null
    private var latest: List<ConflictView> = emptyList()
    private val decided = mutableSetOf<ObjectId>()
    private var currentId: ObjectId? = null
    private var busy = false
    private var lastOutcome: UiMessage.ConflictResolved? = null

    /**
     * Starts a session with the conflicts the platform lists now. False when there are none (nothing to show) or a
     * session already runs (the caller then leaves the open dialog alone).
     */
    suspend fun open(): Boolean {
        if (isOpen) return false
        val first = platform.conflicts().first()
        if (first.isEmpty() || isOpen) return false
        decided.clear()
        lastOutcome = null
        currentId = null
        busy = false
        latest = first
        session = scope.launch {
            platform.conflicts().collect { list ->
                latest = list
                refresh()
            }
        }
        refresh()
        return true
    }

    /** The choice for the current conflict (the buttons of the dialog). Ignored while the last choice is being saved. */
    fun choose(choice: ConflictChoice) {
        val current = mutableStep.value ?: return
        if (current.busy) return
        busy = true
        refresh()
        scope.launch {
            val id = current.conflict.objectId
            try {
                platform.resolveConflict(id, choice)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isOpen) {
                    busy = false
                    refresh()
                    messages.post(UiMessage.ChangeFailed)
                }
                return@launch
            }
            if (!isOpen) return@launch
            busy = false
            decided += id
            lastOutcome = UiMessage.ConflictResolved(current.kind, choice)
            refresh()
        }
    }

    /** "Später", back or tap outside: ends the session and keeps every undecided conflict. */
    fun later() = end(closeDialog = false)

    private fun refresh() {
        val remaining = latest.filter { it.objectId !in decided }
        if (remaining.isEmpty()) {
            end(closeDialog = true)
            return
        }
        val shown = remaining.firstOrNull { it.objectId == currentId } ?: remaining.first()
        currentId = shown.objectId
        mutableStep.value = ConflictStep(
            conflict = shown,
            kind = shown.kind,
            position = decided.size + remaining.indexOf(shown) + 1,
            total = decided.size + remaining.size,
            busy = busy,
        )
    }

    private fun end(closeDialog: Boolean) {
        if (!isOpen) return
        session?.cancel()
        session = null
        mutableStep.value = null
        busy = false
        lastOutcome?.let { messages.post(it) }
        lastOutcome = null
        if (closeDialog) onFinished()
    }
}
