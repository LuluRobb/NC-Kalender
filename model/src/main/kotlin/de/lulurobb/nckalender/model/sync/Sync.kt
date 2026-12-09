package de.lulurobb.nckalender.model.sync

import java.time.Instant

/** What started a sync run (SY-05). */
enum class SyncTrigger { APP_START, LOCAL_CHANGE, PERIODIC, MANUAL, NETWORK, SETUP }

/** Run-level failure classes (SY-07, KO-04). Exception texts are never shown or stored (SE-02). */
enum class SyncProblem {
    AUTH_INVALID,
    CERTIFICATE,
    FORBIDDEN,
    CALENDAR_GONE,
    SERVER_ERROR,
    THROTTLED,
    STORAGE_FULL,
    PROTOCOL,
}

/** Overall result of one run. */
enum class SyncOutcome { SUCCESS, PARTIAL, OFFLINE, AUTH_INVALID, FAILED, NO_ACCOUNT }

/** What the UI observes about the sync (SY-09, SY-10). */
data class SyncOverview(
    val running: Boolean,
    val offline: Boolean,
    val pendingCount: Int,
    val conflictCount: Int,
    /** Objects in state REJECTED. */
    val rejectedCount: Int,
    val authInvalid: Boolean,
    val problem: SyncProblem?,
    val lastSuccessAt: Instant?,
    val oldestPendingAt: Instant?,
    val lastUploadFailed: Boolean,
)

/** Result of one run. [id] grows by one per run, so observers can tell runs apart. */
data class SyncReport(
    val id: Long,
    val trigger: SyncTrigger,
    val finishedAt: Instant,
    val outcome: SyncOutcome,
    val problem: SyncProblem?,
    val uploaded: Int,
    val downloaded: Int,
    val newConflicts: Int,
    val newRejected: Int,
)

/**
 * Kinds of one-time messages (SY-07). A remote wipe is not a notice (the database is gone),
 * see AppSettings.wipeNoticePending.
 */
enum class NoticeKind { CALENDAR_GONE, WRITE_REVOKED, OBJECT_REJECTED }

data class Notice(
    val id: Long,
    val kind: NoticeKind,
    val calendarName: String?,
    /** For OBJECT_REJECTED. */
    val eventTitle: String?,
    /** Dropped or rejected changes. */
    val count: Int,
    val createdAt: Instant,
    val snackbarShown: Boolean,
    /** Listed in the sync details until acknowledged. */
    val acknowledged: Boolean,
)
