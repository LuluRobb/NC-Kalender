package de.lulurobb.nckalender.ui.importing

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.importing.ImportItem
import de.lulurobb.nckalender.model.importing.ImportPreview
import de.lulurobb.nckalender.model.importing.ImportProblem
import de.lulurobb.nckalender.model.importing.ImportTarget
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.ImportSource
import de.lulurobb.nckalender.state.toMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A calendar chip of the import screen (IM-02): only calendars that take new events. */
data class ImportCalendar(val id: CalendarId, val name: String, val color: Int)

/**
 * One event of the file as the screen shows it. [existing] is the "Schon vorhanden - wird aktualisiert" tag (IM-04);
 * [existingCalendar] is the name of the calendar that holds the copy when it is not the chosen one.
 */
data class ImportItemView(
    val title: String,
    val time: EventTime,
    val location: String?,
    val existing: Boolean,
    val existingCalendar: String?,
)

/** A hint below the chips that is not a problem of the file. */
enum class ImportNotice {
    /** The commit wrote nothing (the session was gone or the calendar takes no new event). The screen stays open. */
    NOTHING_IMPORTED,
}

/**
 * What the import screen shows (IM-02, 10.1). [loading] until the first preview is there; a [problem] replaces the content.
 * The counts follow the decisions of PROJEKTSTAND 5: [updatedCount] only counts events that are applied, [olderSkipped] events whose stored
 * copy is newer (shown, not applied, IM-04).
 */
data class ImportUiState(
    val loading: Boolean = true,
    val problem: ImportProblem? = null,
    val fileName: String? = null,
    val items: List<ImportItemView> = emptyList(),
    val newCount: Int = 0,
    val updatedCount: Int = 0,
    val olderSkipped: Int = 0,
    val skippedTasks: Int = 0,
    val calendars: List<ImportCalendar> = emptyList(),
    val calendarId: CalendarId? = null,
    /** The targets are computed again for a changed chip. */
    val retargeting: Boolean = false,
    val committing: Boolean = false,
    val notice: ImportNotice? = null,
) {
    /** "Importieren" is active: there is something to import, a calendar is chosen and nothing is running. */
    val canImport: Boolean
        get() = !loading && problem == null && items.isNotEmpty() && calendarId != null && !retargeting && !committing

    /** Writable calendars exist; without one the screen explains it and offers no import. */
    val hasCalendars: Boolean get() = calendars.isNotEmpty()
}

/** What the model tells its route, once. */
sealed interface ImportEffect {
    /** The import is done (the snackbar was posted) and the screen closes. */
    data object Done : ImportEffect
}

/**
 * State holder of the import screen (IM-02 to IM-04, 10.1, no ViewModel). Loading: the calendar of TE-15 is chosen if it takes events,
 * else the first one, then `previewImport` runs once. A chip change calls `retargetImport` (the last tap wins); "Importieren" calls
 * `commitImport` once (a second tap while it runs, or after it, does nothing); [discard] drops the session when the screen is left
 * without importing. All calls come from the main thread.
 *
 * [cleanupScope] runs the `cancelImport` call: it must outlive [scope], which ends together with the screen.
 */
