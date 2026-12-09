package de.lulurobb.nckalender.platform.startup

import java.time.Duration
import java.time.Instant

/** The rule of spec 7.9 for the sync when the app comes to the foreground. */
internal object ForegroundSync {
    /** A run is requested when the last attempt is at least this old. */
    val MIN_AGE: Duration = Duration.ofMinutes(5)

    /**
     * True when a sync with `APP_START` is due: changes are waiting ([pendingCount] above 0), no attempt is known, the last
     * attempt is [MIN_AGE] old or older, or it lies in the future (the clock was set back).
     */
    fun shouldRequest(now: Instant, lastAttempt: Instant?, pendingCount: Int): Boolean =
        pendingCount > 0 || lastAttempt == null || lastAttempt.isAfter(now) || Duration.between(lastAttempt, now) >= MIN_AGE
}
