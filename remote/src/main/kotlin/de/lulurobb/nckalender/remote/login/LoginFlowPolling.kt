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

    /** A failure that polling again will not fix (certificate, 401, 403, protocol problem, ...). */
    data class Failed(val failure: RemoteFailure) : LoginOutcome
}

/**
 * Polls until the user has agreed, the flow has expired or a fatal failure occurs (architektur 7.2 step 6).
 *
 * - 404 (pending) and transient failures ([RemoteFailure.Unreachable], [RemoteFailure.Throttled], [RemoteFailure.ServerError])
 *   go on, because a network hiccup must not end the flow.
 * - The first approval ends the loop at once and is returned; nothing is polled afterwards (the server delivers it only once).
 * - The flow ends [LoginFlow.LIFETIME] after [startedAt].
 *
 * The caller stops the loop by cancelling the coroutine (app not visible); it restarts it with the stored token and
 * start time, e.g. on return to the foreground. [now] and [pause] are replaceable so that tests need no real time.
 */
suspend fun LoginFlowApi.awaitApproval(
    baseUrl: String,
    pollToken: String,
    startedAt: Instant,
    interval: Duration = LoginFlow.POLL_INTERVAL,
    now: () -> Instant = Instant::now,
    pause: suspend (Duration) -> Unit = { delay(it.toMillis()) },
): LoginOutcome {
    val deadline = startedAt.plus(LoginFlow.LIFETIME)
    while (true) {
        if (!now().isBefore(deadline)) return LoginOutcome.Expired
        when (val result = poll(baseUrl, pollToken)) {
            is DavResult.Ok -> when (val poll = result.value) {
                is LoginPollResult.Approved -> return LoginOutcome.Approved(poll.credentials)
                LoginPollResult.Pending -> Unit
            }
            is DavResult.Failed -> if (!result.failure.isTransient()) return LoginOutcome.Failed(result.failure)
        }
        pause(interval)
    }
}

private fun RemoteFailure.isTransient(): Boolean =
    this is RemoteFailure.Unreachable || this is RemoteFailure.Throttled || this is RemoteFailure.ServerError