class ImportModel(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val messages: AppMessages,
    private val source: ImportSource,
    private val cleanupScope: CoroutineScope = scope,
) {

    private data class Core(
        val loading: Boolean = true,
        val problem: ImportProblem? = null,
        val fileName: String? = null,
        val items: List<ImportItem> = emptyList(),
        val olderSkipped: Int = 0,
        val skippedTasks: Int = 0,
        val calendarId: CalendarId? = null,
        val retargeting: Boolean = false,
        val committing: Boolean = false,
        val notice: ImportNotice? = null,
    )

    private val core = MutableStateFlow(Core(fileName = source.fileName))
    private var sessionId = 0L
    private var retargetJob: Job? = null
    private var commitStarted = false
    private var committed = false
    private var discarded = false
    private val mutableEffects = Channel<ImportEffect>(Channel.BUFFERED)

    val effects: Flow<ImportEffect> = mutableEffects.receiveAsFlow()

    val state: StateFlow<ImportUiState> = combine(core, platform.calendars) { c, calendars -> build(c, calendars) }
        .stateIn(scope, SharingStarted.Eagerly, build(core.value, platform.calendars.value))

    init {
        scope.launch { load() }
    }

    private suspend fun load() {
        source.problem?.let { problem ->
            core.update { it.copy(loading = false, problem = problem) }
            return
        }
        val choices = writable(platform.calendars.value)
        val preferred = platform.newEventFields(null, null, false).calendarId
        val selected = (choices.firstOrNull { it.id == preferred } ?: choices.firstOrNull())?.id
        val preview = platform.previewImport(source.text, source.fileName, selected)
        sessionId = preview.sessionId
        apply(preview, selected)
    }

    private fun apply(preview: ImportPreview, selected: CalendarId?) {
        core.update { old ->
            if (preview.problem != null) {
                Core(loading = false, problem = preview.problem, fileName = preview.fileName ?: old.fileName, calendarId = selected)
            } else {
                Core(
                    loading = false,
                    fileName = preview.fileName ?: old.fileName,
                    items = preview.items,
                    olderSkipped = preview.olderSkipped,
                    skippedTasks = preview.skippedTasks,
                    calendarId = selected,
                )
            }
        }
    }

    /** The user taps a calendar chip (IM-02): the targets are computed again for it (IM-04). */
    fun selectCalendar(id: CalendarId) {
        val current = core.value
        if (current.loading || current.problem != null || current.committing || id == current.calendarId) return
        if (writable(platform.calendars.value).none { it.id == id }) return
        core.update { it.copy(calendarId = id, retargeting = true, notice = null) }
        retargetJob?.cancel()
        retargetJob = scope.launch {
            val preview = platform.retargetImport(sessionId, id)
            if (core.value.calendarId != id) return@launch
            apply(preview, id)
        }
    }

    /** "Importieren" (IM-02): writes the file once. On success the result is posted as a snackbar and [ImportEffect.Done] follows. */
    fun commit() {
        if (commitStarted || !state.value.canImport) return
        val calendar = state.value.calendarId ?: return
        commitStarted = true
        core.update { it.copy(committing = true, notice = null) }
        scope.launch {
            val result = platform.commitImport(sessionId, calendar)
            if (result.created == 0 && result.updated == 0 && result.olderSkipped == 0) {
                // The core writes nothing for a lost session or a calendar that takes no new event; the session stays open.
                commitStarted = false
                core.update { it.copy(committing = false, notice = ImportNotice.NOTHING_IMPORTED) }
                return@launch
            }
            committed = true
            messages.post(result.toMessage())
            mutableEffects.send(ImportEffect.Done)
        }
    }

    /** The screen was left (close, back, process of the app ends the model): drops the session unless it was imported. Once. */
    fun discard() {
        if (committed || discarded) return
        discarded = true
        val id = sessionId
        if (id != 0L) cleanupScope.launch { platform.cancelImport(id) }
    }

    private fun build(c: Core, calendars: List<CalendarInfo>): ImportUiState {
        val choices = writable(calendars)
        val names = calendars.associate { it.id to it.displayName }
        val selected = c.calendarId ?: choices.firstOrNull()?.id.takeIf { !c.loading }
        val updates = c.items.count { it.target is ImportTarget.Update }
        return ImportUiState(
            loading = c.loading,
            problem = c.problem,
            fileName = c.fileName,
            items = c.items.map { item ->
                val target = item.target
                val copy = (target as? ImportTarget.Update)?.calendarId
                ImportItemView(
                    title = item.title,
                    time = item.time,
                    location = item.location,
                    existing = target is ImportTarget.Update,
                    existingCalendar = copy?.takeIf { it != selected }?.let { names[it] },
                )
            },
            newCount = c.items.count { it.target is ImportTarget.New },
            updatedCount = (updates - c.olderSkipped).coerceAtLeast(0),
            olderSkipped = c.olderSkipped,
            skippedTasks = c.skippedTasks,
            calendars = choices,
            calendarId = selected,
            retargeting = c.retargeting,
            committing = c.committing,
            notice = c.notice,
        )
    }

    private fun writable(calendars: List<CalendarInfo>): List<ImportCalendar> = calendars
        .filter { it.rights.canCreate && (it.components.isEmpty() || ComponentType.VEVENT in it.components) }
        .sortedBy { it.order }
        .map { ImportCalendar(it.id, it.displayName, it.color) }
}
