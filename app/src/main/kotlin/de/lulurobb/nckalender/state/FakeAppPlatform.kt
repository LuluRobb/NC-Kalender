package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.importing.ImportPreview
import de.lulurobb.nckalender.model.importing.ImportResult
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.model.update.UpdateState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime

/**
 * In-memory [AppPlatform] for unit tests and the debug gallery (fakes instead of mocks, 11). All state flows are
 * public [MutableStateFlow]s, so a test or a gallery scenario sets what the screen should see. Calls are
 * recorded in the `*Calls` lists. Actions that only change state ([updateSettings], [setCalendarHidden],
 * [setCalendarColor], [markNoticeShown], [acknowledgeNotice]) do that, like the real platform would.
 * Change results come from [changeResult]. The data it holds is whatever the caller puts in: there is no
 * built-in sample data.
 */
class FakeAppPlatform(private val time: TimeSource = TimeSource()) : AppPlatform {

    override val account = MutableStateFlow<AccountView?>(null)
    override val setup = MutableStateFlow<SetupView>(SetupView.Done)
    override val settings = MutableStateFlow(AppSettings())
    override val calendars = MutableStateFlow<List<CalendarInfo>>(emptyList())
    override val syncOverview = MutableStateFlow(IDLE_OVERVIEW)
    override val lastSyncReport = MutableStateFlow<SyncReport?>(null)
    override val notices = MutableStateFlow<List<Notice>>(emptyList())
    override val permissions = MutableStateFlow(PermissionState(notificationsAllowed = true, exactAlarmsAllowed = true))
    override val update = MutableStateFlow<UpdateState>(UpdateState.NotConfigured)
    override var versionName: String = "0.1.0-dev"

    /** Occurrences returned by [occurrences] (filtered by the requested range). */
    val occurrenceList = MutableStateFlow<List<Occurrence>>(emptyList())

    /** Details returned by [eventDetail]. */
    val details = MutableStateFlow<Map<OccurrenceRef, EventDetail>>(emptyMap())
    val conflictList = MutableStateFlow<List<ConflictView>>(emptyList())
    val rejectedList = MutableStateFlow<List<EventDetail>>(emptyList())

    /** The result of every create, update, move, delete and undo call. */
    var changeResult: ChangeResult = ChangeResult.Saved(UndoToken(1))

    /** The scopes [allowedScopes] returns. */
    var allowedScopeSet: Set<SeriesScope> = SeriesScope.entries.toSet()

    /** The fields [newEventFields] and [fieldsForEdit] return as the base (time is replaced by the arguments). */
    var baseFields: EventFields? = null

    /** Preview returned by [previewImport] and [retargetImport]. */
    var importPreview: ImportPreview = ImportPreview(sessionId = 1, fileName = null, items = emptyList(), skippedTasks = 0, problem = null)
    var importResult: ImportResult = ImportResult(created = 0, updated = 0)
    var pendingForLogout: Int = 0

    val syncRequests = mutableListOf<SyncTrigger>()
    val submittedServers = mutableListOf<String>()
    val createdEvents = mutableListOf<EventFields>()
    val updatedEvents = mutableListOf<Triple<OccurrenceRef, SeriesScope, EventFields>>()
    val movedEvents = mutableListOf<Triple<OccurrenceRef, SeriesScope, EventTime>>()
    val deletedEvents = mutableListOf<Pair<OccurrenceRef, SeriesScope>>()
    val undoneTokens = mutableListOf<UndoToken>()
    val resolvedConflicts = mutableListOf<Pair<ObjectId, ConflictChoice>>()
    val retriedObjects = mutableListOf<ObjectId>()
    val takenServerVersions = mutableListOf<ObjectId>()
    val committedImports = mutableListOf<Pair<Long, CalendarId>>()
    var cancelLoginCalls = 0
    var reloginCalls = 0
    var logoutCalls = 0
    var permissionRefreshes = 0
    var updateChecks = 0
    var updateStarts = 0

    override fun occurrences(from: Instant, to: Instant): Flow<List<Occurrence>> =
        occurrenceList.map { list -> list.filter { overlaps(it.time, from, to) } }

    private fun overlaps(time: EventTime, from: Instant, to: Instant): Boolean {
        val zone = this.time.zone
        val (start, end) = when (time) {
            is EventTime.Timed -> time.start to time.end
            is EventTime.AllDay ->
                time.start.atStartOfDay(zone).toInstant() to time.endInclusive.plusDays(1).atStartOfDay(zone).toInstant()
        }
        // An event with no duration still counts at its instant.
        return start < to && (end > from || (end == start && start >= from))
    }

    override fun eventDetail(ref: OccurrenceRef): Flow<EventDetail?> = details.map { it[ref] }

    override fun conflicts(): Flow<List<ConflictView>> = conflictList

    override fun rejectedEvents(): Flow<List<EventDetail>> = rejectedList

