package de.lulurobb.nckalender.core.place

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the request rate of the public Nominatim service (TE-03, usage policy: at most one request per second for the whole
 * app): requests run one at a time and each starts at least [minGapMillis] after the start of the one before. The default
 * 1100 ms leaves a margin to the second.
 *
 * Waiting requests queue in order. A request that is cancelled while it waits leaves the queue and frees the lock; the gap
 * is counted from the last request that really started.
 *
 * @param clock monotonic time in milliseconds (`SystemClock.elapsedRealtime` in the app, virtual time in tests).
 */
class RequestSpacer(
    private val minGapMillis: Long = DEFAULT_GAP_MILLIS,
    private val clock: () -> Long,
) {
    private val lock = Mutex()
    private var lastStart: Long? = null

    /** Waits for the gap, then runs [block] alone. The gap is also kept after a [block] that failed. */
    suspend fun <T> run(block: suspend () -> T): T = lock.withLock {
        lastStart?.let { last ->
            // A clock that went backwards must not make the wait longer than the gap.
            val wait = (last + minGapMillis - clock()).coerceAtMost(minGapMillis)
            if (wait > 0) delay(wait)
        }
        lastStart = clock()
        block()
    }

    companion object {
        const val DEFAULT_GAP_MILLIS = 1_100L
    }
}
