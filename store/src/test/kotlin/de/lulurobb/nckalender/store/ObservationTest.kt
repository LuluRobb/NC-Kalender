package de.lulurobb.nckalender.store

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** 5.4: the UI observes selectInRange as a flow, so writes must reach the observers (SY-03). */
class ObservationTest {

    @Test
    fun `a write to occurrence or hidden state re-emits selectInRange`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, summary = "Watched")
        val flow = t.db.occurrenceQueries.selectInRange(from = 0, to = 10 * HOUR).asFlow().mapToList(Dispatchers.Unconfined)

        val emissions = runBlocking {
            val collected = async(Dispatchers.Unconfined) { flow.take(3).toList() }
            t.db.addOccurrence(obj, cal, 1 * HOUR, 2 * HOUR)
            t.db.calendarQueries.updateCalendarHidden(hidden = true, id = cal)
            collected.await()
        }
        assertEquals(listOf(0, 1, 0), emissions.map { it.size })
    }

    @Test
    fun `the pending count flow follows the queue`() = withDb { t ->
        val cal = t.db.addCalendar()
        val obj = t.db.addObject(cal, state = "PENDING")
        val first = runBlocking {
            t.db.pendingOpQueries.pendingCount().asFlow().mapToList(Dispatchers.Unconfined).first()
        }
        assertEquals(listOf(0L), first)
        t.db.pendingOpQueries.insertOp(obj, "PUT", 1)
        val second = runBlocking {
            t.db.pendingOpQueries.pendingCount().asFlow().mapToList(Dispatchers.Unconfined).first()
        }
        assertEquals(listOf(1L), second)
    }
}
