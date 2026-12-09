package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.occurrence.BERLIN
import de.lulurobb.nckalender.core.occurrence.OccEnv
import de.lulurobb.nckalender.core.occurrence.calendarText
import de.lulurobb.nckalender.core.occurrence.eventText
import de.lulurobb.nckalender.core.occurrence.utc
import de.lulurobb.nckalender.core.occurrence.vevent
import de.lulurobb.nckalender.core.occurrence.withOcc
import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.ical.recur.LibRecurExpander
import de.lulurobb.nckalender.model.ComponentType
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the views read: occurrences of a range as a flow, and the detail of one occurrence with its rights (SY-03, TE-14, 14.1 Nr. 7). */
class EventQueriesTest {

    private val march = utc("2026-03-01T00:00:00Z") to utc("2026-04-01T00:00:00Z")
    private val meeting = arrayOf("DTSTART:20260310T090000Z", "DTEND:20260310T100000Z", "SUMMARY:Meeting", "LOCATION:Room 1", "DESCRIPTION:Agenda")

    private fun ref(id: ObjectId, key: String = "") = OccurrenceRef(id, key)

    // ---- occurrences as a flow ----

    @Test
    fun `SY-03 the flow emits the range and follows a server write, a local edit and a delete`() = runTest {
        withOcc { occ ->
            val seen = mutableListOf<List<String>>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) {
                occ.queries.occurrences(march.first, march.second).collect { list -> seen += list.map { it.title } }
            }
            assertEquals(listOf(emptyList()), seen)

            val id = occ.server(eventText("a", *meeting))
            assertEquals(listOf("Meeting"), seen.last())

            occ.store.applyLocalEdit(id, eventText("a", "DTSTART:20260311T090000Z", "DTEND:20260311T100000Z", "SUMMARY:Edited"), ObjectDerived(), occ.clock.now())
            assertEquals(listOf("Edited"), seen.last())

            occ.store.removeObject(id)
            assertEquals(emptyList(), seen.last())
            job.cancel()
        }
    }

    @Test
    fun `KA-02 the flow follows hiding and showing a calendar`() = runTest {
        withOcc { occ ->
            occ.server(eventText("a", *meeting))
            val counts = mutableListOf<Int>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) {
                occ.queries.occurrences(march.first, march.second).collect { counts += it.size }
            }
            occ.db.calendarQueries.updateCalendarHidden(true, occ.calendar.value)
            occ.db.calendarQueries.updateCalendarHidden(false, occ.calendar.value)
            assertEquals(listOf(1, 0, 1), counts)
            job.cancel()
        }
    }

    @Test
    fun `AN-04 a month far away is filled before the query runs`() = runTest {
        withOcc { occ ->
            occ.server(eventText("s", "DTSTART:20250106T090000Z", "DTEND:20250106T100000Z", "SUMMARY:Weekly", "RRULE:FREQ=WEEKLY"))
            val far = utc("2031-06-01T00:00:00Z") to utc("2031-07-01T00:00:00Z")
            assertTrue(occ.store.occurrences(far.first, far.second).isEmpty()) // not materialized yet

            val list = occ.queries.occurrences(far.first, far.second).first()

            assertEquals(5, list.size) // Mondays 2, 9, 16, 23, 30 June 2031
            assertTrue(list.all { it.title == "Weekly" && it.isRecurring })
            assertEquals(utc("2032-02-01T00:00:00Z"), occ.materializer.window()!!.to)
        }
    }

    @Test
    fun `occurrencesOnce extends the window and reads once`() = runTest {
        withOcc { occ ->
            occ.server(eventText("s", "DTSTART:20250106T090000Z", "DTEND:20250106T100000Z", "SUMMARY:Weekly", "RRULE:FREQ=WEEKLY"))
            val list = occ.queries.occurrencesOnce(utc("2029-06-01T00:00:00Z"), utc("2029-07-01T00:00:00Z"))
            assertEquals(4, list.size) // Mondays 4, 11, 18, 25 June 2029
        }
    }

    @Test
    fun `an event over several days shows in every range it overlaps`() = runTest {
        withOcc { occ ->
            occ.server(eventText("t", "DTSTART;VALUE=DATE:20260227", "DTEND;VALUE=DATE:20260303", "SUMMARY:Trip"))
            val inMarch = occ.queries.occurrencesOnce(march.first, march.second)
            assertEquals(listOf(EventTime.AllDay(LocalDate.of(2026, 2, 27), LocalDate.of(2026, 3, 2))), inMarch.map { it.time })
            assertTrue(occ.queries.occurrencesOnce(utc("2026-03-03T00:00:00Z"), utc("2026-03-04T00:00:00Z")).isEmpty())
        }
    }

    @Test
    fun `read only calendars and invitations are marked read only in the list`() = runTest {
        withOcc { occ ->
            occ.account("me@example.org")
            val readOnlyCalendar = occ.addCalendar("Shared", canModify = false, canDelete = false, canCreate = false)
            occ.server(eventText("r", *meeting), calendarId = readOnlyCalendar)
            occ.server(eventText("i", "DTSTART:20260311T090000Z", "DTEND:20260311T100000Z", "SUMMARY:Invited", "ORGANIZER:mailto:boss@example.org", "ATTENDEE:mailto:me@example.org"))
            occ.server(eventText("o", "DTSTART:20260312T090000Z", "DTEND:20260312T100000Z", "SUMMARY:Own"))

            val byTitle = occ.queries.occurrencesOnce(march.first, march.second).associateBy { it.title }
            assertTrue(byTitle.getValue("Meeting").readOnly)
            assertTrue(byTitle.getValue("Invited").readOnly)
            assertFalse(byTitle.getValue("Own").readOnly)
        }
    }

    // ---- detail ----

    @Test
    fun `TE-08 the detail of an own event can be edited and deleted`() = runTest {
        withOcc { occ ->
            val id = occ.server(eventText("a", *meeting))
            val detail = assertNotNull(occ.queries.detail(ref(id)))
            assertEquals("Meeting", detail.title)
            assertEquals("Room 1", detail.location)
            assertEquals("Agenda", detail.description)
            assertEquals(EventTime.Timed(utc("2026-03-10T09:00:00Z"), utc("2026-03-10T10:00:00Z"), "UTC"), detail.time)
            assertEquals(occ.calendar, detail.calendarId)
            assertEquals(RecurrenceInfo.None, detail.recurrence)
            assertTrue(detail.canEdit && detail.canDelete)
            assertFalse(detail.isInvitation || detail.hasConflict || detail.uploadRejected)
        }
    }

    @Test
    fun `TE-14 in a read only calendar the detail cannot be edited or deleted`() = runTest {
        withOcc { occ ->
            val calendar = occ.addCalendar("Shared", canModify = false, canDelete = false, canCreate = false)
            val id = occ.server(eventText("a", *meeting), calendarId = calendar)
            val detail = assertNotNull(occ.queries.detail(ref(id)))
            assertFalse(detail.canEdit)
            assertFalse(detail.canDelete)
            assertFalse(detail.isInvitation)
            assertEquals("Meeting", detail.title)
        }
    }

    @Test
    fun `TE-14 a calendar that may modify but not delete gives edit without delete`() = runTest {
        withOcc { occ ->
            val calendar = occ.addCalendar("Limited", canModify = true, canDelete = false)
            val id = occ.server(eventText("a", *meeting), calendarId = calendar)
            val detail = assertNotNull(occ.queries.detail(ref(id)))
            assertTrue(detail.canEdit)
            assertFalse(detail.canDelete)
        }
    }

    @Test
    fun `14-1 an invitation in a writable calendar can be neither edited nor deleted`() = runTest {
        withOcc { occ ->
            occ.account("Me@Example.org")
            val invited = occ.server(eventText("i", *meeting, "ORGANIZER:mailto:boss@example.org", "ATTENDEE;PARTSTAT=NEEDS-ACTION:MAILTO:me@example.org"))
            val own = occ.server(eventText("o", *meeting, "ORGANIZER:mailto:me@example.org", "ATTENDEE:mailto:other@example.org"))

            val detail = assertNotNull(occ.queries.detail(ref(invited)))
            assertTrue(detail.isInvitation)
            assertFalse(detail.canEdit)
            assertFalse(detail.canDelete)

            val mine = assertNotNull(occ.queries.detail(ref(own)))
            assertFalse(mine.isInvitation)
            assertTrue(mine.canEdit && mine.canDelete)
        }
    }

    @Test
    fun `an invitation names its organizer by CN, else by the mail address`() = runTest {
        withOcc { occ ->
            occ.account("Me@Example.org")
            val named = occ.server(eventText("n", *meeting, "ORGANIZER;CN=\"Anna Muster\":mailto:boss@example.org", "ATTENDEE:mailto:me@example.org"))
            val bare = occ.server(eventText("b", *meeting, "ORGANIZER:MAILTO:boss@example.org", "ATTENDEE:mailto:me@example.org"))
            val own = occ.server(eventText("o", *meeting, "ORGANIZER:mailto:me@example.org", "ATTENDEE:mailto:other@example.org"))
            assertEquals("Anna Muster", occ.queries.detail(ref(named))?.organizerName)
            assertEquals("boss@example.org", occ.queries.detail(ref(bare))?.organizerName)
            assertNull(occ.queries.detail(ref(own))?.organizerName)
        }
    }

    @Test
    fun `SY-08 and M6 the detail reports a conflict and a rejected upload`() = runTest {
        withOcc { occ ->
            val conflict = occ.server(eventText("c", *meeting))
            val rejected = occ.server(eventText("r", *meeting))
            occ.db.calendarObjectQueries.setObjectState("CONFLICT", conflict.value)
            occ.db.calendarObjectQueries.setObjectState("REJECTED", rejected.value)

            val c = assertNotNull(occ.queries.detail(ref(conflict)))
            assertTrue(c.hasConflict)
            assertFalse(c.uploadRejected)
            val r = assertNotNull(occ.queries.detail(ref(rejected)))
            assertTrue(r.uploadRejected)
            assertFalse(r.hasConflict)
        }
    }

    @Test
    fun `WH-06 the detail of one occurrence of a series and of its override`() = runTest {
        withOcc { occ ->
            val text = calendarText(
                vevent("s", "DTSTART:20260302T090000Z", "DTEND:20260302T100000Z", "SUMMARY:Daily", "LOCATION:Room 1", "DESCRIPTION:Stand up", "RRULE:FREQ=DAILY;COUNT=5"),
                vevent("s", "RECURRENCE-ID:20260304T090000Z", "DTSTART:20260304T110000Z", "DTEND:20260304T120000Z", "SUMMARY:Moved"),
                vevent("s", "RECURRENCE-ID:20260305T090000Z", "DTSTART:20260305T090000Z", "DTEND:20260305T100000Z", "SUMMARY:Gone", "STATUS:CANCELLED"),
            )
            val id = occ.server(text)

            val regular = assertNotNull(occ.queries.detail(ref(id, "20260303T090000Z")))
            assertEquals("Daily", regular.title)
            assertEquals(utc("2026-03-03T09:00:00Z"), (regular.time as EventTime.Timed).start)
            assertTrue(regular.recurrence is RecurrenceInfo.Representable)

            val moved = assertNotNull(occ.queries.detail(ref(id, "20260304T090000Z")))
            assertEquals("Moved", moved.title)
            assertEquals(utc("2026-03-04T11:00:00Z"), (moved.time as EventTime.Timed).start)
            // The override has no LOCATION and no DESCRIPTION: it shows the ones of the series, as the list does.
            assertEquals("Room 1", moved.location)
            assertEquals("Stand up", moved.description)

            assertNull(occ.queries.detail(ref(id, "20260305T090000Z"))) // cancelled
            assertNull(occ.queries.detail(ref(id, "20260399T090000Z"))) // unknown key
        }
    }

    @Test
    fun `m1 the detail of an instance moved by a THISANDFUTURE override shows the texts of the override as the list does`() = runTest {
        withOcc { occ ->
            val id = occ.server(
                calendarText(
                    vevent("s", "DTSTART:20260302T090000Z", "DTEND:20260302T100000Z", "SUMMARY:Daily", "LOCATION:Room 1", "DESCRIPTION:Stand up", "RRULE:FREQ=DAILY;COUNT=6"),
                    vevent("s", "RECURRENCE-ID;RANGE=THISANDFUTURE:20260304T090000Z", "DTSTART:20260304T110000Z", "DTEND:20260304T120000Z", "SUMMARY:Later"),
                ),
            )
            val listed = occ.queries.occurrencesOnce(march.first, march.second).first { it.time == EventTime.Timed(utc("2026-03-06T11:00:00Z"), utc("2026-03-06T12:00:00Z"), "UTC") }
            val detail = assertNotNull(occ.queries.detail(ref(id, "20260306T090000Z")))
            assertEquals("Later", listed.title)
            assertEquals(listed.title, detail.title)
            assertEquals(listed.location, detail.location)
            assertEquals("Room 1", detail.location)
            assertEquals("Stand up", detail.description)
        }
    }

    @Test
    fun `a cancelled master has no detail even for a confirmed override`() = runTest {
        withOcc { occ ->
            val id = occ.server(
                calendarText(
                    vevent("s", "DTSTART:20260302T090000Z", "DTEND:20260302T100000Z", "SUMMARY:Daily", "RRULE:FREQ=DAILY;COUNT=3", "STATUS:CANCELLED"),
                    vevent("s", "RECURRENCE-ID:20260303T090000Z", "DTSTART:20260303T110000Z", "DTEND:20260303T120000Z", "SUMMARY:Moved"),
                ),
            )
            assertNull(occ.queries.detail(ref(id, "20260303T090000Z")))
            assertTrue(occ.queries.occurrencesOnce(march.first, march.second).isEmpty())
        }
    }

    @Test
    fun `finding 3 the queries tell that rows of an object may be missing`() = runTest {
        withOcc(expanderOf = { LibRecurExpander(it, maxOccurrences = 50) }) { occ ->
            val cut = occ.server(eventText("s", "DTSTART:20250106T090000Z", "DTEND:20250106T100000Z", "SUMMARY:Weekly", "RRULE:FREQ=WEEKLY"))
            val whole = occ.server(eventText("a", *meeting))
            assertTrue(occ.queries.occurrencesIncomplete(cut))
            assertFalse(occ.queries.occurrencesIncomplete(whole))
            assertFalse(occ.queries.occurrencesIncomplete(ObjectId(999)))

            val seen = mutableListOf<Boolean>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) { occ.queries.observeOccurrencesIncomplete(cut).collect { seen += it } }
            occ.store.applyLocalEdit(cut, eventText("s", *meeting), ObjectDerived(), occ.clock.now())
            assertEquals(listOf(true, false), seen)
            job.cancel()
        }
    }

    @Test
    fun `finding 2 a failing extension does not kill the flow, the rows that are there are emitted`() = runTest {
        withOcc { occ ->
            occ.server(eventText("s", "DTSTART:20250106T090000Z", "DTEND:20250106T100000Z", "SUMMARY:Weekly", "RRULE:FREQ=WEEKLY"))
            val far = utc("2031-06-01T00:00:00Z") to utc("2031-07-01T00:00:00Z")
            occ.failContent = true

            assertTrue(occ.queries.occurrences(far.first, far.second).first().isEmpty())
            assertTrue(occ.queries.occurrencesOnce(far.first, far.second).isEmpty())
            assertEquals(utc("2028-02-01T00:00:00Z"), occ.materializer.window()!!.to) // the step was rolled back

            occ.failContent = false
            assertEquals(5, occ.queries.occurrencesOnce(far.first, far.second).size)
        }
    }

    @Test
    fun `a range beyond the limit does not extend the window`() = runTest {
        withOcc { occ ->
            occ.server(eventText("s", "DTSTART:20250106T090000Z", "DTEND:20250106T100000Z", "SUMMARY:Weekly", "RRULE:FREQ=WEEKLY"))
            val before = occ.materializer.window()
            assertTrue(occ.queries.occurrencesOnce(utc("2090-01-01T00:00:00Z"), utc("2090-02-01T00:00:00Z")).isEmpty())
            assertEquals(before, occ.materializer.window())
        }
    }

    @Test
    fun `an occurrence outside the window can be opened`() = runTest {
        withOcc { occ ->
            val id = occ.server(eventText("s", "DTSTART:20250106T090000Z", "DTEND:20250106T100000Z", "SUMMARY:Weekly", "RRULE:FREQ=WEEKLY"))
            val detail = assertNotNull(occ.queries.detail(ref(id, "20400109T090000Z")))
            assertEquals(utc("2040-01-09T09:00:00Z"), (detail.time as EventTime.Timed).start)
        }
    }

    @Test
    fun `no detail for a missing, deleted, cancelled or unreadable object or a task`() = runTest {
        withOcc { occ ->
            assertNull(occ.queries.detail(ref(ObjectId(999))))

            val tombstone = occ.server(eventText("t", *meeting))
            occ.store.deleteLocally(tombstone, occ.clock.now())
            assertNull(occ.queries.detail(ref(tombstone)))

            assertNull(occ.queries.detail(ref(occ.server(eventText("c", *meeting, "STATUS:CANCELLED")))))
            assertNull(occ.queries.detail(ref(occ.server("not an iCalendar text"))))
            assertNull(occ.queries.detail(ref(occ.server(eventText("n", "SUMMARY:No start")))))

            val todo = calendarText("BEGIN:VTODO\r\nUID:t\r\nDTSTAMP:20260101T000000Z\r\nSUMMARY:Task\r\nEND:VTODO")
            assertNull(occ.queries.detail(ref(occ.server(todo, component = ComponentType.VTODO))))
        }
    }

    @Test
    fun `the detail of a floating event uses the zone of the window`() = runTest {
        withOcc(BERLIN) { occ ->
            val id = occ.server(eventText("f", "DTSTART:20260310T090000", "DTEND:20260310T100000", "SUMMARY:Floating"))
            val time = occ.queries.detail(ref(id))!!.time as EventTime.Timed
            assertNull(time.zoneId)
            assertEquals(utc("2026-03-10T08:00:00Z"), time.start)
        }
    }

    @Test
    fun `observeDetail follows an edit, a conflict and a delete`() = runTest {
        withOcc { occ ->
            val id = occ.server(eventText("a", *meeting))
            val seen = mutableListOf<EventDetail?>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) { occ.queries.observeDetail(ref(id)).collect { seen += it } }
            assertEquals("Meeting", seen.single()!!.title)

            occ.store.applyLocalEdit(id, eventText("a", "DTSTART:20260310T090000Z", "DTEND:20260310T100000Z", "SUMMARY:Renamed"), ObjectDerived(), occ.clock.now())
            assertEquals("Renamed", seen.last()!!.title)

            occ.db.calendarObjectQueries.setObjectState("CONFLICT", id.value)
            assertTrue(seen.last()!!.hasConflict)

            occ.store.deleteLocally(id, occ.clock.now())
            assertNull(seen.last())
            job.cancel()
        }
    }

    @Test
    fun `observeDetail follows a change of the calendar rights`() = runTest {
        withOcc { occ ->
            val id = occ.server(eventText("a", *meeting))
            val seen = mutableListOf<EventDetail?>()
            val job = backgroundScope.launch(Dispatchers.Unconfined) { occ.queries.observeDetail(ref(id)).collect { seen += it } }
            assertTrue(seen.last()!!.canEdit)

            occ.addCalendarRights(occ.calendar.value, canModify = false)
            assertFalse(seen.last()!!.canEdit)
            job.cancel()
        }
    }

    private fun OccEnv.addCalendarRights(calendarId: Long, canModify: Boolean) {
        val row = db.calendarQueries.selectCalendarById(calendarId).executeAsOne()
        db.calendarQueries.upsertCalendar(
            href = row.href, displayName = row.display_name, serverColor = row.server_color, sortOrder = row.sort_order, kind = row.kind,
            shareKind = row.share_kind, ownerDisplayName = row.owner_display_name, canCreate = row.can_create, canModify = canModify,
            canDelete = row.can_delete, components = row.components, syncEnabled = row.sync_enabled,
        )
    }
}
