@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package de.lulurobb.nckalender.platform.alarm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AlarmDeliveryTest {

    @Test
    fun `m4 a delivery that finishes in the budget is reported as finished`() = runTest {
        val job = CompletableDeferred<Unit>().also { it.complete(Unit) }

        assertTrue(AlarmDelivery.finishedInBudget(job, 8_000))
    }

    @Test
    fun `m4 a stuck delivery ends the wait after the budget and keeps running`() = runTest {
        val job = CompletableDeferred<Unit>()

        assertFalse(AlarmDelivery.finishedInBudget(job, 8_000))
        assertEquals(8_000L, testScheduler.currentTime)
        assertFalse(job.isCancelled)
        assertFalse(job.isCompleted)
    }

    @Test
    fun `m4 a failed delivery is not finished, so the work is handed over`() = runTest {
        val job = CompletableDeferred<Unit>().also { it.completeExceptionally(IllegalStateException("x")) }

        assertFalse(AlarmDelivery.finishedInBudget(job, 8_000))
    }
}
