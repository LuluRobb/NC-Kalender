package de.lulurobb.nckalender.ui.settings

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.sync.SyncReport
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/** The kind of error the "Fehler" row names (SY-10, 7.10): one at a time, the most important first. */
sealed interface SyncIssue {
    data object None : SyncIssue

    /** The login was rejected (KO-04). */
    data object AuthRejected : SyncIssue

    /** A run-level failure class of the last run (SY-07). */
    data class Problem(val problem: SyncProblem) : SyncIssue

    /** The server is not reachable. */
    data object Offline : SyncIssue

    /** The last upload failed, the changes still wait. */
    data object UploadFailed : SyncIssue
}

/** The last run in short (7.10 "report"): how it ended and what it moved. */
data class RunSummary(val outcome: SyncOutcome, val uploaded: Int, val downloaded: Int)

/**
 * One rejected event of the list (7.7): the server did not take the upload, the local version stays. [date] and [time]
 * are local to the device; [time] is null for an all-day event. [busy] is true while an action on it runs.
 */
data class RejectedRow(
    val objectId: ObjectId,
    val title: String,
    val date: LocalDate,
    val time: LocalTime?,
    val calendarName: String?,
    val busy: Boolean,
)

/** What the sync details page shows (SY-06, SY-10, 7.10). */
data class SyncDetailsState(
    /** The last successful sync, null = never. */
    val lastSync: DayTime?,
    val pendingCount: Int,
    val conflictCount: Int,
    val issue: SyncIssue,
    val lastRun: RunSummary?,
    val interval: SyncInterval,
    /** A run is going on: "Jetzt synchronisieren" is disabled. */
    val running: Boolean,
    /** The notes that are not acknowledged yet, newest first (SY-07, stay until "OK"). */
    val notices: List<Notice>,
    val rejected: List<RejectedRow>,
)

/**
 * State holder of the sync details (Einstellungen > Synchronisation, SY-05, SY-06, SY-10, 7.10, 7.7): the figures of
 * the [SyncOverview], the error kind, the last run, the interval chips, the notes until they are acknowledged and the
 * rejected events with their two actions "Erneut versuchen" ([retry]) and "Server-Fassung übernehmen"
 * ([takeServerVersion]). An action on a rejected event marks its row busy until the platform has removed it, so a
 * double tap acts once.
 */
class SyncDetailsModel(
    private val platform: AppPlatform,
    private val scope: CoroutineScope,
    private val time: TimeSource = TimeSource(),
) {
    private val busy = MutableStateFlow<Set<ObjectId>>(emptySet())

    val state: StateFlow<SyncDetailsState> = combine(
        combine(platform.syncOverview, platform.lastSyncReport, platform.notices) { overview, report, notices ->
            Triple(overview, report, notices)
        },
        combine(
            platform.rejectedEvents().catch { emit(emptyList()) },
            platform.calendars,
            platform.settings,
            busy,
        ) { rejected, calendars, settings, busyIds ->
            val names: Map<CalendarId, String> = calendars.associate { it.id to it.displayName }
            rejected.map { rejectedRow(it, names, busyIds) } to settings.syncInterval
        },
    ) { (overview, report, notices), (rejected, interval) ->
        build(overview, report, notices, rejected, interval)
    }.stateIn(
        scope,
        SharingStarted.Eagerly,
        build(
            platform.syncOverview.value,
            platform.lastSyncReport.value,
            platform.notices.value,
            emptyList(),
            platform.settings.value.syncInterval,
        ),
    )

    private fun build(
        overview: SyncOverview,
        report: SyncReport?,
        notices: List<Notice>,
        rejected: List<RejectedRow>,
        interval: SyncInterval,
    ) = SyncDetailsState(
        lastSync = overview.lastSuccessAt?.let { dayTimeOf(it, time) },
        pendingCount = overview.pendingCount,
        conflictCount = overview.conflictCount,
        issue = syncIssue(overview),
        lastRun = report?.let { RunSummary(it.outcome, it.uploaded, it.downloaded) },
        interval = interval,
        running = overview.running,
        notices = notices.filter { !it.acknowledged }.sortedByDescending { it.createdAt },
        rejected = rejected,
    )

    private fun rejectedRow(detail: EventDetail, names: Map<CalendarId, String>, busyIds: Set<ObjectId>): RejectedRow {
        val (date, clock) = when (val t = detail.time) {
            is EventTime.Timed -> time.local(t.start).let { it.toLocalDate() to it.toLocalTime() }
            is EventTime.AllDay -> t.start to null
        }
        return RejectedRow(
            objectId = detail.ref.objectId,
            title = detail.title,
            date = date,
            time = clock,
            calendarName = names[detail.calendarId],
            busy = detail.ref.objectId in busyIds,
        )
    }

    /** SY-06. */
    fun setInterval(interval: SyncInterval) = platform.updateSettings { it.copy(syncInterval = interval) }

    /** "Jetzt synchronisieren" (SY-05); nothing happens while a run is going on. */
    fun syncNow() {
        if (state.value.running) return
        platform.requestSync(SyncTrigger.MANUAL)
    }

    /** "OK" on a note: it leaves the list (7.10). */
    fun acknowledge(noticeId: Long) = platform.acknowledgeNotice(noticeId)

    /** "Erneut versuchen" on a rejected event: queue its local version again (7.7). */
    fun retry(objectId: ObjectId) = act(objectId) { platform.retryRejected(objectId) }

    /** "Server-Fassung übernehmen": drop the local version and take the server's (7.7). */
    fun takeServerVersion(objectId: ObjectId) = act(objectId) { platform.takeServerVersion(objectId) }

    private fun act(objectId: ObjectId, action: suspend () -> Unit) {
        var started = false
        busy.update {
            started = objectId !in it
            if (started) it + objectId else it
        }
        if (!started) return
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The platform keeps the object in the list when it failed; the row is free again below.
            } finally {
                busy.update { it - objectId }
            }
        }
    }
}

/** The error the "Fehler" row names: rejected login, then a run-level problem, then offline, then a failed upload. */
fun syncIssue(overview: SyncOverview): SyncIssue {
    val problem = overview.problem
    return when {
        overview.authInvalid -> SyncIssue.AuthRejected
        problem != null -> SyncIssue.Problem(problem)
        overview.offline -> SyncIssue.Offline
        overview.lastUploadFailed -> SyncIssue.UploadFailed
        else -> SyncIssue.None
    }
}
