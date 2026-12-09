package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.toInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FR-04, TE-14, ER-12: subscriptions in the calendar list and their events from the server's cache (SERVER_CACHE). */
class SubscriptionSyncTest {

    @Test
    fun `FR-04 a subscription is stored read-only with its address and its cached events are synced`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien", "https://ics.example.org/ferien.ics")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))

            val report = s.run()

            assertEquals(SyncOutcome.SUCCESS, report.outcome)
            val row = s.row(holidays)
            assertEquals(CalendarKind.SUBSCRIPTION.name, row.kind)
            assertFalse(row.can_create || row.can_modify || row.can_delete, "a subscription is never writable (TE-14)")
            assertTrue(row.sync_enabled)
            assertEquals("https://ics.example.org/ferien.ics", row.subscription_source)
            assertEquals("https://ics.example.org/ferien.ics", row.toInfo(null).subscriptionSource)
            assertEquals(1, s.objectCount(holidays))
            assertTrue("subscriptionCalendar:${holidays.href}" in s.server.calls)
            assertTrue(s.server.calls.any { it == "syncCollection:${holidays.href}" })
            assertEquals(CalendarKind.OWN.name, s.row().kind, "the own calendar stays own")
        }
    }

    @Test
    fun `FR-04 when the server does not serve its cache the subscription is listed without events`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.cacheServed = false
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))

            assertEquals(SyncOutcome.SUCCESS, s.run().outcome)

            assertFalse(s.row(holidays).sync_enabled)
            assertEquals(0, s.objectCount(holidays))
            assertEquals(0, s.server.callCount("syncCollection:${holidays.href}"))
        }
    }

    @Test
    fun `FR-04 a failed cache read makes the run partial and keeps the stored events, a lost connection ends the run`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))
            s.run()
            assertEquals(1, s.objectCount(holidays))

            s.server.failOn("subscriptionCalendar", RemoteFailure.ServerError(500))
            assertEquals(SyncOutcome.PARTIAL, s.run(SyncTrigger.MANUAL).outcome)
            assertEquals(1, s.objectCount(holidays), "nothing is deleted because the cache could not be read")
            assertFalse(s.row(holidays).sync_enabled)

            s.server.failOn("subscriptionCalendar", RemoteFailure.Unreachable)
            assertEquals(SyncOutcome.OFFLINE, s.run(SyncTrigger.MANUAL).outcome)

            assertEquals(SyncOutcome.SUCCESS, s.run(SyncTrigger.MANUAL).outcome)
            assertTrue(s.row(holidays).sync_enabled)
        }
    }

    @Test
    fun `FR-04 with LIST_ONLY the cache is never asked for`() = runTest {
        withSync { s ->
            s.run()
            val holidays = s.server.subscription("ferien", "Schulferien")
            val list = CalendarListSync(s.store, s.accounts, s.clock, SubscriptionStrategy.LIST_ONLY)

            val remote = list.sync(s.server, s.accounts.account()!!, RunState())

            assertTrue(holidays.href in remote)
            assertEquals(0, s.server.callCount("subscriptionCalendar"))
            assertFalse(s.row(holidays).sync_enabled)
            assertEquals(CalendarKind.SUBSCRIPTION.name, s.row(holidays).kind)
        }
    }

    @Test
    fun `FR-04 a subscription counts as present, so it is not removed as missing`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            repeat(3) {
                s.run(SyncTrigger.MANUAL)
                s.clock.advance(java.time.Duration.ofHours(25))
            }
            assertEquals(0L, s.row(holidays).missing_count)
        }
    }
}
