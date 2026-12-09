package de.lulurobb.nckalender.core.calendar

import de.lulurobb.nckalender.core.sync.DavClientFactory
import de.lulurobb.nckalender.core.sync.HOME
import de.lulurobb.nckalender.core.sync.RecordingScheduler
import de.lulurobb.nckalender.core.sync.SyncEnv
import de.lulurobb.nckalender.core.sync.SyncGate
import de.lulurobb.nckalender.core.sync.event
import de.lulurobb.nckalender.core.sync.withSync
import de.lulurobb.nckalender.model.CalendarActionResult
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.SubscriptionAddress
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FR-05 add and FR-04 remove subscriptions on the fake server (KA-06 online only, inside the sync gate). */
class SubscriptionServiceTest {

    private class CountingGate : SyncGate {
        var inside = false
        var entered = 0
        override suspend fun <T> exclusive(block: suspend () -> T): T {
            entered++
            inside = true
            try {
                return block()
            } finally {
                inside = false
            }
        }
    }

    private class Subs(val service: SubscriptionService, val gate: CountingGate, val scheduler: RecordingScheduler)

    private fun SyncEnv.subs(): Subs {
        val gate = CountingGate()
        val scheduler = RecordingScheduler()
        server.onCall = { name -> if (name == "createSubscription" || name == "deleteCalendar") assertTrue(gate.inside, "$name outside the gate") }
        val service = SubscriptionService(store, accounts, auth, DavClientFactory { _, _, _ -> server }, connectivity, reminders, scheduler, gate, clock)
        return Subs(service, gate, scheduler)
    }

    @Test
    fun `FR-05 add sends MKCOL with the https address, the subscription appears and a sync is requested`() = runTest {
        withSync { s ->
            s.run()
            val a = s.subs()

            val result = a.service.add(" webcal://ics.example.org/ferien.ics ", " Schulferien ", 0xFF44AA66.toInt())

            assertEquals(CalendarActionResult.DONE, result)
            val href = HOME + "schulferien/"
            assertTrue("createSubscription:$href" in s.server.calls)
            val created = s.server.calendarList.getValue(href)
            assertEquals("https://ics.example.org/ferien.ics", created.subscriptionSource)
            assertEquals(0x44AA66, created.color)
            val row = s.db.calendarQueries.selectCalendarByHref(href).executeAsOne()
            assertEquals(CalendarKind.SUBSCRIPTION.name, row.kind)
            assertEquals("Schulferien", row.display_name)
            assertEquals("https://ics.example.org/ferien.ics", row.subscription_source)
            assertEquals(listOf(SyncTrigger.MANUAL), a.scheduler.requests)
            assertEquals(1, a.gate.entered)
        }
    }

    @Test
    fun `FR-05 a taken slug gets a suffix, bad input fails without a request, refusals map`() = runTest {
        withSync { s ->
            s.run()
            s.server.reservedHrefs += HOME + "ferien/"
            val a = s.subs()

            assertEquals(CalendarActionResult.DONE, a.service.add("https://ics.example.org/f.ics", "Ferien", 0))
            assertTrue(HOME + "ferien-2/" in s.server.calendarList)

            val before = s.server.callCount("createSubscription")
            assertEquals(CalendarActionResult.FAILED, a.service.add("ftp://ics.example.org/f.ics", "Ferien", 0))
            assertEquals(CalendarActionResult.FAILED, a.service.add("http://ics.example.org/f.ics", "Ferien", 0))
            assertEquals(CalendarActionResult.FAILED, a.service.add("https://ics.example.org/f.ics", "  ", 0))
            assertEquals(before, s.server.callCount("createSubscription"))

            s.server.failOn("createSubscription", RemoteFailure.Forbidden)
            assertEquals(CalendarActionResult.NO_PERMISSION, a.service.add("https://ics.example.org/g.ics", "Neu", 0))
            s.connectivity.set(false)
            assertEquals(CalendarActionResult.OFFLINE, a.service.add("https://ics.example.org/g.ics", "Neu", 0))
        }
    }

    @Test
    fun `FR-04 remove deletes the subscription on the server and here with its events`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Ferien")
            holidays.put("a.ics", event("f-1", "Sommerferien"))
            s.run()
            val id = s.calendarId(holidays)
            assertEquals(1, s.objectCount(holidays))
            val a = s.subs()

            assertEquals(CalendarActionResult.DONE, a.service.remove(id))

            assertTrue("deleteCalendar:${holidays.href}" in s.server.calls)
            assertNull(s.db.calendarQueries.selectCalendarByHref(holidays.href).executeAsOneOrNull())
            assertTrue(s.reminders.allChangedCount > 0)
        }
    }

    @Test
    fun `FR-04 remove refuses other calendars and keeps the row when the server refuses`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Ferien")
            s.run()
            val a = s.subs()

            assertEquals(CalendarActionResult.NO_PERMISSION, a.service.remove(s.calendarId()))
            assertEquals(0, s.server.callCount("deleteCalendar"))
            s.server.failOn("deleteCalendar", RemoteFailure.Forbidden)
            assertEquals(CalendarActionResult.NO_PERMISSION, a.service.remove(s.calendarId(holidays)))
            assertEquals(CalendarKind.SUBSCRIPTION.name, s.row(holidays).kind)
        }
    }

    @Test
    fun `FR-05 address normalisation and suggested names`() {
        assertEquals("https://ics.example.org/a.ics", SubscriptionAddress.normalize("webcal://ics.example.org/a.ics"))
        assertEquals("https://ics.example.org/a.ics", SubscriptionAddress.normalize("WEBCALS://ics.example.org/a.ics"))
        assertEquals("https://ics.example.org:8080/a", SubscriptionAddress.normalize("https://ics.example.org:8080/a"))
        assertNull(SubscriptionAddress.normalize("http://ics.example.org/a.ics"), "product decision: plain http is refused")
        assertNull(SubscriptionAddress.normalize("HTTP://ics.example.org/a.ics"))
        assertEquals("https://ics.example.org/a?x=1", SubscriptionAddress.normalize("ics.example.org/a?x=1"))
        assertEquals("https://localhost:8443/a.ics", SubscriptionAddress.normalize("webcal://localhost:8443/a.ics"))
        for (bad in listOf("", "  ", "ftp://ics.example.org/a", "https://", "https://user:pw@ics.example.org/a", "https://ics.example.org/a b",
            "https://ics.example.org:/a", "https://ics.example.org:99999999/a", "https://.example.org/", "mailto:a@example.org")) {
            assertNull(SubscriptionAddress.normalize(bad), bad)
        }
        assertEquals("Ferien Niedersachsen", SubscriptionAddress.suggestedName("webcal://ics.example.org/cal/Ferien_Niedersachsen.ics"))
        assertEquals("Feiertage 2027", SubscriptionAddress.suggestedName("https://ics.example.org/Feiertage%202027.ics?token=1"))
        assertEquals("Feiertage 2027", SubscriptionAddress.suggestedName("https://ics.example.org/Feiertage+2027.ics"))
        assertEquals("ics.example.org", SubscriptionAddress.suggestedName("https://ics.example.org/"))
        assertNull(SubscriptionAddress.suggestedName("nope://ics.example.org/x"))
    }
}