    override suspend fun newEventFields(start: LocalDateTime?, end: LocalDateTime?, allDay: Boolean): EventFields {
        val begin = start ?: time.localNow().withMinute(0).withSecond(0).withNano(0).plusHours(1)
        val finish = end ?: begin.plusMinutes(settings.value.defaultDurationMinutes.toLong())
        val eventTime = if (allDay) {
            EventTime.AllDay(begin.toLocalDate(), finish.toLocalDate())
        } else {
            EventTime.Timed(begin.atZone(time.zone).toInstant(), finish.atZone(time.zone).toInstant(), time.zone.id)
        }
        val base = baseFields ?: EventFields(
            title = "",
            time = eventTime,
            calendarId = calendars.value.firstOrNull { it.rights.canCreate }?.id ?: CalendarId(0),
            description = null,
            location = null,
            reminders = emptyList(),
            recurrence = RecurrenceChoice.None,
        )
        return base.copy(time = eventTime)
    }

    override suspend fun fieldsForEdit(ref: OccurrenceRef, scope: SeriesScope): EventFields? {
        val detail = details.value[ref] ?: return null
        return EventFields(
            title = detail.title,
            time = detail.time,
            calendarId = detail.calendarId,
            description = detail.description,
            location = detail.location,
            reminders = detail.reminders,
            recurrence = RecurrenceChoice.Unchanged,
        )
    }

    override suspend fun allowedScopes(ref: OccurrenceRef, dayShift: Boolean): Set<SeriesScope> = allowedScopeSet

    override suspend fun createEvent(fields: EventFields): ChangeResult {
        createdEvents += fields
        return changeResult
    }

    override suspend fun updateEvent(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields): ChangeResult {
        updatedEvents += Triple(ref, scope, fields)
        return changeResult
    }

    override suspend fun moveEvent(ref: OccurrenceRef, scope: SeriesScope, newTime: EventTime): ChangeResult {
        movedEvents += Triple(ref, scope, newTime)
        return changeResult
    }

    override suspend fun deleteEvent(ref: OccurrenceRef, scope: SeriesScope): ChangeResult {
        deletedEvents += ref to scope
        return changeResult
    }

    override suspend fun undo(token: UndoToken): ChangeResult {
        undoneTokens += token
        return changeResult
    }

    override suspend fun resolveConflict(objectId: ObjectId, choice: ConflictChoice) {
        resolvedConflicts += objectId to choice
        conflictList.value = conflictList.value.filterNot { it.objectId == objectId }
    }

    override suspend fun retryRejected(objectId: ObjectId) {
        retriedObjects += objectId
    }

    override suspend fun takeServerVersion(objectId: ObjectId) {
        takenServerVersions += objectId
    }

    override fun setCalendarHidden(id: CalendarId, hidden: Boolean) {
        calendars.value = calendars.value.map { if (it.id == id) it.copy(hidden = hidden) else it }
    }

    override fun setCalendarColor(id: CalendarId, color: Int?) {
        calendars.value = calendars.value.map {
            if (it.id == id) it.copy(colorOverride = color, color = color ?: it.serverColor ?: it.color) else it
        }
    }

    override suspend fun previewImport(text: String, fileName: String?, calendarId: CalendarId?): ImportPreview = importPreview

    override suspend fun retargetImport(sessionId: Long, calendarId: CalendarId): ImportPreview = importPreview

    override suspend fun commitImport(sessionId: Long, calendarId: CalendarId): ImportResult {
        committedImports += sessionId to calendarId
        return importResult
    }

    override fun requestSync(trigger: SyncTrigger) {
        syncRequests += trigger
    }

    override fun markNoticeShown(id: Long) {
        notices.value = notices.value.map { if (it.id == id) it.copy(snackbarShown = true) else it }
    }

    override fun acknowledgeNotice(id: Long) {
        notices.value = notices.value.map { if (it.id == id) it.copy(acknowledged = true) else it }
    }

    override fun submitServer(address: String) {
        submittedServers += address
    }

    override fun cancelLogin() {
        cancelLoginCalls++
    }

    override fun startRelogin() {
        reloginCalls++
    }

    override suspend fun pendingChangesForLogout(): Int = pendingForLogout

    override suspend fun logout() {
        logoutCalls++
        account.value = null
    }

    override fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settings.value = transform(settings.value)
    }

    override fun refreshPermissions() {
        permissionRefreshes++
    }

    override fun checkForUpdate() {
        updateChecks++
    }

    override fun startUpdate() {
        updateStarts++
    }

    /** A refusal for the next change calls, for example a read only calendar. */
    fun rejectChanges(reason: ChangeRejection) {
        changeResult = ChangeResult.Rejected(reason)
    }

    companion object {
        /** A sync overview with nothing to report. */
        val IDLE_OVERVIEW = SyncOverview(
            running = false,
            offline = false,
            pendingCount = 0,
            conflictCount = 0,
            rejectedCount = 0,
            authInvalid = false,
            problem = null,
            lastSuccessAt = null,
            oldestPendingAt = null,
            lastUploadFailed = false,
        )

        /** Helper for tests: [IDLE_OVERVIEW] waiting since [seconds] before [now]. */
        fun overviewWaiting(now: Instant, seconds: Long, pending: Int = 1): SyncOverview =
            IDLE_OVERVIEW.copy(pendingCount = pending, oldestPendingAt = now.minus(Duration.ofSeconds(seconds)))
    }
}
