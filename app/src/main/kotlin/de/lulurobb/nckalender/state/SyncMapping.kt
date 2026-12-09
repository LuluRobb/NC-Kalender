package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.model.sync.SyncOverview
import java.time.Duration
import java.time.Instant

/**
 * The sync hint of the main view (SY-09, 7.10): only one at a time, only what matters now. Everything normal gives
 * no hint.
 */
sealed interface SyncHint {
    /** The login was rejected (KO-04): warning, a tap starts the re-login. */
    data object AuthRejected : SyncHint

    /** A conflict waits (SY-08): warning, a tap opens the conflict dialog. */
    data object Conflict : SyncHint

    /** The device is offline; [pendingCount] changes wait for the upload (0 = none). */
    data class Offline(val pendingCount: Int) : SyncHint

    /** Changes wait for the upload although the device is online. */
    data class Waiting(val pendingCount: Int) : SyncHint

    /** Warning colour (needs the user's action) or neutral. */
    val isWarning: Boolean get() = this is AuthRejected || this is Conflict
}

/** How long changes may wait before "n Änderungen warten" shows (14.1 Nr. 16): no flicker at every save. */
val PENDING_HINT_DELAY: Duration = Duration.ofSeconds(60)

/**
 * The hint for [overview] at [now] (7.10), ranked:
 * 1. login rejected 2. conflict 3. offline (with the number of waiting changes) 4. waiting changes, only when the
 * oldest has waited longer than 60 s or the last upload failed 5. nothing.
 * Rejected objects are no hint (no action possible in the main view, they are shown as a note and in the sync
 * details).
 */
fun syncHint(overview: SyncOverview, now: Instant): SyncHint? = when {
    overview.authInvalid -> SyncHint.AuthRejected
    overview.conflictCount > 0 -> SyncHint.Conflict
    overview.offline -> SyncHint.Offline(overview.pendingCount)
    overview.pendingCount > 0 && waitsLong(overview, now) -> SyncHint.Waiting(overview.pendingCount)
    else -> null
}

private fun waitsLong(overview: SyncOverview, now: Instant): Boolean {
    if (overview.lastUploadFailed) return true
    val oldest = overview.oldestPendingAt ?: return false
    return Duration.between(oldest, now) > PENDING_HINT_DELAY
}
