package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarDeleteInfo
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.CalendarInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.CalendarRights
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.colorChangeable
import de.lulurobb.nckalender.model.ShareKind
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.account.AccountActionResult
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.model.account.AccountView
import de.lulurobb.nckalender.model.account.SetupError
import de.lulurobb.nckalender.model.account.SetupView
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeCandidate
import de.lulurobb.nckalender.model.event.AttendeeSearchResult
import de.lulurobb.nckalender.model.event.AttendeeSource
import de.lulurobb.nckalender.model.event.AttendeeStatus
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.EventColors
import de.lulurobb.nckalender.model.event.InvitationAnswer
import de.lulurobb.nckalender.model.event.LocationSuggestions
import de.lulurobb.nckalender.model.event.LocationUse
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.importing.ImportPreview
import de.lulurobb.nckalender.model.place.DeviceFix
import de.lulurobb.nckalender.model.place.GeoBounds
import de.lulurobb.nckalender.model.place.GeoPoint
import de.lulurobb.nckalender.model.place.PlaceHit
import de.lulurobb.nckalender.model.place.PlaceResult
import de.lulurobb.nckalender.model.search.SearchLogic
import de.lulurobb.nckalender.model.search.SearchResult
import de.lulurobb.nckalender.model.importing.ImportResult
import de.lulurobb.nckalender.model.settings.AppSettings
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.model.system.PermissionState
import de.lulurobb.nckalender.model.update.UpdateState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime

/**
 * In-memory [AppPlatform] for unit tests and the debug gallery (fakes instead of mocks, 11). It is test and gallery
 * code that lives in `src/main` only so that both source sets can use it (R8 removes it from release); no
 * release code path may create it (`FakeAppPlatformUsageTest` checks that).
 *
 * All state flows are public [MutableStateFlow]s, so a test or a gallery scenario sets what the screen should
 * see. Calls are recorded in the lists below. The actions behave like the real platform in the way the
 * screens can observe:
 * - Events: [createEvent], [updateEvent], [moveEvent], [deleteEvent] and [undo] change [occurrenceList] and
 *   [details] and hand out undo tokens; they refuse a read only calendar, an unknown event, an end before the
 *   start and an unknown token. Series scopes are simplified: THIS changes one occurrence, the other scopes
 *   all occurrences of the object (delete: from the given occurrence on for THIS_AND_FOLLOWING). With
 *   [changeResult] set, every change call only returns that result and changes nothing.
 * - Setup: [submitServer], [cancelLogin], [startRelogin] and [logout] move [setup] through the states the
 *   contract of [AppPlatform] describes; [completeLogin] and [failLogin] finish a login from a test. A started login
 *   also sends its address through [openBrowser] (once, like the real flow); [deviceEntryMayRemain] is set by
 *   [failLogin] and reset by the next attempt.
 * - Sync: [requestSync] clears waiting changes unless offline or the login is rejected; [retryRejected] and
 *   [takeServerVersion] shrink [rejectedList].
 * There is no built-in sample data.
 */
class FakeAppPlatform(private val time: TimeSource = TimeSource()) : AppPlatform {

    override val account = MutableStateFlow<AccountView?>(null)
    override val accountLoaded = MutableStateFlow(true)
    override val accountFailed = MutableStateFlow(false)
    override val setup = MutableStateFlow<SetupView>(SetupView.Done)
    override val settings = MutableStateFlow(AppSettings())
    override val calendars = MutableStateFlow<List<CalendarInfo>>(emptyList())
    override val syncOverview = MutableStateFlow(IDLE_OVERVIEW)
    override val lastSyncReport = MutableStateFlow<SyncReport?>(null)
    override val notices = MutableStateFlow<List<Notice>>(emptyList())
    override val permissions = MutableStateFlow(PermissionState(notificationsAllowed = true, exactAlarmsAllowed = true))
    override val update = MutableStateFlow<UpdateState>(UpdateState.NotConfigured)
    override var versionName: String = "0.1.0-dev"

    private val browserEvents = Channel<String>(Channel.CONFLATED)

    /** Like the real flow: one conflated event per started login, kept until a collector takes it. */
    override val openBrowser: Flow<String> = browserEvents.receiveAsFlow()

    /** A test or a gallery scenario sets it; [submitServer], [cancelLogin] and [logout] reset it like the real flow. */
    override val deviceEntryMayRemain = MutableStateFlow(false)

    /** Occurrences returned by [occurrences] (filtered by the requested range). */
    val occurrenceList = MutableStateFlow<List<Occurrence>>(emptyList())

    /** Details returned by [eventDetail]. */
    val details = MutableStateFlow<Map<OccurrenceRef, EventDetail>>(emptyMap())
    val conflictList = MutableStateFlow<List<ConflictView>>(emptyList())
    val rejectedList = MutableStateFlow<List<RejectedEvent>>(emptyList())

    /**
     * When set, every create, update, move, delete and undo call returns this result and changes nothing. Null (the
     * default) = behave like the platform.
     */
    var changeResult: ChangeResult? = null

    /** When set, [allowedScopes] returns this set. Null = derive it from the event (WH-05, 14.1 Nr. 13). */
    var allowedScopeSet: Set<SeriesScope>? = null

    /** The fields [newEventFields] returns as the base (time is replaced by the arguments). */
    var baseFields: EventFields? = null

