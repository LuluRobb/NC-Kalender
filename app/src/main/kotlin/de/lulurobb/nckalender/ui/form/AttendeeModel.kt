package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeCandidate
import de.lulurobb.nckalender.model.event.AttendeeSearchResult
import de.lulurobb.nckalender.model.event.AttendeeSource
import de.lulurobb.nckalender.state.AppPlatform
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
 * What the attendee field of the form and the dialog "Teilnehmer hinzufügen" show (TN-01, TN-02, DESIGN 6.8).
 *
 * @param attendees the chosen attendees in their order (the chips)
 * @param query the text of the search field
 * @param users the Nextcloud users found (without those already chosen)
 * @param contacts the contacts found (without those already chosen)
 * @param mailCandidate the typed text as a mail address that can be added ("E-Mail-Adresse hinzufügen: ..."), null if it is none or chosen
 * @param searching a search is running
 * @param offline the last search could not reach the server: the hint "Suche braucht eine Verbindung ..." shows
 * @param failed the server answered the last search with an error
 * @param externalWarning a newly added attendee is not a Nextcloud user: the warning about the invitation links shows (DESIGN 6.8)
 * @param pickerOpen the dialog "Teilnehmer hinzufügen" is open
 */
data class AttendeeFormState(
    val attendees: List<Attendee> = emptyList(),
    val query: String = "",
    val users: List<AttendeeCandidate> = emptyList(),
    val contacts: List<AttendeeCandidate> = emptyList(),
    val mailCandidate: String? = null,
    val searching: Boolean = false,
    val offline: Boolean = false,
    val failed: Boolean = false,
    val externalWarning: Boolean = false,
    val pickerOpen: Boolean = false,
)

/**
 * The attendees of the event form (TN-01): the chips, the search with debounce (at least [MIN_QUERY] characters, online only; offline
 * only a typed mail address can be added) and the removal. Part of [FormModel]: the form hands [result] to the platform, which writes only the
 * difference to the stored attendees (TE-13). All calls come from the main thread.
 */
class AttendeeModel(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val debounceMillis: Long = DEBOUNCE_MILLIS,
) {
    private val mutable = MutableStateFlow(AttendeeFormState())
    val state: StateFlow<AttendeeFormState> = mutable.asStateFlow()

    private var initial: List<Attendee> = emptyList()
    private var loadedKeys: Set<String> = emptySet()

    /** Addresses that the search showed as Nextcloud users: no warning for them. */
    private val knownUsers = HashSet<String>()
    private var searchJob: Job? = null
    private var lastResult: AttendeeSearchResult = AttendeeSearchResult.EMPTY

    /** False if the opened event has an organizer other than the user: the field is hidden and the attendees are handed back unchanged. */
    var editable: Boolean = true
        private set

    private var opened: List<Attendee>? = null

    /**
     * The attendees the form opened with (null = none for a new event, or not editable for an existing one). The organizer's own attendee
     * line is not in the list (the platform leaves it out): it is no removable chip.
     */
    fun load(attendees: List<Attendee>?, editable: Boolean = true) {
        this.editable = editable
        opened = attendees
        initial = attendees.orEmpty()
        loadedKeys = initial.map { it.key }.toSet()
        mutable.value = AttendeeFormState(attendees = initial)
    }

    /** True if the chosen attendees differ from the ones the form opened with (by address). */
    val changed: Boolean get() = mutable.value.attendees.map { it.key } != initial.map { it.key }

    /**
     * The attendees for the platform: the opened list itself while nothing changed (so nothing is written), else the chosen ones; null for
     * a new event without attendees.
     */
    fun result(isNew: Boolean): List<Attendee>? {
        val current = mutable.value.attendees
        return when {
            !changed -> if (isNew && initial.isEmpty()) null else initial
            else -> current
        }
    }

    /** What the form hands back when the field is not offered: the opened value as it was (null for a new event). */
    fun unchanged(isNew: Boolean): List<Attendee>? = if (isNew) null else opened

    /** Opens the dialog; without a connection the hint shows at once (TN-01). */
    fun openPicker() = mutable.update { it.copy(pickerOpen = true, offline = platform.syncOverview.value.offline) }

    /** "Fertig" of the dialog: it closes; the search is reset. */
    fun closePicker() {
        searchJob?.cancel()
        lastResult = AttendeeSearchResult.EMPTY
        mutable.update { it.copy(pickerOpen = false, query = "", users = emptyList(), contacts = emptyList(), mailCandidate = null, searching = false, failed = false) }
    }

    /** The user typed [text]: the mail candidate follows at once, the search after the debounce (at least [MIN_QUERY] characters). */
    fun setQuery(text: String) {
        mutable.update { refresh(it.copy(query = text), lastResult) }
        searchJob?.cancel()
        if (text.trim().length < MIN_QUERY) {
            lastResult = AttendeeSearchResult.EMPTY
            mutable.update { refresh(it.copy(searching = false, failed = false), lastResult) }
            return
        }
        searchJob = scope.launch {
            delay(debounceMillis)
            mutable.update { it.copy(searching = true) }
            val found = try {
                platform.searchAttendees(text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AttendeeSearchResult(failed = true)
            }
            found.users.forEach { knownUsers += Attendee.keyOf(it.address) }
            lastResult = found
            mutable.update { refresh(it.copy(searching = false, offline = found.offline, failed = found.failed), found) }
        }
    }

    /** Adds a search hit (TN-01). */
    fun add(candidate: AttendeeCandidate) {
        if (candidate.source == AttendeeSource.USER) knownUsers += Attendee.keyOf(candidate.address)
        addAttendee(candidate.toAttendee())
    }

    /** Adds the typed mail address ("E-Mail-Adresse hinzufügen"); works offline too. */
    fun addTypedAddress() {
        val address = mutable.value.mailCandidate ?: return
        addAttendee(Attendee(address = address))
        searchJob?.cancel()
        mutable.update { refresh(it.copy(query = "", searching = false), AttendeeSearchResult.EMPTY) }
    }

    /** Removes the attendee with [key] (the chip's cross). */
    fun remove(key: String) = mutable.update { refresh(it.copy(attendees = it.attendees.filter { a -> a.key != key }), lastResult) }

    private fun addAttendee(attendee: Attendee) = mutable.update { s ->
        if (s.attendees.any { it.key == attendee.key }) s else refresh(s.copy(attendees = s.attendees + attendee), lastResult)
    }

    /** The derived parts: hits without the chosen ones, the mail candidate, the warning. */
    private fun refresh(s: AttendeeFormState, result: AttendeeSearchResult): AttendeeFormState {
        val chosen = s.attendees.map { it.key }.toSet()
        val typed = s.query.trim()
        val candidate = typed.takeIf { Attendee.isMailAddress(it) && Attendee.keyOf(it) !in chosen }
        val external = s.attendees.any { it.key !in loadedKeys && it.key !in knownUsers }
        return s.copy(
            users = result.users.filter { Attendee.keyOf(it.address) !in chosen },
            contacts = result.contacts.filter { Attendee.keyOf(it.address) !in chosen },
            mailCandidate = candidate,
            externalWarning = external,
        )
    }

    companion object {
        /** TN-01: the search starts at two characters. */
        const val MIN_QUERY = 2

        /** Pause after the last key before the search runs. */
        const val DEBOUNCE_MILLIS = 300L
    }
}
