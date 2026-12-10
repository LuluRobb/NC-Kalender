package de.lulurobb.nckalender.remote.login

import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

/** End of [awaitApproval]. */
sealed interface LoginOutcome {
    data class Approved(val credentials: LoginCredentials) : LoginOutcome

    /** [LoginFlow.LIFETIME] has passed since the start. The flow has to restart (SetupError.EXPIRED). */
    data object Expired : LoginOutcome

    /** A failure that polling again will not fix (certificate, 401, 403, protocol problem, lost answer, ...). */
    data class Failed(val failure: RemoteFailure) : LoginOutcome
}

/** Longest pause after a 429 (also the cap for a huge Retry-After). */
private val MAX_THROTTLE_PAUSE: Duration = Duration.ofSeconds(60)

/** Longest pause of the backoff after network trouble or a server error. */
private val MAX_BACKOFF: Duration = Duration.ofSeconds(15)

/**
 * Polls until the user has agreed, the flow has expired or a fatal failure occurs (architektur 7.2 step 6).
 *
 * - 404 (pending) goes on after [interval] and resets the backoff.
 * - [RemoteFailure.Throttled] pauses `max(interval, Retry-After)`, at most 60 s.
 * - [RemoteFailure.Unreachable] and [RemoteFailure.ServerError] back off: the pause doubles from [interval] up to 15 s
 *   and returns to [interval] after a normal answer. A network hiccup must not end the flow.
 * - The first approval ends the loop at once and is returned; nothing is polled afterwards (the server delivers it only once).
 * - Everything else is terminal, among it `Protocol(ANSWER_LOST)`: the one-time answer is gone and the app tells the user
 *   to start again and to remove the orphaned device entry in the Nextcloud security settings.
 *
 * Expiry: the flow ends [LoginFlow.LIFETIME] after [startedAt]. The wall clock [now] is read once, when the loop starts
 * (for a flow resumed from a stored start time); the rest is measured on [ticker], a monotonic source in nanoseconds
 * (`System.nanoTime` by default), so a changed wall clock cannot end or extend the flow while it runs. A start time in
 * the future counts as "just started".
 *
 * The caller stops the loop by cancelling the coroutine (app not visible) and restarts it with the stored token and
 * start time, e.g. on return to the foreground. [now], [ticker] and [pause] are replaceable so that tests need no real time.
 * On Android pass a [ticker] that keeps counting while the device sleeps (`SystemClock.elapsedRealtimeNanos`);
 * `System.nanoTime` may stand still in deep sleep.
 */
suspend fun LoginFlowApi.awaitApproval(
    baseUrl: String,
    pollToken: String,
    startedAt: Instant,
    interval: Duration = LoginFlow.POLL_INTERVAL,
    now: () -> Instant = Instant::now,
    ticker: () -> Long = System::nanoTime,
    pause: suspend (Duration) -> Unit = { delay(it.toMillis()) },
): LoginOutcome {
    val elapsedAtStart = Duration.between(startedAt, now()).coerceAtLeast(Duration.ZERO)
    val originTick = ticker()
    fun expired(): Boolean = elapsedAtStart.plusNanos(ticker() - originTick) >= LoginFlow.LIFETIME

    var backoff = interval
    while (true) {
        if (expired()) return LoginOutcome.Expired
        val wait = when (val result = poll(baseUrl, pollToken)) {
            is DavResult.Ok -> when (val answer = result.value) {
                is LoginPollResult.Approved -> return LoginOutcome.Approved(answer.credentials)
                LoginPollResult.Pending -> {
                    backoff = interval
                    interval
                }
            }
            is DavResult.Failed -> when (val failure = result.failure) {
                is RemoteFailure.Throttled -> {
                    val asked = failure.retryAfterSeconds?.let { Duration.ofSeconds(it) } ?: Duration.ZERO
                    maxOf(interval, asked).coerceAtMost(MAX_THROTTLE_PAUSE)
                }
                is RemoteFailure.Unreachable, is RemoteFailure.ServerError -> {
                    val current = backoff
                    backoff = backoff.multipliedBy(2).coerceAtMost(MAX_BACKOFF)
                    current
                }
                else -> return LoginOutcome.Failed(failure)
            }
        }
        pause(wait)
    }
}