    /** Preview returned by [previewImport] and [retargetImport]. */
    var importPreview: ImportPreview = ImportPreview(sessionId = 1, fileName = null, items = emptyList(), skippedTasks = 0, problem = null)
    var importResult: ImportResult = ImportResult(created = 0, updated = 0)
    var pendingForLogout: Int = 0

    /** The accounts of the list under Einstellungen > Konten (KO-07); a test or a scenario fills it, [logoutAccount] removes from it. */
    override val accounts = MutableStateFlow<List<AccountListItem>>(emptyList())

    /** The account the add mode leads back to (KO-08); null = no account is being added. */
    override val returnToAccount = MutableStateFlow<AccountListItem?>(null)

    /** The profile pictures by account key (KO-12); a test or a scenario sets it (the gallery writes sample PNGs first). */
    override val accountAvatars = MutableStateFlow<Map<Int, AccountAvatar>>(emptyMap())

    /** How often [refreshAccountAvatars] was called (the account sheet and the account list ask when they open). */
    var avatarRefreshRequests = 0
        private set

    override fun refreshAccountAvatars() {
        avatarRefreshRequests++
    }

    /** What [switchAccount], [addAccount] and [cancelAddAccount] return (nothing else changes: the real process would restart). */
    var switchResult: AccountActionResult = AccountActionResult.RESTARTING
    var addResult: AccountActionResult = AccountActionResult.RESTARTING
    var cancelAddResult: AccountActionResult = AccountActionResult.RESTARTING

    /** When set, [logoutAccount] returns it and changes nothing; null = behave like the platform (inactive account removed, active one logged out). */
    var logoutAccountResult: AccountActionResult? = null

    /** The pending changes [pendingChangesForLogout] reports per account key; an account missing here reports 0. */
    var pendingByAccount: Map<Int, Int> = emptyMap()

    /** Milliseconds the account calls wait before they return, so a test or scenario can look at the overlay of a running switch. */
    var accountCallDelayMillis: Long = 0

    val switchRequests = mutableListOf<Int>()
    var addRequests = 0
    var cancelAddRequests = 0
    val accountLogoutRequests = mutableListOf<Int>()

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
    val cancelledImports = mutableListOf<Long>()
    val retargetedImports = mutableListOf<Pair<Long, CalendarId>>()
    val importPreviews = mutableListOf<Triple<String, String?, CalendarId?>>()

    /** Returned by [insertPrefill]; null = no prefill. */
    var insertPrefillResult: EventFields? = null
    val insertPrefillRequests = mutableListOf<Map<String, Any?>>()
    var cancelLoginCalls = 0

    /** Number of [onSetupForeground] and [onSetupBackground] calls, and whether the last one was the foreground. */
    var setupForegroundCalls = 0
    var setupBackgroundCalls = 0
    var setupVisible = true
    var reloginCalls = 0
    var logoutCalls = 0
    var permissionRefreshes = 0

    /** Number of [onAppStarted], [onAppResumed] and [onAppStopped] calls. */
    var appStarts = 0
    var appResumes = 0
    var appStops = 0

    /** The purposes [allowedScopes] was asked with, in order. */
    val scopePurposes = mutableListOf<ScopePurpose>()
    var updateChecks = 0
    var updateStarts = 0

    private class Snapshot(val occurrences: List<Occurrence>, val details: Map<OccurrenceRef, EventDetail>)

    private val snapshots = mutableMapOf<Long, Snapshot>()
    private var nextToken = 1L
    private var nextObjectId = 1_000L
    private var nextReportId = 1L

    /** The server address the flow showed or used last (the prefill of a cancelled login, like the core). */
    private var shownBase = ""

    /** Whether the running login flow is a re-login (kept across the states without that flag). */
    private var reloginFlow = false

    override fun occurrences(from: Instant, to: Instant): Flow<List<Occurrence>> =
        occurrenceList.map { list -> list.filter { overlaps(it.time, from, to) } }

    private fun instants(time: EventTime): Pair<Instant, Instant> {
        val zone = this.time.zone
        return when (time) {
            is EventTime.Timed -> time.start to time.end
            is EventTime.AllDay ->
                time.start.atStartOfDay(zone).toInstant() to time.endInclusive.plusDays(1).atStartOfDay(zone).toInstant()
        }
    }

    private fun overlaps(time: EventTime, from: Instant, to: Instant): Boolean {
        val (start, end) = instants(time)
        // An event with no duration still counts at its instant.
        return start < to && (end > from || (end == start && start >= from))
    }

    override fun eventDetail(ref: OccurrenceRef): Flow<EventDetail?> = details.map { it[ref] }

    override fun searchEvents(query: String): Flow<SearchResult> =
        kotlinx.coroutines.flow.combine(occurrenceList, details) { list, detailMap ->
            val needle = SearchLogic.normalize(query.trim())
            if (needle.length < SearchLogic.MIN_LENGTH) {
                SearchResult.EMPTY
            } else {
                val sorted = list
                    .filter { SearchLogic.matches(needle, it.title, it.location, detailMap[it.ref]?.description) }
                    .sortedBy { instants(it.time).first }
                SearchLogic.limit(sorted, time.today().atStartOfDay(time.zone).toInstant(), time.zone)
            }
        }

    override fun conflicts(): Flow<List<ConflictView>> = conflictList

    override fun rejectedEvents(): Flow<List<RejectedEvent>> = rejectedList

