package de.lulurobb.nckalender.core.sync

import de.lulurobb.nckalender.core.store.toInfo
import de.lulurobb.nckalender.model.CalendarKind
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.remote.http.ProtocolIssue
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
            assertEquals(0, s.server.callCount("syncCollection:${holidays.href}"), "sync-collection is always empty at a subscription")
            assertTrue(s.server.calls.any { it == "objectEtags:${holidays.href}" })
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

    @Test
    fun `FR-04 a subscription whose sync-collection is always empty is read by the ETag listing and its events arrive`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            repeat(3) { holidays.put("e$it.ics", event("ferien-$it", "Ferien $it")) }

            assertEquals(SyncOutcome.SUCCESS, s.run().outcome)

            assertEquals(3, s.objectCount(holidays))
            assertEquals(0, s.server.callCount("syncCollection:${holidays.href}"))
            assertEquals(1, s.server.callCount("objectEtags:${holidays.href}"))
            assertEquals(null, s.row(holidays).sync_token, "no token is kept for a subscription")
            assertEquals(1, s.server.callCount("syncCollection:${s.work.href}"), "an ordinary calendar still uses sync-collection")
            assertEquals(0, s.server.callCount("objectEtags:${s.work.href}"))
        }
    }

    @Test
    fun `FR-04 a subscription is compared on every run even if its ctag did not change`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))
            s.run()
            s.run(SyncTrigger.MANUAL)
            s.run(SyncTrigger.MANUAL)

            assertEquals(3, s.server.callCount("objectEtags:${holidays.href}"))
            assertEquals(1, s.server.multigetBatches.count { holidays.hrefOf("a.ics") in it }, "an unchanged ETag is not fetched again")
        }
    }

    @Test
    fun `FR-04 a changed ETag in the listing refetches the object of a subscription`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))
            s.run()
            val before = s.local("a.ics", holidays)!!.etag

            holidays.put("a.ics", event("ferien-1", "Winterferien"))
            s.run(SyncTrigger.MANUAL)

            assertEquals(holidays.etagOf("a.ics"), s.local("a.ics", holidays)!!.etag)
            assertTrue(before != s.local("a.ics", holidays)!!.etag)
            assertEquals(1, s.objectCount(holidays))
            assertEquals(2, s.server.multigetBatches.count { holidays.hrefOf("a.ics") in it })
        }
    }

    @Test
    fun `FR-04 an object that is no longer listed is removed locally, a new one is added`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))
            holidays.put("b.ics", event("ferien-2", "Osterferien"))
            s.run()
            assertEquals(2, s.objectCount(holidays))

            holidays.removeSilently("a.ics")
            holidays.put("c.ics", event("ferien-3", "Sommerferien"))
            assertEquals(SyncOutcome.SUCCESS, s.run(SyncTrigger.MANUAL).outcome)

            assertEquals(null, s.local("a.ics", holidays))
            assertTrue(s.local("b.ics", holidays) != null && s.local("c.ics", holidays) != null)
            assertEquals(2, s.objectCount(holidays))
        }
    }

    @Test
    fun `FR-04 a failed listing of one subscription makes the run partial and keeps its stored events`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))
            s.run()

            s.server.failOn("objectEtags:${holidays.href}", RemoteFailure.Protocol(ProtocolIssue.TOO_LARGE))
            assertEquals(SyncOutcome.PARTIAL, s.run(SyncTrigger.MANUAL).outcome)
            assertEquals(1, s.objectCount(holidays), "nothing is deleted because the listing could not be read")
        }
    }

    @Test
    fun `FR-04 empty listings within 10 minutes keep the stored events, an empty listing 10 minutes after the first removes them`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))
            holidays.put("b.ics", event("ferien-2", "Osterferien"))
            s.run()
            assertEquals(2, s.objectCount(holidays))

            holidays.removeSilently("a.ics")
            holidays.removeSilently("b.ics")
            assertEquals(SyncOutcome.SUCCESS, s.run(SyncTrigger.MANUAL).outcome)
            assertEquals(2, s.objectCount(holidays), "the first empty listing may be a cache refresh")

            s.clock.advance(java.time.Duration.ofMinutes(9))
            assertEquals(SyncOutcome.SUCCESS, s.run(SyncTrigger.MANUAL).outcome)
            assertEquals(2, s.objectCount(holidays), "still within 10 minutes of the first empty listing")

            s.clock.advance(java.time.Duration.ofMinutes(1))
            assertEquals(SyncOutcome.SUCCESS, s.run(SyncTrigger.MANUAL).outcome)
            assertEquals(0, s.objectCount(holidays), "an empty listing 10 minutes after the first is believed")
        }
    }

    @Test
    fun `FR-04 an empty listing followed by a non-empty one keeps and updates the events and clears the marker`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))
            s.run()

            holidays.removeSilently("a.ics")
            s.run(SyncTrigger.MANUAL)
            assertEquals(1, s.objectCount(holidays))

            holidays.put("a.ics", event("ferien-1", "Winterferien"))
            holidays.put("b.ics", event("ferien-2", "Osterferien"))
            s.run(SyncTrigger.MANUAL)
            assertEquals(2, s.objectCount(holidays))
            assertEquals(holidays.etagOf("a.ics"), s.local("a.ics", holidays)!!.etag)

            // The marker was cleared: a single empty listing keeps the events again.
            holidays.removeSilently("a.ics")
            holidays.removeSilently("b.ics")
            s.run(SyncTrigger.MANUAL)
            assertEquals(2, s.objectCount(holidays))
        }
    }

    @Test
    fun `FR-04 a subscription never produces change notifications, even if the flag is set in the database`() = runTest {
        val shown = mutableListOf<ChangeNotice>()
        SyncEnv(changeNotifier = ChangeNotifier { shown += it }).use { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))
            s.run()
            s.db.calendarQueries.updateCalendarNotifyChanges(true, s.row(holidays).id)
            s.clock.advance(java.time.Duration.ofHours(1))

            holidays.put("a.ics", event("ferien-1", "Winterferien"))
            holidays.put("b.ics", event("ferien-2", "Osterferien"))
            assertEquals(SyncOutcome.SUCCESS, s.run(SyncTrigger.MANUAL).outcome)

            assertEquals(2, s.objectCount(holidays))
            assertTrue(shown.isEmpty(), "feed updates are no changes by others")
            assertEquals(0, s.server.callCount("calendarActivity"))
        }
    }

    @Test
    fun `FR-04 an old stored sync-token of a subscription is replaced by null and new events are loaded`() = runTest {
        withSync { s ->
            val holidays = s.server.subscription("ferien", "Schulferien")
            holidays.put("a.ics", event("ferien-1", "Weihnachtsferien"))
            s.run()
            s.db.calendarQueries.updateCalendarSyncResult(null, "http://sabre.io/ns/sync/1", s.clock.now().toEpochMilli(), s.row(holidays).id)
            assertEquals("http://sabre.io/ns/sync/1", s.row(holidays).sync_token)
            holidays.put("b.ics", event("ferien-2", "Osterferien"))

            assertEquals(SyncOutcome.SUCCESS, s.run(SyncTrigger.MANUAL).outcome)

            assertEquals(null, s.row(holidays).sync_token)
            assertEquals(2, s.objectCount(holidays), "the event added behind the old token is loaded")
        }
    }
}
