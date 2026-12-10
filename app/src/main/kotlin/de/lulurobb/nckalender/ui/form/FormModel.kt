package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.EventColors
import de.lulurobb.nckalender.model.event.EventVisibility
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.ChangeKind
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.state.toMessage
import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What a form edits (TE-01): a new event, or an existing one in the scope the series question chose (WH-05). */
sealed interface FormTarget {
    /**
     * A new event (TE-15, GE-08). [start] and [end] null = from the clock and the default duration. With [prefill] (the
     * "Zum Kalender hinzufügen" of another app, IM-03) the form starts from these fields and does not ask the platform.
     */
    data class New(
        val start: LocalDateTime? = null,
        val end: LocalDateTime? = null,
        val allDay: Boolean = false,
        val prefill: EventFields? = null,
        /** "Duplizieren" (TE-09): [prefill] is a copy of an event; its reminders stay as they are (no default reminder is added, an empty list stays empty). */
        val duplicate: Boolean = false,
    ) : FormTarget

    /** [scope] is [SeriesScope.ALL] for an event that is not a series; "Nur dieser Termin" locks calendar and recurrence. */
    data class Edit(val ref: OccurrenceRef, val scope: SeriesScope) : FormTarget
}

/** A calendar chip of the form (TE-16): only calendars the user can write to. */
data class CalendarChoice(val id: CalendarId, val name: String, val color: Int)

/** A reminder chip: [index] is the place in [FormState.reminders], so a removal hits the right entry. */
data class ReminderChip(val index: Int, val spec: ReminderSpec)

/** Errors the form shows below the time rows. */
enum class FormError {
    /** The end is before the start. */
    END_BEFORE_START,

    /** The end equals the start of a timed event (the editor refuses it unless the event was zero-length before). */
    END_NOT_AFTER_START,
}

/** What the form tells its screen, once. */
sealed interface FormEffect {
    /** The change was saved: the screen closes (the snackbar was posted). */
    data object Saved : FormEffect
}

/**
 * Everything the form screen draws (TE-01 to TE-03, TE-07, TE-16, DESIGN 6.9). The recurrence is in [recurrence]
 * (edited on the recurrence screen, same state holder) and summarised by the screen.
 */
data class FormState(
    val isNew: Boolean,
    val loaded: Boolean = false,
    /** An event to edit that is not there any more. */
    val notFound: Boolean = false,
    val title: String = "",
    val calendars: List<CalendarChoice> = emptyList(),
    val calendarId: CalendarId? = null,
    /** "Nur dieser Termin" of a series: calendar and recurrence cannot change (DESIGN 6.9). */
    val calendarLocked: Boolean = false,
    /** The chosen calendar is shared: the reminder hint of ER-11. */
    val sharedCalendarHint: Boolean = false,
    /** "Alle Termine" of a series with a custom rule: the dates cannot change (spec 6.7, 14.1 Nr. 13). */
    val datesLocked: Boolean = false,
    val allDay: Boolean = false,
    val startDate: LocalDate = LocalDate.ofEpochDay(0),
    val startTime: LocalTime = LocalTime.MIDNIGHT,
    val endDate: LocalDate = LocalDate.ofEpochDay(0),
    val endTime: LocalTime = LocalTime.MIDNIGHT,
    val error: FormError? = null,
    val recurrence: RecurrenceState = RecurrenceState(),
    val recurrenceLocked: Boolean = false,
    /** Saving removes a series and its changed single occurrences: the form warns (decision of the owner). */
    val removesSeries: Boolean = false,
    /** All reminders including the ones kept silently; the screen shows [reminderChips]. */
    val reminders: List<ReminderSpec> = emptyList(),
    val reminderChips: List<ReminderChip> = emptyList(),
    val location: String = "",
    val description: String = "",
    /** TE-05: the `COLOR` value; null = the calendar colour. */
    val color: String? = null,
    /** TE-05: the palette entry the colour stands for (an unknown value from the server shows the nearest one); null for none. */
    val colorIndex: Int? = null,
    /** TE-06 */
    val visibility: EventVisibility = EventVisibility.PUBLIC,
    /** TE-06 is offered only for events in calendars of the user (kind OWN); elsewhere the field is hidden and the value stays as it is. */
    val visibilityOffered: Boolean = true,
    /**
     * TN-01: the attendee field shows only for events without organizer or organized by the user, in calendars of kind OWN (decision of
     * the owner; shared calendars wait for the server check).
     */
    val attendeesOffered: Boolean = false,
    /** TE-04: matching earlier locations while typing, at most 5; empty when there is nothing to offer. */
    val locationSuggestions: List<String> = emptyList(),
    val saving: Boolean = false,
    /** Unsaved changes: back asks "Änderungen verwerfen?" (AN-18). */
    val dirty: Boolean = false,
)