    override suspend fun newEventFields(start: LocalDateTime?, end: LocalDateTime?, allDay: Boolean): EventFields {
        val begin = start ?: time.localNow().withMinute(0).withSecond(0).withNano(0).plusHours(1)
        val eventTime = if (allDay) {
            // One day unless the caller gives a later end date: a default duration never makes a two-day event.
            val lastDay = end?.toLocalDate()?.takeIf { it.isAfter(begin.toLocalDate()) } ?: begin.toLocalDate()
            EventTime.AllDay(begin.toLocalDate(), lastDay)
        } else {
            val finish = end ?: begin.plusMinutes(settings.value.defaultDurationMinutes.toLong())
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
            color = detail.color,
            visibility = detail.visibility,
            // Like the service: null for a foreign organizer (not editable), else without the organizer and its own attendee line.
            attendees = detail.attendees.firstOrNull { it.isOrganizer }.let { organizer ->
                if (organizer != null && !organizer.isUser) null else detail.attendees.filter { !it.isOrganizer && it.key != organizer?.key }
            },
        )
    }

    override suspend fun fieldsForDuplicate(ref: OccurrenceRef): EventFields? {
        val detail = details.value[ref] ?: return null
        val writable = calendarOf(detail.calendarId)?.rights?.canCreate == true
        return EventFields(
            title = detail.title,
            time = detail.time,
            calendarId = if (writable) detail.calendarId else calendars.value.firstOrNull { it.rights.canCreate }?.id ?: CalendarId(0),
            description = detail.description,
            location = detail.location,
            reminders = detail.reminders.filter { it !is ReminderSpec.Kept },
            recurrence = (detail.recurrence as? RecurrenceInfo.Representable)?.let { RecurrenceChoice.Set(it.spec) } ?: RecurrenceChoice.None,
            color = detail.color,
            visibility = detail.visibility,
        )
    }

    /** Fake of the location suggestions: the locations of the known events, ranked as the core does. */
    override suspend fun locationSuggestions(input: String): List<String> {
        val uses = details.value.values.mapNotNull { it.location }.groupingBy { it }.eachCount().map { LocationUse(it.key, it.value, 0L) }
        return LocationSuggestions.suggest(input, uses)
    }

    /** Fake of the share file: a minimal calendar with the event. */
    override suspend fun shareIcs(ref: OccurrenceRef): String? =
        details.value[ref]?.let { "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:fake-${ref.objectId.value}\r\nSUMMARY:${it.title}\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n" }

    /** TN-01: the people [searchAttendees] finds (name or address contains the query); [attendeeSearchOffline] true answers offline. */
    var attendeeDirectory: List<AttendeeCandidate> = emptyList()
    var attendeeSearchOffline: Boolean = false
    val attendeeQueries = mutableListOf<String>()
    val answeredInvitations = mutableListOf<Pair<OccurrenceRef, InvitationAnswer>>()

    override suspend fun searchAttendees(query: String): AttendeeSearchResult {
        attendeeQueries += query
        if (attendeeSearchOffline) return AttendeeSearchResult.OFFLINE
        val text = query.trim()
        if (text.length < 2) return AttendeeSearchResult.EMPTY
        val hits = attendeeDirectory.filter { it.address.contains(text, ignoreCase = true) || it.name.orEmpty().contains(text, ignoreCase = true) }
        return AttendeeSearchResult(users = hits.filter { it.source == AttendeeSource.USER }, contacts = hits.filter { it.source == AttendeeSource.CONTACT })
    }

    /**
     * TE-03: the places [searchPlaces] answers for every query of at least 3 characters (no filtering by text: the test sets what the
     * service "finds"); [placeAt] answers the first one. [placesOffline] and [placesFailed] answer like the real lookup.
     */
    var places: List<PlaceHit> = emptyList()
    var placesOffline: Boolean = false
    var placesFailed: Boolean = false
    val placeQueries = mutableListOf<String>()
    val reversePoints = mutableListOf<GeoPoint>()

    /** TE-03: the device has Internet (tests switch it to go offline). Independent of [syncOverview]. */
    override val internetAvailable = MutableStateFlow(true)

    /** TE-03: what [currentLocation] and [prepareMap] answer (no map by default, like the gallery). */
    var deviceFix: DeviceFix = DeviceFix.Unavailable
    var mapStyle: String? = null

    override suspend fun searchPlaces(query: String, near: GeoBounds?): PlaceResult {
        placeQueries += query
        if (placesOffline) return PlaceResult.OFFLINE
        if (placesFailed) return PlaceResult.FAILED
        if (query.trim().length < 3) return PlaceResult.EMPTY
        return if (places.isEmpty()) PlaceResult.EMPTY else PlaceResult(hits = places)
    }

    override suspend fun placeAt(point: GeoPoint): PlaceResult {
        reversePoints += point
        if (placesOffline) return PlaceResult.OFFLINE
        if (placesFailed) return PlaceResult.FAILED
        return if (places.isEmpty()) PlaceResult.EMPTY else PlaceResult(hits = places.take(1))
    }

    override suspend fun currentLocation(): DeviceFix = deviceFix

    override fun prepareMap(): String? = mapStyle

    /** TN-03: sets the own answer in the detail (and the user's attendee row) of every occurrence of the object; queued like a change. */
    override suspend fun answerInvitation(ref: OccurrenceRef, answer: InvitationAnswer): ChangeResult {
        answeredInvitations += ref to answer
        changeResult?.let { return it }
        val detail = details.value[ref] ?: return ChangeResult.Rejected(ChangeRejection.NOT_FOUND)
        if (!detail.canAnswer) return ChangeResult.Rejected(ChangeRejection.READ_ONLY)
        details.value = details.value.mapValues { (key, d) ->
            if (key.objectId != ref.objectId) d else d.copy(
                ownAnswer = answer.status,
                attendees = d.attendees.map { if (it.isUser && !it.isOrganizer) it.copy(status = answer.status) else it },
            )
        }
        markPending()
        return ChangeResult.Saved(null)
    }

