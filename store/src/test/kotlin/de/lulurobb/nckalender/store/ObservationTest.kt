package de.lulurobb.nckalender.store

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOne
import kotlinx.coroutines.flow.Flow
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

    private fun <T> collectWhile(flow: Flow<T>, count: Int, writes: () -> Unit): List<T> = runBlocking {
        val collected = async(Dispatchers.Unconfined) { flow.take(count).toList() }
        writes()
        collected.await()
    }

    @Test
    fun `the conflict count follows deleteObject and deleteCalendar on one collected flow`() = withDb { t ->
        val a = t.db.addCalendar(href = "/cal/a/")
        val b = t.db.addCalendar(href = "/cal/b/")
        val conflictObjects = listOf(
            t.db.addObject(a, href = "/cal/a/1.ics", uid = "a1", state = "CONFLICT"),
            t.db.addObject(b, href = "/cal/b/1.ics", uid = "b1", state = "CONFLICT"),
            t.db.addObject(b, href = "/cal/b/2.ics", uid = "b2", state = "CONFLICT"),
        )
        for (id in conflictObjects) {
            t.db.conflictQueries.upsertConflict(id, "MODIFIED_ON_SERVER", "PUT", "S", null, "\"s\"", detectedAt = 1)
        }
        val flow = t.db.conflictQueries.conflictCount().asFlow().mapToOne(Dispatchers.Unconfined)
        val counts = collectWhile(flow, 3) {
            t.db.calendarObjectQueries.deleteObject(conflictObjects[0])
            t.db.calendarQueries.deleteCalendar(b)
        }
        assertEquals(listOf(3L, 2L, 0L), counts)
    }

    @Test
    fun `queue and per-object flows follow deleteObject and deleteCalendar`() = withDb { t ->
        val a = t.db.addCalendar(href = "/cal/a/")
        val b = t.db.addCalendar(href = "/cal/b/")
        val x = t.db.addObject(a, href = "/cal/a/x.ics", uid = "x", state = "PENDING")
        val y = t.db.addObject(b, href = "/cal/b/y.ics", uid = "y", state = "PENDING")
        t.db.pendingOpQueries.replaceOp(x, "PUT", 1)
        t.db.pendingOpQueries.replaceOp(y, "PUT", 2)
        t.db.addOccurrence(x, a, 1, 2)
        t.db.addOccurrence(y, b, 1, 2)

        val pending = t.db.pendingOpQueries.pendingCount().asFlow().mapToOne(Dispatchers.Unconfined)
        assertEquals(listOf(2L, 1L, 0L), collectWhile(pending, 3) {
            t.db.calendarObjectQueries.deleteObject(x)
            t.db.calendarQueries.deleteCalendar(b)
        })

        val c = t.db.addCalendar(href = "/cal/c/")
        val z = t.db.addObject(c, href = "/cal/c/z.ics", uid = "z", state = "PENDING")
        t.db.addOccurrence(z, c, 1, 2)
        t.db.pendingOpQueries.replaceOp(z, "PUT", 3)
        val occurrences = t.db.occurrenceQueries.selectOccurrencesOfObject(z).asFlow().mapToList(Dispatchers.Unconfined)
        assertEquals(listOf(1, 0), collectWhile(occurrences, 2) { t.db.calendarObjectQueries.deleteObject(z) }.map { it.size })

        val d = t.db.addCalendar(href = "/cal/d/")
        val w = t.db.addObject(d, href = "/cal/d/w.ics", uid = "w", state = "PENDING")
        t.db.pendingOpQueries.replaceOp(w, "PUT", 4)
        val ops = t.db.pendingOpQueries.selectOpOfObject(w).asFlow().mapToList(Dispatchers.Unconfined)
        assertEquals(listOf(1, 0), collectWhile(ops, 2) { t.db.calendarQueries.deleteCalendar(d) }.map { it.size })
    }
}
