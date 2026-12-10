package de.lulurobb.nckalender.wiring

import de.lulurobb.nckalender.model.sync.SyncOverview
import de.lulurobb.nckalender.state.PENDING_HINT_DELAY
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.state.syncHint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import java.time.Duration
import java.time.Instant

/**
 * How long until the hint of [overview] can change by the clock alone (the 60 s rule of 14.1 Nr. 16, SY-09): the time
 * until the oldest waiting change has waited longer than [PENDING_HINT_DELAY]. Null when only a new overview can change
 * it (nothing waits, the hint shows already, or a hint of a higher rank covers it).
 */
fun syncHintChangeAfter(overview: SyncOverview, now: Instant): Duration? {
    if (overview.authInvalid || overview.conflictCount > 0 || overview.offline) return null
    if (overview.pendingCount <= 0 || overview.lastUploadFailed) return null
    val oldest = overview.oldestPendingAt ?: return null
    val due = oldest.plus(PENDING_HINT_DELAY)
    if (now.isAfter(due)) return null
    // One millisecond after the limit: the rule asks for "longer than 60 s".
    return Duration.between(now, due).plusMillis(1)
}

/**
 * The sync hint of the main view with its own clock (AP-22a): a new [overview] gives the hint at once, and a waiting
 * change that crosses the 60 s limit shows "n Änderungen warten" at that moment, not only with the next overview.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun syncHints(overview: Flow<SyncOverview>, time: TimeSource): Flow<SyncHint?> =
    overview.transformLatest { current ->
        emit(syncHint(current, time.now()))
        var wait = syncHintChangeAfter(current, time.now())
        while (wait != null) {
            delay(wait.toMillis().coerceAtLeast(1))
            emit(syncHint(current, time.now()))
            wait = syncHintChangeAfter(current, time.now())
        }
    }.distinctUntilChanged()