    override suspend fun allowedScopes(ref: OccurrenceRef, dayShift: Boolean, purpose: ScopePurpose): Set<SeriesScope> {
        scopePurposes += purpose
        allowedScopeSet?.let { return it }
        val recurring = occurrenceList.value.firstOrNull { it.ref == ref }?.isRecurring
            ?: details.value[ref]?.let { it.recurrence !is RecurrenceInfo.None }
            ?: false
        if (!recurring) return setOf(SeriesScope.ALL)
        val custom = details.value[ref]?.recurrence is RecurrenceInfo.Custom
        // 14.1 Nr. 13: a day shift of a rule the form cannot show does not offer "Alle Termine"; a deletion ignores the shift.
        val shifted = dayShift && purpose == ScopePurpose.EDIT
        return if (shifted && custom) setOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING) else SeriesScope.entries.toSet()
    }

    // ---- Events ----

    private fun calendarOf(id: CalendarId): CalendarInfo? = calendars.value.firstOrNull { it.id == id }

    private fun saveSnapshot(): ChangeResult {
        val token = nextToken++
        snapshots[token] = Snapshot(occurrenceList.value, details.value)
        return ChangeResult.Saved(UndoToken(token))
    }

    private fun refuse(fields: EventFields?, ref: OccurrenceRef?, needs: (CalendarInfo) -> Boolean): ChangeResult.Rejected? {
        if (ref != null && occurrenceList.value.none { it.ref == ref } && details.value[ref] == null) {
            return ChangeResult.Rejected(ChangeRejection.NOT_FOUND)
        }
        val calendarId = fields?.calendarId
            ?: ref?.let { r -> occurrenceList.value.firstOrNull { it.ref == r }?.calendarId ?: details.value[r]?.calendarId }
        val calendar = calendarId?.let(::calendarOf)
        if (calendar != null && !needs(calendar)) return ChangeResult.Rejected(ChangeRejection.READ_ONLY)
        val eventTime = fields?.time
        if (eventTime is EventTime.Timed && eventTime.end < eventTime.start) {
            return ChangeResult.Rejected(ChangeRejection.END_BEFORE_START)
        }
        return null
    }

    private fun colorOf(id: CalendarId): Int = calendarOf(id)?.color ?: 0xFF66707A.toInt()

    private fun detailOf(ref: OccurrenceRef, fields: EventFields, recurring: Boolean, invitation: Boolean = false) = EventDetail(
        ref = ref,
        calendarId = fields.calendarId,
        title = fields.title,
        time = fields.time,
        description = fields.description,
        location = fields.location,
        reminders = fields.reminders,
        recurrence = if (recurring && fields.recurrence is RecurrenceChoice.Set) {
            RecurrenceInfo.Representable((fields.recurrence as RecurrenceChoice.Set).spec)
        } else {
            RecurrenceInfo.None
        },
        canEdit = true,
        canDelete = true,
        isInvitation = invitation,
        hasConflict = false,
        uploadRejected = false,
        color = fields.color,
        visibility = fields.visibility,
        attendees = peopleOf(fields.attendees.orEmpty(), null),
    )

    /** TN-01: the detail rows of [attendees]: the user as organizer first (if there are attendees and no organizer yet). */
    private fun peopleOf(attendees: List<Attendee>, organizer: Attendee?): List<Attendee> {
        if (attendees.isEmpty()) return emptyList()
        val head = organizer ?: Attendee(address = account.value?.loginName?.let { "$it@example.org" } ?: "ich@example.org", name = account.value?.displayName, status = AttendeeStatus.ACCEPTED, isOrganizer = true, isUser = true)
        return listOf(head) + attendees
    }

    private fun markPending(count: Int = 1) {
        syncOverview.value = syncOverview.value.let {
            it.copy(pendingCount = it.pendingCount + count, oldestPendingAt = it.oldestPendingAt ?: time.now())
        }
    }

    override suspend fun createEvent(fields: EventFields): ChangeResult {
        createdEvents += fields
        changeResult?.let { return it }
        refuse(fields, null) { it.rights.canCreate }?.let { return it }
        val result = saveSnapshot()
        val ref = OccurrenceRef(ObjectId(nextObjectId++), "")
        val recurring = fields.recurrence is RecurrenceChoice.Set
        occurrenceList.value += Occurrence(
            ref = ref,
            calendarId = fields.calendarId,
            title = fields.title,
            location = fields.location,
            time = fields.time,
            color = EventColors.displayArgb(fields.color) ?: colorOf(fields.calendarId),
            isRecurring = recurring,
            readOnly = false,
            hasConflict = false,
        )
        details.value += ref to detailOf(ref, fields, recurring)
        markPending()
        return result
    }

    /** The occurrences a change with [scope] on [ref] touches. */
    private fun affected(ref: OccurrenceRef, scope: SeriesScope): List<OccurrenceRef> {
        val all = occurrenceList.value.filter { it.ref.objectId == ref.objectId }
        val from = occurrenceList.value.firstOrNull { it.ref == ref }?.time?.let { instants(it).first }
        return when (scope) {
            SeriesScope.THIS -> listOf(ref)
            SeriesScope.ALL -> all.map { it.ref }.ifEmpty { listOf(ref) }
            SeriesScope.THIS_AND_FOLLOWING ->
                all.filter { from == null || instants(it.time).first >= from }.map { it.ref }.ifEmpty { listOf(ref) }
        }
    }

    override suspend fun updateEvent(ref: OccurrenceRef, scope: SeriesScope, fields: EventFields): ChangeResult {
        updatedEvents += Triple(ref, scope, fields)
        changeResult?.let { return it }
        refuse(fields, ref) { it.rights.canModify }?.let { return it }
        val result = saveSnapshot()
        val targets = affected(ref, scope).toSet()
        occurrenceList.value = occurrenceList.value.map {
            if (it.ref !in targets) it else it.copy(
                calendarId = fields.calendarId,
                title = fields.title,
                location = fields.location,
                // Only the touched occurrence takes the new time, the others keep theirs (simplified).
                time = if (it.ref == ref) fields.time else it.time,
                color = EventColors.displayArgb(fields.color) ?: colorOf(fields.calendarId),
            )
        }
        details.value = details.value.mapValues { (key, detail) ->
            if (key !in targets) detail else detail.copy(
                calendarId = fields.calendarId,
                title = fields.title,
                location = fields.location,
                description = fields.description,
                reminders = fields.reminders,
                time = if (key == ref) fields.time else detail.time,
                color = fields.color,
                visibility = fields.visibility,
                attendees = fields.attendees?.let { peopleOf(it, detail.attendees.firstOrNull { a -> a.isOrganizer }) } ?: detail.attendees,
            )
        }
        markPending()
        return result
    }

    override suspend fun moveEvent(ref: OccurrenceRef, scope: SeriesScope, newTime: EventTime): ChangeResult {
        movedEvents += Triple(ref, scope, newTime)
        changeResult?.let { return it }
        val moved = (newTime as? EventTime.Timed)
        refuse(null, ref) { it.rights.canModify }?.let { return it }
        if (moved != null && moved.end < moved.start) return ChangeResult.Rejected(ChangeRejection.END_BEFORE_START)
        val result = saveSnapshot()
        occurrenceList.value = occurrenceList.value.map { if (it.ref == ref) it.copy(time = newTime) else it }
        details.value = details.value.mapValues { (key, detail) -> if (key == ref) detail.copy(time = newTime) else detail }
        markPending()
        return result
    }

    override suspend fun deleteEvent(ref: OccurrenceRef, scope: SeriesScope): ChangeResult {
        deletedEvents += ref to scope
        changeResult?.let { return it }
        refuse(null, ref) { it.rights.canDelete }?.let { return it }
        val result = saveSnapshot()
        val targets = affected(ref, scope).toSet()
        occurrenceList.value = occurrenceList.value.filterNot { it.ref in targets }
        details.value = details.value.filterKeys { it !in targets }
        markPending()
        return result
    }

    override suspend fun undo(token: UndoToken): ChangeResult {
        undoneTokens += token
        changeResult?.let { return it }
        val snapshot = snapshots.remove(token.id) ?: return ChangeResult.Rejected(ChangeRejection.NOT_FOUND)
        occurrenceList.value = snapshot.occurrences
        details.value = snapshot.details
        markPending()
        return ChangeResult.Saved(null)
    }

    override suspend fun resolveConflict(objectId: ObjectId, choice: ConflictChoice) {
        resolvedConflicts += objectId to choice
        conflictList.value = conflictList.value.filterNot { it.objectId == objectId }
        syncOverview.value = syncOverview.value.copy(conflictCount = conflictList.value.size)
    }

    override suspend fun retryRejected(objectId: ObjectId) {
        retriedObjects += objectId
        val had = rejectedList.value.any { it.detail.ref.objectId == objectId }
        rejectedList.value = rejectedList.value.filterNot { it.detail.ref.objectId == objectId }
        if (had) {
            syncOverview.value = syncOverview.value.copy(rejectedCount = rejectedList.value.size)
            markPending()
        }
    }

    override suspend fun takeServerVersion(objectId: ObjectId) {
        takenServerVersions += objectId
        rejectedList.value = rejectedList.value.filterNot { it.detail.ref.objectId == objectId }
        syncOverview.value = syncOverview.value.copy(rejectedCount = rejectedList.value.size)
    }

    override fun setCalendarHidden(id: CalendarId, hidden: Boolean) {
        calendars.value = calendars.value.map { if (it.id == id) it.copy(hidden = hidden) else it }
    }

    /**
     * When true, colour writes (device colour and server colour) take effect only on [applyDeferredColorWrites]. The real
     * platform writes asynchronously (database, then the calendars flow); this lets a test see the state in between.
     */
    var deferColorWrites: Boolean = false
    private val deferredColorWrites = mutableListOf<() -> Unit>()

    /** Applies the colour writes held back by [deferColorWrites], in order. */
    fun applyDeferredColorWrites() {
        val writes = deferredColorWrites.toList()
        deferredColorWrites.clear()
        writes.forEach { it() }
    }

    private fun colorWrite(write: () -> Unit) {
        if (deferColorWrites) deferredColorWrites += write else write()
    }

    override fun setCalendarNotifyChanges(id: CalendarId, enabled: Boolean) {
        calendars.value = calendars.value.map { if (it.id == id && it.kind == CalendarKind.SHARED) it.copy(notifyChanges = enabled) else it }
    }

    // ---- calendar management (KA-04 to KA-08) ----

    /** What the next calendar actions answer; anything but DONE changes nothing (online only, KA-06). */
    var calendarActionResult: CalendarActionResult = CalendarActionResult.DONE

    /** When set, calendar actions wait for it (to show the busy state in the gallery and in tests). */
    var calendarActionGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** Calendar actions in call order, for example "create:Name", "rename:3:Name", "serverColor:3", "delete:3". */
    val calendarActions = mutableListOf<String>()

    /** Changes not uploaded yet per calendar, for the delete confirmation (KA-05). */
    var pendingChangesByCalendar: Map<CalendarId, Int> = emptyMap()

    private suspend fun calendarAction(name: String, apply: () -> Unit): CalendarActionResult {
        calendarActions += name
        calendarActionGate?.await()
        if (calendarActionResult == CalendarActionResult.DONE) apply()
        return calendarActionResult
    }

    /** An own calendar the user may manage (not read only, like the real services, S2-3 review). */
    private fun ownCalendar(id: CalendarId): CalendarInfo? =
        calendars.value.firstOrNull { it.id == id && it.kind == CalendarKind.OWN && !it.rights.readOnly }

    override suspend fun createCalendar(name: String, color: Int): CalendarActionResult = calendarAction("create:$name") {
        val list = calendars.value
        val argb = color or OPAQUE
        calendars.value = list + CalendarInfo(
            id = CalendarId((list.maxOfOrNull { it.id.value } ?: 0L) + 1),
            displayName = name.trim(), color = argb, serverColor = argb,
            kind = CalendarKind.OWN, shareKind = ShareKind.NONE, ownerName = null,
            rights = CalendarRights(canCreate = true, canModify = true, canDelete = true),
            components = setOf(ComponentType.VEVENT), hidden = false,
            order = (list.maxOfOrNull { it.order } ?: 0) + 1, isServerDefault = false,
        )
    }

    override suspend fun renameCalendar(id: CalendarId, name: String): CalendarActionResult {
        if (ownCalendar(id) == null) return CalendarActionResult.NO_PERMISSION
        return calendarAction("rename:${id.value}:$name") {
            calendars.value = calendars.value.map { if (it.id == id) it.copy(displayName = name.trim()) else it }
        }
    }

    override suspend fun setCalendarServerColor(id: CalendarId, color: Int): CalendarActionResult {
        if (calendars.value.none { it.id == id && it.colorChangeable }) return CalendarActionResult.NO_PERMISSION
        return calendarAction("serverColor:${id.value}") {
            val argb = color or OPAQUE
            colorWrite {
                calendars.value = calendars.value.map { if (it.id == id) it.copy(serverColor = argb, color = argb) else it }
            }
        }
    }

    override suspend fun calendarDeleteInfo(id: CalendarId): CalendarDeleteInfo? =
        calendars.value.firstOrNull { it.id == id }?.let { CalendarDeleteInfo(it.displayName, pendingChangesByCalendar[id] ?: 0) }

    override suspend fun deleteCalendar(id: CalendarId): CalendarActionResult {
        if (ownCalendar(id) == null) return CalendarActionResult.NO_PERMISSION
        return calendarAction("delete:${id.value}") { calendars.value = calendars.value.filterNot { it.id == id } }
    }

    // ---- sharing and subscriptions (FR-01, FR-02, FR-04, FR-05) ----

    /** The shares per own calendar as the fake server holds them. */
    val sharesByCalendar = mutableMapOf<CalendarId, List<de.lulurobb.nckalender.model.CalendarShare>>()

    /** Who the sharee search can find (by name, case-insensitive). */
    var shareeDirectory: List<de.lulurobb.nckalender.model.ShareeCandidate> = emptyList()

    /** Principals the fake server skips silently when sharing (the result is "not applied"). */
    val unknownSharees = mutableSetOf<String>()

    /** Search terms in call order. */
    val shareeSearches = mutableListOf<String>()

    private fun sharesResult(id: CalendarId, notApplied: Boolean = false) =
        de.lulurobb.nckalender.model.SharesResult(calendarActionResult, if (calendarActionResult == CalendarActionResult.DONE) sharesByCalendar[id].orEmpty() else emptyList(), notApplied)

    override suspend fun calendarShares(id: CalendarId): de.lulurobb.nckalender.model.SharesResult {
        if (ownCalendar(id) == null) return de.lulurobb.nckalender.model.SharesResult(CalendarActionResult.NO_PERMISSION)
        calendarActions += "shares:${id.value}"
        calendarActionGate?.await()
        return sharesResult(id)
    }

    override suspend fun searchSharees(id: CalendarId, term: String): de.lulurobb.nckalender.model.ShareeSearchResult {
        shareeSearches += term
        if (calendarActionResult != CalendarActionResult.DONE) return de.lulurobb.nckalender.model.ShareeSearchResult(calendarActionResult)
        val text = term.trim().lowercase()
        if (text.length < de.lulurobb.nckalender.model.ShareeSearchResult.MIN_LENGTH) return de.lulurobb.nckalender.model.ShareeSearchResult(CalendarActionResult.DONE)
        return de.lulurobb.nckalender.model.ShareeSearchResult(CalendarActionResult.DONE, shareeDirectory.filter { text in it.name.lowercase() })
    }

    override suspend fun shareCalendar(id: CalendarId, candidate: de.lulurobb.nckalender.model.ShareeCandidate): de.lulurobb.nckalender.model.SharesResult {
        if (ownCalendar(id) == null) return de.lulurobb.nckalender.model.SharesResult(CalendarActionResult.NO_PERMISSION)
        // Like the service: an existing share is left alone (S2-5 M1).
        if (sharesByCalendar[id].orEmpty().any { de.lulurobb.nckalender.model.SharePrincipals.same(it.principal, candidate.principal) }) return sharesResult(id)
        val skipped = candidate.principal in unknownSharees
        calendarAction("share:${id.value}:${candidate.principal}") {
            if (!skipped) {
                sharesByCalendar[id] = sharesByCalendar[id].orEmpty().filterNot { it.principal == candidate.principal } +
                    de.lulurobb.nckalender.model.CalendarShare(candidate.principal, candidate.name, candidate.type, readWrite = false)
            }
        }
        return sharesResult(id, notApplied = skipped)
    }

    override suspend fun setShareAccess(id: CalendarId, principal: String, readWrite: Boolean): de.lulurobb.nckalender.model.SharesResult {
        if (ownCalendar(id) == null) return de.lulurobb.nckalender.model.SharesResult(CalendarActionResult.NO_PERMISSION)
        calendarAction("access:${id.value}:$principal:$readWrite") {
            sharesByCalendar[id] = sharesByCalendar[id].orEmpty().map { if (it.principal == principal) it.copy(readWrite = readWrite) else it }
        }
        return sharesResult(id)
    }

    override suspend fun removeShare(id: CalendarId, principal: String): de.lulurobb.nckalender.model.SharesResult {
        if (ownCalendar(id) == null) return de.lulurobb.nckalender.model.SharesResult(CalendarActionResult.NO_PERMISSION)
        calendarAction("unshare:${id.value}:$principal") {
            sharesByCalendar[id] = sharesByCalendar[id].orEmpty().filterNot { it.principal == principal }
        }
        return sharesResult(id)
    }

    override suspend fun addSubscription(address: String, name: String, color: Int): CalendarActionResult {
        val source = de.lulurobb.nckalender.model.SubscriptionAddress.normalize(address) ?: return CalendarActionResult.FAILED
        return calendarAction("subscribe:$source:$name") {
            val list = calendars.value
            val argb = color or OPAQUE
            calendars.value = list + CalendarInfo(
                id = CalendarId((list.maxOfOrNull { it.id.value } ?: 0L) + 1),
                displayName = name.trim(), color = argb, serverColor = argb,
                kind = CalendarKind.SUBSCRIPTION, shareKind = ShareKind.NONE, ownerName = null,
                rights = CalendarRights(canCreate = false, canModify = false, canDelete = false),
                components = setOf(ComponentType.VEVENT), hidden = false,
                order = (list.maxOfOrNull { it.order } ?: 0) + 1, isServerDefault = false, subscriptionSource = source,
            )
        }
    }

    override suspend fun removeSubscription(id: CalendarId): CalendarActionResult {
        if (calendars.value.none { it.id == id && it.kind == CalendarKind.SUBSCRIPTION }) return CalendarActionResult.NO_PERMISSION
        return calendarAction("unsubscribe:${id.value}") { calendars.value = calendars.value.filterNot { it.id == id } }
    }

    override suspend fun previewImport(text: String, fileName: String?, calendarId: CalendarId?): ImportPreview {
        importPreviews += Triple(text, fileName, calendarId)
        return importPreview
    }

    override suspend fun retargetImport(sessionId: Long, calendarId: CalendarId): ImportPreview {
        retargetedImports += sessionId to calendarId
        return importPreview
    }

    override suspend fun cancelImport(sessionId: Long) {
        cancelledImports += sessionId
    }

    override suspend fun insertPrefill(extras: Map<String, Any?>): EventFields? {
        insertPrefillRequests += extras
        return insertPrefillResult
    }

    override suspend fun commitImport(sessionId: Long, calendarId: CalendarId): ImportResult {
        committedImports += sessionId to calendarId
        return importResult
    }

    // ---- Sync ----

    override fun requestSync(trigger: SyncTrigger) {
        syncRequests += trigger
        val overview = syncOverview.value
        if (overview.offline || overview.authInvalid) return
        val now = time.now()
        lastSyncReport.value = SyncReport(
            id = nextReportId++,
            trigger = trigger,
            finishedAt = now,
            outcome = SyncOutcome.SUCCESS,
            problem = null,
            uploaded = overview.pendingCount,
            downloaded = 0,
            newConflicts = 0,
            newRejected = 0,
        )
        syncOverview.value = overview.copy(
            running = false,
            pendingCount = 0,
            oldestPendingAt = null,
            lastUploadFailed = false,
            lastSuccessAt = now,
        )
    }

    override fun markNoticeShown(id: Long) {
        notices.value = notices.value.map { if (it.id == id) it.copy(snackbarShown = true) else it }
    }

    override fun acknowledgeNotice(id: Long) {
        notices.value = notices.value.map { if (it.id == id) it.copy(acknowledged = true) else it }
    }

    // ---- Setup and account ----

    private fun currentRelogin(): Boolean {
        when (val view = setup.value) {
            is SetupView.EnterServer -> reloginFlow = view.relogin
            is SetupView.WaitingForBrowser -> reloginFlow = view.relogin
            else -> Unit
        }
        return reloginFlow
    }

    override fun submitServer(address: String) {
        submittedServers += address
        deviceEntryMayRemain.value = false
        val relogin = currentRelogin()
        val trimmed = address.trim()
        if (trimmed.isNotEmpty()) shownBase = trimmed
        val error = when {
            trimmed.isEmpty() -> SetupError.EMPTY_ADDRESS
            trimmed.startsWith("http://", ignoreCase = true) -> SetupError.HTTPS_REQUIRED
            else -> null
        }
        setup.value = if (error != null) {
            SetupView.EnterServer(prefill = trimmed, error = error, relogin = relogin)
        } else {
            SetupView.WaitingForBrowser(
                loginUrl = DEMO_LOGIN_URL,
                expiresAt = time.now().plus(Duration.ofMinutes(LOGIN_MINUTES)),
                relogin = relogin,
            )
        }
        if (error == null) browserEvents.trySend(DEMO_LOGIN_URL)
    }

    /**
     * Like `SetupFlow.doCancel`: the entry is prefilled with the base address of the login that was cancelled (the last
     * submitted one), else with the address of the account, else with the address shown last.
     */
    override fun cancelLogin() {
        cancelLoginCalls++
        deviceEntryMayRemain.value = false
        val relogin = currentRelogin()
        val pending = setup.value.let { it == SetupView.CheckingServer || it is SetupView.WaitingForBrowser || it == SetupView.Discovering }
        val prefill = (if (pending) shownBase.takeIf { it.isNotEmpty() } else null) ?: account.value?.server ?: shownBase
        shownBase = prefill
        setup.value = SetupView.EnterServer(prefill = prefill, error = null, relogin = relogin)
    }

    override fun onSetupForeground() {
        setupForegroundCalls++
        setupVisible = true
    }

    override fun onSetupBackground() {
        setupBackgroundCalls++
        setupVisible = false
    }

    /** Test helper: the platform asks the UI to open [url] in the browser, as after a started login. */
    fun emitOpenBrowser(url: String) {
        browserEvents.trySend(url)
    }

    override fun startRelogin() {
        reloginCalls++
        val current = account.value ?: return
        reloginFlow = true
        setup.value = SetupView.EnterServer(prefill = current.server, error = null, relogin = true)
    }

    /** Test helper: the login of the running flow succeeded, [view] is the account (state ACTIVE for a re-login). */
    fun completeLogin(view: AccountView) {
        reloginFlow = false
        account.value = view
        setup.value = SetupView.Done
        if (view.state == AccountState.ACTIVE) {
            syncOverview.value = syncOverview.value.copy(authInvalid = false)
        }
    }

    /**
     * Test helper: the running flow failed with [error] and shows the server entry again, with the stored address (a
     * re-login) or the last submitted one. [deviceEntryMayRemain] is what the real flow reports for a lost answer.
     */
    fun failLogin(error: SetupError, deviceEntryMayRemain: Boolean = false) {
        val relogin = currentRelogin()
        this.deviceEntryMayRemain.value = deviceEntryMayRemain
        val address = account.value?.server ?: submittedServers.lastOrNull().orEmpty()
        setup.value = SetupView.EnterServer(prefill = address, error = error, relogin = relogin)
    }

    override suspend fun pendingChangesForLogout(): Int = pendingForLogout

    private suspend fun accountCallPause() {
        if (accountCallDelayMillis > 0) kotlinx.coroutines.delay(accountCallDelayMillis)
    }

    override suspend fun switchAccount(key: Int): AccountActionResult {
        switchRequests += key
        accountCallPause()
        return if (accounts.value.firstOrNull { it.key == key }?.active == true) AccountActionResult.DONE else switchResult
    }

    override suspend fun addAccount(): AccountActionResult {
        addRequests++
        accountCallPause()
        return addResult
    }

    override suspend fun cancelAddAccount(): AccountActionResult {
        cancelAddRequests++
        accountCallPause()
        return cancelAddResult
    }

    override suspend fun pendingChangesForLogout(key: Int): Int = pendingByAccount[key] ?: 0

    override suspend fun logoutAccount(key: Int): AccountActionResult {
        accountLogoutRequests += key
        accountCallPause()
        logoutAccountResult?.let { return it }
        val item = accounts.value.firstOrNull { it.key == key } ?: return AccountActionResult.FAILED
        if (item.active) {
            logout()
            accounts.value = accounts.value.filter { it.key != key }
            return AccountActionResult.RESTARTING
        }
        accounts.value = accounts.value.filter { it.key != key }
        return AccountActionResult.DONE
    }

    override suspend fun logout() {
        logoutCalls++
        reloginFlow = false
        shownBase = ""
        deviceEntryMayRemain.value = false
        account.value = null
        setup.value = SetupView.EnterServer(prefill = "", error = null, relogin = false)
        calendars.value = emptyList()
        occurrenceList.value = emptyList()
        details.value = emptyMap()
        conflictList.value = emptyList()
        rejectedList.value = emptyList()
        notices.value = emptyList()
        lastSyncReport.value = null
        syncOverview.value = IDLE_OVERVIEW
        snapshots.clear()
    }

    override fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settings.value = transform(settings.value)
    }

    override fun refreshPermissions() {
        permissionRefreshes++
    }

    override fun onAppResumed() {
        appResumes++
    }

    override fun onAppStarted() {
        appStarts++
    }

    override fun onAppStopped() {
        appStops++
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
        private const val LOGIN_MINUTES = 20L

        /** Alpha of an opaque ARGB colour. */
        private const val OPAQUE = 0xFF000000.toInt()

        /** The login address of the fake flow, also sent through [openBrowser]. */
        const val DEMO_LOGIN_URL = "https://nextcloud.example.org/index.php/login/v2/flow/demo"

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
