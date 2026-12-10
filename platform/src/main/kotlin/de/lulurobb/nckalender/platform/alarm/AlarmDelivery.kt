package de.lulurobb.nckalender.platform.alarm

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull

/** The budget rule of the alarm receiver (8.4). */
internal object AlarmDelivery {
    /**
     * Waits for [delivery], the job that delivers the reminders, for at most [budgetMillis]. True only if it finished
     * successfully within the budget. The job itself is not cancelled when the budget ends: it may still finish, and the
     * caller hands the same work to WorkManager. A failed job is false, too.
     */
    suspend fun finishedInBudget(delivery: Deferred<Unit>, budgetMillis: Long): Boolean =
        withTimeoutOrNull(budgetMillis) {
            try {
                delivery.await()
                true
            } catch (_: Exception) {
                false
            }
        } ?: false
}
