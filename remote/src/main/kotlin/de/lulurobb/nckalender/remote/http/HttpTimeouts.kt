package de.lulurobb.nckalender.remote.http

import java.time.Duration

/**
 * Time limits of a client profile (architektur 7.12). A zero [call] means no limit for the whole call.
 */
data class HttpTimeouts(
    val connect: Duration,
    val read: Duration,
    val write: Duration,
    val call: Duration,
) {
    companion object {
        /** Setup and manual actions: connect 8 s, read 30 s, whole call 60 s. */
        val INTERACTIVE = HttpTimeouts(
            connect = Duration.ofSeconds(8),
            read = Duration.ofSeconds(30),
            write = Duration.ofSeconds(30),
            call = Duration.ofSeconds(60),
        )

        /** Background sync: connect 8 s, read 60 s (large answers of the first sync), no limit for the whole call. */
        val BACKGROUND = HttpTimeouts(
            connect = Duration.ofSeconds(8),
            read = Duration.ofSeconds(60),
            write = Duration.ofSeconds(60),
            call = Duration.ZERO,
        )

        /**
         * Background read of the theming color (DA-01): connect 8 s, 30 s without data aborts, whole call 60 s. A server that
         * stalls or trickles must not hold the refresh (and the lock of the service) open for good.
         */
        val THEMING = HttpTimeouts(
            connect = Duration.ofSeconds(8),
            read = Duration.ofSeconds(30),
            write = Duration.ofSeconds(30),
            call = Duration.ofSeconds(60),
        )

        /** Release download: connect 8 s, 30 s without data aborts, no limit for the whole call (the file is large, UP-02). */
        val DOWNLOAD = HttpTimeouts(
            connect = Duration.ofSeconds(8),
            read = Duration.ofSeconds(30),
            write = Duration.ofSeconds(30),
            call = Duration.ZERO,
        )

        /** Revoking the app password on logout (KO-06, architektur 7.11): 5 s for everything, the result does not matter. */
        val LOGOUT = HttpTimeouts(
            connect = Duration.ofSeconds(5),
            read = Duration.ofSeconds(5),
            write = Duration.ofSeconds(5),
            call = Duration.ofSeconds(5),
        )
    }
}