/**
 * State holder of the event form (9.1, 9.9, TE-01 to TE-03, TE-07, TE-16, ER-01, ER-02, ER-11, WH-05, WH-07). It loads
 * the fields from the platform (new: `newEventFields`, edit: `fieldsForEdit`), edits a draft and saves it with
 * `createEvent` or `updateEvent`. Dates and times are edited in the device time zone (TE-12); an event keeps the zone it
 * had. All calls come from the main thread.
 *
 * - Time: changing the start moves the end with it (the duration stays); a change of the end alone is
 *   an error when it ends up before the start, shown after the first attempt to save (the platform refuses it too).
 * - Reminders: a new event starts with the default reminder of the settings (ER-02); switching "Ganztägig" swaps that
 *   default for the one of the other kind as long as the user has not changed the reminders (8.7). Reminders of the other
 *   kind are dropped on a switch and never offered. Alarms the form cannot edit (`Kept`) stay; the silent ones are not shown.
 * - Locked: with "Nur dieser Termin" of a series the calendar and the recurrence cannot change; the saved fields carry the
 *   unchanged calendar and [RecurrenceChoice.Unchanged].
 * - Dirty: the form is dirty when its values differ from what it opened with, so typing a letter and deleting it is not a
 *   change.
 */
class FormModel(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val time: TimeSource,
    private val messages: AppMessages,
    val target: FormTarget,
    /** Saving runs here, so a save that started survives the form: the snackbar and its undo are never lost (the app scope). */
    private val saveScope: CoroutineScope = scope,
) {
    private val isNew: Boolean = target is FormTarget.New
    private val editScope: SeriesScope? = (target as? FormTarget.Edit)?.scope

    /** The recurrence screen edits this state holder; the form reads the result when saving. */
    val recurrence: RecurrenceModel = RecurrenceModel(time.today())

    private val draft = MutableStateFlow(Draft())
    private var initial: Snapshot? = null
    private var originalCalendar: CalendarId? = null
    private var base: EventFields? = null
    private val channel = Channel<FormEffect>(Channel.BUFFERED)

    /** Effects for the screen: collect once. */
    val effects: Flow<FormEffect> = channel.receiveAsFlow()

    private val suggestions = MutableStateFlow<List<String>>(emptyList())
    private var suggestionJob: Job? = null

    private val locationFocus = MutableStateFlow(0)

    /** Counts the requests to put the focus into the location field ([focusLocation]); 0 = none. */
    val locationFocusRequests: StateFlow<Int> = locationFocus

    /** TN-01: the attendee field and its search dialog. */
    val attendees: AttendeeModel = AttendeeModel(platform, scope)

    val state: StateFlow<FormState> = combine(draft, recurrence.state, platform.calendars, suggestions, attendees.state) { d, r, calendars, hints, _ -> build(d, r, calendars, hints) }
        .stateIn(scope, SharingStarted.Eagerly, build(draft.value, recurrence.state.value, platform.calendars.value, suggestions.value))

    init {
        scope.launch { load() }
    }

    private data class Draft(
        val loaded: Boolean = false,
        val notFound: Boolean = false,
        val title: String = "",
        val calendarId: CalendarId? = null,
        val allDay: Boolean = false,
        val startDate: LocalDate = LocalDate.ofEpochDay(0),
        val startTime: LocalTime = LocalTime.MIDNIGHT,
        val endDate: LocalDate = LocalDate.ofEpochDay(0),
        val endTime: LocalTime = LocalTime.MIDNIGHT,
        /** The zone of a timed event, handed back unchanged on saving (null = floating time, TE-12). */
        val zoneId: String? = null,
        /** The times of the timed event, kept while the event is all-day so a switch back restores them. */
        val keptTimes: Pair<LocalTime, LocalTime>? = null,
        val reminders: List<ReminderSpec> = emptyList(),
        val remindersTouched: Boolean = false,
        val location: String = "",
        val description: String = "",
        val color: String? = null,
        val visibility: EventVisibility = EventVisibility.PUBLIC,
        val showErrors: Boolean = false,
        val saving: Boolean = false,
        /** The service refused the last save because of the end: the error shows until a time field changes. */
        val endRejected: Boolean = false,
        /** The event was zero-length when the form opened: an end equal to the start stays allowed (the editor's rule). */
        val zeroLength: Boolean = false,
        /** The start and end of the opened timed event with the local times they showed (DST overlap: the same local time can be two instants). */
        val original: OriginalTimes? = null,
    ) {
        fun startDateTime(): LocalDateTime = LocalDateTime.of(startDate, startTime)

        fun endDateTime(): LocalDateTime = LocalDateTime.of(endDate, endTime)

        /** The error of the time fields, null if they are fine (all-day: the last day before the first; timed: end before start, or equal unless zero-length before). */
        fun endError(zone: ZoneId): FormError? {
            if (allDay) return if (endDate.isBefore(startDate)) FormError.END_BEFORE_START else null
            // Instants, not local times: in a DST overlap the same local time is two instants.
            val start = startInstant(zone)
            val end = endInstant(zone)
            return when {
                end.isBefore(start) -> FormError.END_BEFORE_START
                end == start && !zeroLength -> FormError.END_NOT_AFTER_START
                else -> null
            }
        }

        /** The start as an instant: the original one while the local fields are unchanged (DST overlap), else in [zone]. */
        fun startInstant(zone: ZoneId): Instant =
            if (original != null && startDateTime() == original.startLocal) original.start else startDateTime().atZone(zone).toInstant()

        fun endInstant(zone: ZoneId): Instant =
            if (original != null && endDateTime() == original.endLocal) original.end else endDateTime().atZone(zone).toInstant()

        fun snapshot() = Snapshot(
            title, calendarId, allDay, startDate, endDate,
            if (allDay) null else startTime, if (allDay) null else endTime,
            reminders, location, description, color, visibility,
        )
    }

    private data class OriginalTimes(val start: Instant, val end: Instant, val startLocal: LocalDateTime, val endLocal: LocalDateTime)

    private data class Snapshot(
        val title: String,
        val calendarId: CalendarId?,
        val allDay: Boolean,
        val startDate: LocalDate,
        val endDate: LocalDate,
        val startTime: LocalTime?,
        val endTime: LocalTime?,
        val reminders: List<ReminderSpec>,
        val location: String,
        val description: String,
        val color: String?,
        val visibility: EventVisibility,
    )

    // ---- Loading ----

    private suspend fun load() {
        try {
            val zone = time.zone
            when (val t = target) {
                is FormTarget.New -> {
                    val fields = t.prefill ?: platform.newEventFields(t.start, t.end, t.allDay)
                    val duplicate = t.duplicate
                    val reminders = if (duplicate) fields.reminders else fields.reminders.ifEmpty { ReminderOptions.defaults(platform.settings.value, fields.time is EventTime.AllDay) }
                    val loaded = draftOf(fields.copy(reminders = reminders), zone).copy(remindersTouched = duplicate)
                    originalCalendar = null
                    base = fields
                    val choice = fields.recurrence
                    if (choice is RecurrenceChoice.Set) recurrence.loadSpec(choice.spec, loaded.startDate) else recurrence.load(RecurrenceInfo.None, loaded.startDate)
                    attendees.load(fields.attendees, editable = true)
                    initial = loaded.snapshot()
                    draft.value = loaded
                }
                is FormTarget.Edit -> {
                    val fields = platform.fieldsForEdit(t.ref, t.scope)
                    if (fields == null) {
                        draft.update { it.copy(loaded = true, notFound = true) }
                        return
                    }
                    val loaded = draftOf(fields, zone)
                    originalCalendar = fields.calendarId
                    base = fields
                    val choice = fields.recurrence
                    val info = if (choice is RecurrenceChoice.Set) {
                        RecurrenceInfo.Representable(choice.spec)
                    } else {
                        platform.eventDetail(t.ref).firstOrNull()?.recurrence ?: RecurrenceInfo.None
                    }
                    recurrence.load(info, loaded.startDate)
                    attendees.load(fields.attendees, editable = fields.attendees != null)
                    initial = loaded.snapshot()
                    draft.value = loaded
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            draft.update { it.copy(loaded = true, notFound = true) }
        }
    }

    private fun draftOf(fields: EventFields, zone: ZoneId): Draft {
        val base = Draft(
            loaded = true,
            title = fields.title,
            calendarId = fields.calendarId,
            reminders = fields.reminders,
            location = fields.location.orEmpty(),
            description = fields.description.orEmpty(),
            color = fields.color,
            visibility = fields.visibility,
        )
        return when (val t = fields.time) {
            is EventTime.AllDay -> base.copy(
                allDay = true,
                startDate = t.start,
                endDate = maxOf(t.start, t.endInclusive),
                startTime = DEFAULT_START,
                endTime = DEFAULT_START.plusMinutes(platform.settings.value.defaultDurationMinutes.toLong()),
                zoneId = zone.id,
            )
            is EventTime.Timed -> {
                val start = LocalDateTime.ofInstant(t.start, zone)
                val end = LocalDateTime.ofInstant(t.end, zone)
                base.copy(
                    allDay = false,
                    startDate = start.toLocalDate(),
                    startTime = start.toLocalTime(),
                    endDate = end.toLocalDate(),
                    endTime = end.toLocalTime(),
                    zoneId = t.zoneId,
                    zeroLength = t.start == t.end,
                    original = OriginalTimes(t.start, t.end, start, end),
                )
            }
        }
    }

    // ---- The state of the screen ----

    private fun build(d: Draft, r: RecurrenceState, calendars: List<CalendarInfo>, hints: List<String>): FormState {
        val locked = editScope == SeriesScope.THIS
        val selected = calendars.firstOrNull { it.id == d.calendarId }
        return FormState(
            isNew = isNew,
            loaded = d.loaded,
            notFound = d.notFound,
            title = d.title,
            calendars = choicesOf(calendars),
            calendarId = d.calendarId,
            calendarLocked = locked,
            sharedCalendarHint = selected?.kind == CalendarKind.SHARED,
            datesLocked = datesLocked(r),
            allDay = d.allDay,
            startDate = d.startDate,
            startTime = d.startTime,
            endDate = d.endDate,
            endTime = d.endTime,
            error = if (d.endRejected) d.endError(time.zone) ?: FormError.END_BEFORE_START else if (d.showErrors) d.endError(time.zone) else null,
            recurrence = r,
            recurrenceLocked = locked,
            removesSeries = !locked && recurrence.removesSeries(r),
            reminders = d.reminders,
            reminderChips = d.reminders.mapIndexedNotNull { index, spec -> if (ReminderOptions.isShown(spec)) ReminderChip(index, spec) else null },
            location = d.location,
            description = d.description,
            color = d.color,
            colorIndex = EventColors.paletteIndexOf(d.color),
            visibility = d.visibility,
            visibilityOffered = selected?.kind == CalendarKind.OWN,
            attendeesOffered = attendees.editable && selected?.kind == CalendarKind.OWN,
            locationSuggestions = hints,
            saving = d.saving,
            dirty = isDirty(d),
        )
    }

    private fun isDirty(d: Draft): Boolean =
        d.loaded && !d.notFound && (d.snapshot() != initial || (editScope != SeriesScope.THIS && recurrence.changed) || attendees.changed)

    /** "Alle Termine" of a series whose rule the form cannot show: moving the dates would break the rule (spec 6.7, 14.1 Nr. 13). */
    private fun datesLocked(r: RecurrenceState): Boolean = editScope == SeriesScope.ALL && r.isCustom

    /**
     * The calendars the chips offer (TE-16): those the user can create events in and that take events; the current calendar of
     * an event stays even if it only allows changes. Hidden calendars are not offered, as the service refuses them for new events and
     * calendar changes; the current calendar of an edited event stays even when it is hidden.
     */
    private fun choicesOf(calendars: List<CalendarInfo>): List<CalendarChoice> = calendars
        .filter { calendar ->
            val takesEvents = calendar.components.isEmpty() || ComponentType.VEVENT in calendar.components
            (calendar.rights.canCreate && takesEvents && !calendar.hidden) || calendar.id == originalCalendar
        }
        .sortedBy { it.order }
        .map { CalendarChoice(it.id, it.displayName, it.color) }

    // ---- Editing ----

    fun setTitle(value: String) = edit { it.copy(title = value) }

    /** The user typed in the location field: the text changes and the matching earlier locations are looked up (TE-04). */
    fun setLocation(value: String) {
        edit { it.copy(location = value) }
        suggestionJob?.cancel()
        if (value.isBlank()) {
            suggestions.value = emptyList()
            return
        }
        suggestionJob = scope.launch {
            val found = try {
                platform.locationSuggestions(value)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            suggestions.value = found
        }
    }

    /** A suggestion was tapped: it becomes the location and the list closes (TE-04). */
    fun chooseLocationSuggestion(text: String) {
        suggestionJob?.cancel()
        suggestions.value = emptyList()
        edit { it.copy(location = text) }
    }

    /**
     * The map screen returned a place (TE-03 "Übernehmen"): [text] replaces the location, the suggestion list closes and a
     * lookup that is still running is dropped. A blank [text] is ignored. Like every edit it is refused while the form is
     * saving, not loaded or not found, and it marks the form as changed.
     */
    fun applyPickedLocation(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        suggestionJob?.cancel()
        suggestions.value = emptyList()
        edit { it.copy(location = trimmed) }
    }

    /**
     * Puts the focus into the location field (the keyboard opens), as a tap into it would; the gallery shows the typing state
     * with its suggestions this way (TE-04).
     */
    fun focusLocation() {
        locationFocus.value += 1
    }

    /** The location field lost the focus: the suggestions close. */
    fun dismissLocationSuggestions() {
        suggestionJob?.cancel()
        suggestions.value = emptyList()
    }

    /** TE-05: [value] is a palette `cssName`, or null for the calendar colour. */
    fun setColor(value: String?) = edit { it.copy(color = value) }

    /** TE-06 */
    fun setVisibility(value: EventVisibility) = edit { it.copy(visibility = value) }

    fun setDescription(value: String) = edit { it.copy(description = value) }

    /** Chooses the calendar (TE-16); locked with "Nur dieser Termin". */
    fun setCalendar(id: CalendarId) {
        if (editScope == SeriesScope.THIS) return
        edit { it.copy(calendarId = id) }
    }

    /**
     * "Ganztägig" on or off. The times of the timed event are kept for a switch back; without them a timed event starts at
     * 09:00 and lasts the default duration. The default reminder is swapped (see the class comment).
     */
    fun setAllDay(on: Boolean) = edit { d ->
        if (d.allDay == on) return@edit d
        val settings = platform.settings.value
        val moved = if (on) {
            val last = if (d.endTime == LocalTime.MIDNIGHT && d.endDate.isAfter(d.startDate)) d.endDate.minusDays(1) else d.endDate
            d.copy(allDay = true, keptTimes = d.startTime to d.endTime, endDate = maxOf(d.startDate, last))
        } else {
            val duration = settings.defaultDurationMinutes.toLong()
            val kept = d.keptTimes
            val startTime = kept?.first ?: DEFAULT_START
            val start = LocalDateTime.of(d.startDate, startTime)
            // Without remembered times (an all-day event, also a multi-day one) the event lasts the default duration on its first day.
            var end = if (kept != null) LocalDateTime.of(maxOf(d.startDate, d.endDate), kept.second) else start.plusMinutes(duration)
            if (!end.isAfter(start)) end = start.plusMinutes(duration)
            d.copy(allDay = false, startTime = startTime, endDate = end.toLocalDate(), endTime = end.toLocalTime())
        }
        val reminders = if (isNew && !d.remindersTouched) {
            d.reminders.filter { it !is ReminderSpec.BeforeStart && it !is ReminderSpec.AllDayAt } + ReminderOptions.defaults(settings, on)
        } else {
            // The nearest reminder of the right kind, like the service does when it creates an event: nothing is lost silently.
            d.reminders.map { ReminderOptions.fit(it, on) }.distinct()
        }
        moved.copy(reminders = reminders, endRejected = false)
    }

    /** The start moves the end with it: the duration stays. */
    fun setStartDate(date: LocalDate) {
        if (state.value.datesLocked) return
        edit { d ->
            val shift = ChronoUnit.DAYS.between(d.startDate, date)
            d.copy(startDate = date, endDate = d.endDate.plusDays(shift), endRejected = false)
        }
        recurrence.setStart(date)
    }

    fun setStartTime(value: LocalTime) = edit { d ->
        val duration = Duration.between(d.startDateTime(), d.endDateTime()).coerceAtLeast(Duration.ZERO)
        val end = LocalDateTime.of(d.startDate, value).plus(duration)
        d.copy(startTime = value, endDate = end.toLocalDate(), endTime = end.toLocalTime(), endRejected = false)
    }

    fun setEndDate(date: LocalDate) {
        if (state.value.datesLocked) return
        edit { it.copy(endDate = date, endRejected = false) }
    }

    fun setEndTime(value: LocalTime) = edit { it.copy(endTime = value, endRejected = false) }

    /** The reminders the "+ Erinnerung" sheet offers now (ER-01): the presets of the event's kind that are not in the form yet. */
    fun reminderOptions(): List<ReminderSpec> = ReminderOptions.available(draft.value.allDay, draft.value.reminders)

    fun addReminder(spec: ReminderSpec) = edit { d ->
        if (spec in d.reminders) d else d.copy(reminders = d.reminders + spec, remindersTouched = true)
    }

    /** Removes the reminder at [index] of [FormState.reminders] (the chip's `index`). */
    fun removeReminder(index: Int) = edit { d ->
        if (index !in d.reminders.indices) d else d.copy(reminders = d.reminders.filterIndexed { i, _ -> i != index }, remindersTouched = true)
    }

    private inline fun edit(change: (Draft) -> Draft) {
        draft.update { d -> if (d.loaded && !d.notFound && !d.saving) change(d) else d }
    }

    // ---- Saving ----

    /**
     * Saves the form (TE-01). An end that is not valid only shows the error (the user fixes it); a form of an existing event without
     * changes just ends ([FormEffect.Saved], no snackbar, nothing is sent). Otherwise the platform's answer becomes the snackbar
     * ("Termin gespeichert" or "Termin geändert" with "Rückgängig", or the reason). [FormEffect.Saved] follows a saved change, a
     * refusal keeps the form open. The save runs on the app scope, so it is not lost when the form is left meanwhile.
     */
    fun save() {
        val d = draft.value
        if (!d.loaded || d.notFound || d.saving) return
        if (!isNew && !isDirty(d)) {
            channel.trySend(FormEffect.Saved)
            return
        }
        if (d.endError(time.zone) != null) {
            draft.update { it.copy(showErrors = true) }
            return
        }
        draft.update { it.copy(saving = true, showErrors = true) }
        saveScope.launch {
            val fields = fieldsOf(d)
            val result = try {
                when (val t = target) {
                    is FormTarget.New -> platform.createEvent(fields)
                    is FormTarget.Edit -> platform.updateEvent(t.ref, t.scope, fields)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                messages.post(UiMessage.ChangeFailed)
                draft.update { it.copy(saving = false) }
                return@launch
            }
            val hidden = platform.calendars.value.firstOrNull { it.id == fields.calendarId }?.hidden == true
            messages.post(result.toMessage(if (isNew) ChangeKind.CREATED else ChangeKind.CHANGED, hidden))
            if (result is ChangeResult.Saved) {
                channel.send(FormEffect.Saved)
            } else {
                val endRefused = (result as? ChangeResult.Rejected)?.reason == ChangeRejection.END_BEFORE_START
                draft.update { it.copy(saving = false, endRejected = endRefused) }
            }
        }
    }

    /**
     * The fields the platform gets (TE-13: the reminders include the alarms kept silently). Text and times the user did not touch are
     * handed back as they were: no trimming of an untouched title, and the original instants while the local fields are unchanged
     * (a local time of a DST overlap is two instants).
     */
    private fun fieldsOf(d: Draft): EventFields {
        val zone = time.zone
        val base = base
        val eventTime = if (d.allDay) {
            EventTime.AllDay(d.startDate, d.endDate)
        } else {
            EventTime.Timed(start = d.startInstant(zone), end = d.endInstant(zone), zoneId = d.zoneId)
        }
        return EventFields(
            title = if (base != null && d.title == base.title) base.title else d.title.trim(),
            time = eventTime,
            calendarId = d.calendarId ?: CalendarId(0),
            description = untouched(d.description, base?.description),
            location = untouched(d.location, base?.location),
            reminders = d.reminders,
            color = d.color,
            visibility = if (visibilityOffered(d.calendarId)) d.visibility else base?.visibility ?: EventVisibility.PUBLIC,
            recurrence = if (editScope == SeriesScope.THIS) RecurrenceChoice.Unchanged else recurrence.choice(isNew),
            attendees = if (attendees.editable && visibilityOffered(d.calendarId)) attendees.result(isNew) else attendees.unchanged(isNew),
        )
    }

    private fun visibilityOffered(calendar: CalendarId?): Boolean = platform.calendars.value.firstOrNull { it.id == calendar }?.kind == CalendarKind.OWN

    /** [value] of an optional text field: the base text itself while it is unchanged, else trimmed (blank = none). */
    private fun untouched(value: String, base: String?): String? =
        if (value == base.orEmpty()) base else value.trim().ifEmpty { null }

    private companion object {
        val DEFAULT_START: LocalTime = LocalTime.of(9, 0)
    }
}
