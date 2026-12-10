package de.lulurobb.nckalender.ui.calendars

import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarShare
import de.lulurobb.nckalender.model.ShareeCandidate
import de.lulurobb.nckalender.model.SharePrincipals
import de.lulurobb.nckalender.model.ShareeSearchResult
import de.lulurobb.nckalender.model.ShareeType
import de.lulurobb.nckalender.model.SharesResult
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.InAppScreen
import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What "Freigaben" shows for one calendar (FR-02, DESIGN 6.4).
 *
 * @property shares null until the list was read once; then the list as the server reported it last.
 * @property loadFailure why the last read failed (KA-06), null otherwise.
 * @property busy a change runs; further changes are ignored meanwhile.
 */
data class SharesState(
    val loading: Boolean = false,
    val shares: List<CalendarShare>? = null,
    val loadFailure: CalendarActionResult? = null,
    val busy: Boolean = false,
)

/**
 * The sharee search "Teilen mit" (FR-01).
 *
 * @property searchedTerm the text the shown [candidates] belong to, null before the first answer.
 * @property failure why the last search failed (KA-06), null otherwise.
 */
data class ShareSearchState(
    val query: String = "",
    val searching: Boolean = false,
    val searchedTerm: String? = null,
    val candidates: List<ShareeCandidate> = emptyList(),
    val failure: CalendarActionResult? = null,
) {
    /** The text is too short to search (FR-01: at least two characters). */
    val tooShort: Boolean get() = query.trim().length < ShareeSearchResult.MIN_LENGTH
}

/**
 * State holder of sharing (FR-01, FR-02, KA-06): the share list per calendar, the debounced search and the changes. Everything
 * needs the server; a failure of a change shows a dialog and leaves the list as it was. After every change the list is the one
 * the server reported (the platform reads `oc:invite` again); when it does not show the change, the snackbar says
 * "konnte nicht geteilt werden" (unknown users and groups are skipped silently by Nextcloud).
 */
class ShareModel(
    private val platform: AppPlatform,
    private val controller: AppController,
    private val scope: CoroutineScope,
    private val debounceMillis: Long = DEBOUNCE_MILLIS,
) {
    private val states = mutableMapOf<CalendarId, MutableStateFlow<SharesState>>()
    private val searchFlow = MutableStateFlow(ShareSearchState())
    private var searchJob: Job? = null

    /** Shows the failure of a change; replaced in tests. */
    internal var showFailure: (CalendarActionResult) -> Unit = { controller.showDialog(actionFailedDialog(it)) }

    /** The search state ("Teilen mit"); one search at a time. */
    val search: StateFlow<ShareSearchState> = searchFlow.asStateFlow()

    private fun flow(id: CalendarId) = states.getOrPut(id) { MutableStateFlow(SharesState()) }

    fun state(id: CalendarId): StateFlow<SharesState> = flow(id).asStateFlow()

    private suspend fun <T> safely(fallback: T, call: suspend () -> T): T = try {
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        fallback
    }

    /** Reads the shares of [id] (on opening "Freigaben" and on "Erneut versuchen"). */
    fun load(id: CalendarId) {
        val state = flow(id)
        if (state.value.loading) return
        state.update { it.copy(loading = true, loadFailure = null) }
        scope.launch {
            val result = safely(SharesResult(CalendarActionResult.FAILED)) { platform.calendarShares(id) }
            state.update {
                if (result.result == CalendarActionResult.DONE) {
                    it.copy(loading = false, shares = result.shares, loadFailure = null)
                } else {
                    it.copy(loading = false, loadFailure = result.result)
                }
            }
        }
    }

    /** Runs a change unless one runs; the list follows the server's answer. [onDone] runs for a DONE that was applied. */
    private fun change(id: CalendarId, name: String, call: suspend () -> SharesResult, onDone: () -> Unit = {}): Boolean {
        val state = flow(id)
        if (state.value.busy) return false
        state.update { it.copy(busy = true) }
        scope.launch {
            val result = safely(SharesResult(CalendarActionResult.FAILED)) { call() }
            state.update { if (result.result == CalendarActionResult.DONE) it.copy(busy = false, shares = result.shares) else it.copy(busy = false) }
            when {
                result.result != CalendarActionResult.DONE -> showFailure(result.result)
                result.notApplied -> controller.messages.post(UiMessage.ShareNotApplied(name))
                else -> onDone()
            }
        }
        return true
    }

    /** FR-02: "Nur lesen" or "Lesen und schreiben" in the sheet of a share; the same value again, or another kind of share, does nothing. */
    fun setAccess(id: CalendarId, share: CalendarShare, readWrite: Boolean) {
        if (share.readWrite == readWrite || share.type == ShareeType.OTHER) return
        change(id, share.name, { platform.setShareAccess(id, share.principal, readWrite) })
    }

    /** FR-02: "Freigabe entfernen" (not for another kind of share, m5). */
    fun remove(id: CalendarId, share: CalendarShare) {
        if (share.type == ShareeType.OTHER) return
        change(id, share.name, { platform.removeShare(id, share.principal) })
    }

    // ---- search (FR-01) ----

    /** Starts an empty search (the search screen opens). */
    fun resetSearch() {
        searchJob?.cancel()
        searchFlow.value = ShareSearchState()
    }

    /** The text of the search field changed: searches after a short pause, only from two characters on. */
    fun onQuery(id: CalendarId, text: String) {
        searchJob?.cancel()
        searchFlow.update { it.copy(query = text, searching = false, failure = null) }
        val term = text.trim()
        if (term.length < ShareeSearchResult.MIN_LENGTH) {
            searchFlow.update { it.copy(candidates = emptyList(), searchedTerm = null) }
            return
        }
        searchJob = scope.launch {
            delay(debounceMillis)
            searchFlow.update { it.copy(searching = true) }
            val result = safely(ShareeSearchResult(CalendarActionResult.FAILED)) { platform.searchSharees(id, term) }
            val shared = flow(id).value.shares.orEmpty()
            searchFlow.update {
                if (it.query.trim() != term) {
                    it
                } else if (result.result == CalendarActionResult.DONE) {
                    it.copy(searching = false, searchedTerm = term, candidates = result.candidates.filter { c -> shared.none { SharePrincipals.same(it.principal, c.principal) } }, failure = null)
                } else {
                    it.copy(searching = false, searchedTerm = term, candidates = emptyList(), failure = result.result)
                }
            }
        }
    }

    /** FR-01: a tap on a hit shares the calendar read only (DESIGN 12.3); on success the search closes with "Mit <name> geteilt". */
    fun pick(id: CalendarId, candidate: ShareeCandidate) {
        // S2-5 M1: never without the current list, and never for someone who already has a share (that would reset the rights).
        val shares = flow(id).value.shares ?: return
        if (shares.any { SharePrincipals.same(it.principal, candidate.principal) }) return
        change(id, candidate.name, { platform.shareCalendar(id, candidate) }) {
            if (controller.state.value.stack.lastOrNull() == InAppScreen.ShareSearch(id)) controller.popScreen()
            controller.messages.post(UiMessage.SharedWith(candidate.name))
        }
    }

    companion object {
        /** Pause after the last key before the search runs. */
        const val DEBOUNCE_MILLIS = 350L
    }
}
