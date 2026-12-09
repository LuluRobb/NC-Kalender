package de.lulurobb.nckalender.core.event

import de.lulurobb.nckalender.core.store.ObjectDerived
import de.lulurobb.nckalender.core.store.QueueOp
import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeStatus
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.InvitationAnswer
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.sync.SyncTrigger
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Attendees and invitations in the event service and the detail (TN-01 to TN-04, SY-04): the organizer of the first attendee, the form
 * round trip, answering an invitation through the queue, and the guards (own events, imported invitations, read-only calendars, no
 * address). Synthetic data, example.org addresses only.
 */
class AttendeeServiceTest {

    private val invitationIcs = eventIcs(
        "inv-1", "SUMMARY:Abstimmung", "DTSTART;TZID=Europe/Berlin:20260210T100000", "DTEND;TZID=Europe/Berlin:20260210T110000", "SEQUENCE:4",
        "ORGANIZER;CN=Jan Beispiel:mailto:jan@example.org",
        "ATTENDEE;CN=Ich;PARTSTAT=NEEDS-ACTION;RSVP=TRUE:mailto:me@example.org",
        "ATTENDEE;CN=Hannah;PARTSTAT=ACCEPTED:mailto:hannah@example.org",
    )

    private val seriesInvitation = seriesIcs(
        "inv-s", "FREQ=WEEKLY;COUNT=6",
        "ORGANIZER;CN=Jan Beispiel:mailto:jan@example.org",
        "ATTENDEE;PARTSTAT=NEEDS-ACTION:mailto:me@example.org",
    ).replace(
        "END:VEVENT",
        "END:VEVENT\r\nBEGIN:VEVENT\r\nUID:inv-s\r\nDTSTAMP:20260101T000000Z\r\nRECURRENCE-ID;TZID=Europe/Berlin:20260112T100000\r\n" +
            "DTSTART;TZID=Europe/Berlin:20260112T120000\r\nDTEND;TZID=Europe/Berlin:20260112T130000\r\nSUMMARY:Weekly\r\n" +
            "ORGANIZER;CN=Jan Beispiel:mailto:jan@example.org\r\nATTENDEE;PARTSTAT=NEEDS-ACTION:mailto:me@example.org\r\nEND:VEVENT",
    )

    // ---- TN-01 ----

    @Test
    fun `TN-01 a new event with attendees gets the user as organizer and is queued without any scheduling switch`() = runTest {
        withEvents { e ->
            val result = e.service.createEvent(e.fields(title = "Runde").copy(attendees = listOf(Attendee("jan@example.org", "Jan"))))
            assertTrue(result is ChangeResult.Saved)
            val id = e.allObjects().single()
            val text = e.text(id).replace("\r\n ", "")
            assertContains(text, "ORGANIZER")
            assertContains(text, ":mailto:me@example.org")
            assertContains(text, "ATTENDEE;CN=Jan;CUTYPE=INDIVIDUAL;PARTSTAT=NEEDS-ACTION;ROLE=REQ-PARTICIPANT;RSVP=TRUE:mailto:jan@example.org")
            assertFalse(e.obj(id)!!.suppressScheduling, "own events with attendees are sent with scheduling (the server mails)")
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
        }
    }

    @Test
    fun `TN-01 the form round trip keeps the attendees, adds and removes only by difference`() = runTest {
        withEvents { e ->
            val id = e.server(
                singleIcs(
                    "own-1", "ORGANIZER;CN=Ich:mailto:me@example.org",
                    "ATTENDEE;CN=Jan;PARTSTAT=ACCEPTED;SCHEDULE-STATUS=1.2:mailto:jan@example.org", "ATTENDEE;PARTSTAT=DECLINED:mailto:gast@example.org",
                ),
            )
            val form = assertNotNull(e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL))
            assertEquals(listOf("jan@example.org", "gast@example.org"), form.attendees!!.map { it.address })
            // Unchanged form: nothing written.
            assertTrue(e.service.updateEvent(e.ref(id), SeriesScope.ALL, form).isSavedWithoutToken())
            assertTrue(e.queue().isEmpty())

            val changed = form.copy(attendees = form.attendees!!.filter { it.key != "gast@example.org" } + Attendee("lea@example.org"))
            assertTrue(e.service.updateEvent(e.ref(id), SeriesScope.ALL, changed) is ChangeResult.Saved)
            val text = e.text(id).replace("\r\n ", "")
            assertContains(text, "ATTENDEE;CN=Jan;PARTSTAT=ACCEPTED;SCHEDULE-STATUS=1.2:mailto:jan@example.org")
            assertFalse("gast@example.org" in text)
            assertContains(text, "mailto:lea@example.org")
            assertEquals(1, Regex("ORGANIZER").findAll(text).count())
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
        }
    }

    @Test
    fun `TN-01 a move by gesture or a title change never touches the attendees`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("own-2", "ORGANIZER:mailto:me@example.org", "ATTENDEE;PARTSTAT=ACCEPTED:mailto:jan@example.org"))
            e.service.moveEvent(e.ref(id), SeriesScope.ALL, e.berlin("2026-02-10T12:00", "2026-02-10T13:00"))
            val form = assertNotNull(e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL))
            e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(title = "Neu", attendees = null))
            val text = e.text(id).replace("\r\n ", "")
            assertContains(text, "ATTENDEE;PARTSTAT=ACCEPTED:mailto:jan@example.org")
            assertContains(text, "ORGANIZER:mailto:me@example.org")
        }
    }

    @Test
    fun `TN-01 without a user address attendees cannot be added (no organizer, the server would invite nobody)`() = runTest {
        withEvents { e ->
            e.account()
            val result = e.service.createEvent(e.fields().copy(attendees = listOf(Attendee("jan@example.org"))))
            assertEquals(ChangeResult.Rejected(ChangeRejection.ATTENDEES_NOT_ALLOWED), result)
            assertTrue(e.allObjects().isEmpty())
        }
    }

    @Test
    fun `TN-01 an event of a foreign organizer in an own calendar - no attendees in the form, changes refused`() = runTest {
        withEvents { e ->
            // The user is not an attendee, so it is no invitation (an event copied from someone else).
            val id = e.server(singleIcs("foreign-1", "ORGANIZER:mailto:jan@example.org", "ATTENDEE:mailto:hannah@example.org"))
            val form = assertNotNull(e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL))
            assertNull(form.attendees)
            assertTrue(e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(title = "Neu")) is ChangeResult.Saved, "other fields still change")
            assertContains(e.text(id), "ATTENDEE:mailto:hannah@example.org")
            val refused = e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(attendees = listOf(Attendee("lea@example.org"))))
            assertEquals(ChangeResult.Rejected(ChangeRejection.ATTENDEES_NOT_ALLOWED), refused)
        }
    }

    @Test
    fun `TN-01 attendees are not changed in a shared calendar, neither for new nor for existing events`() = runTest {
        withEvents { e ->
            val shared = e.calendar("team", kind = "SHARED")
            val created = e.service.createEvent(e.fields(calendarId = shared).copy(attendees = listOf(Attendee("jan@example.org"))))
            assertEquals(ChangeResult.Rejected(ChangeRejection.ATTENDEES_NOT_ALLOWED), created)
            val id = e.server(singleIcs("shared-1"), shared)
            val form = assertNotNull(e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL))
            val refused = e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(attendees = listOf(Attendee("jan@example.org"))))
            assertEquals(ChangeResult.Rejected(ChangeRejection.ATTENDEES_NOT_ALLOWED), refused)
            assertTrue(e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(title = "Neu")) is ChangeResult.Saved)
        }
    }

    @Test
    fun `TN-01 the user's change is applied to the attendees as stored now, a server change meanwhile stays`() = runTest {
        withEvents { e ->
            val id = e.server(singleIcs("own-5", "ORGANIZER:mailto:me@example.org", "ATTENDEE:mailto:jan@example.org"))
            val form = assertNotNull(e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL))
            e.downloaded(id, singleIcs("own-5", "ORGANIZER:mailto:me@example.org", "ATTENDEE:mailto:jan@example.org", "ATTENDEE:mailto:hannah@example.org"))
            e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(attendees = listOf(Attendee("lea@example.org"))))
            val text = e.text(id).replace("\r\n ", "")
            assertFalse("jan@example.org" in text, "removed by the user")
            assertContains(text, "ATTENDEE:mailto:hannah@example.org")
            assertContains(text, "mailto:lea@example.org")
        }
    }

    @Test
    fun `TN-01 the organizer's own attendee line is no chip, it goes only with the last other attendee`() = runTest {
        withEvents { e ->
            val id = e.server(
                singleIcs("own-6", "ORGANIZER:mailto:me@example.org", "ATTENDEE;PARTSTAT=ACCEPTED:mailto:me@example.org", "ATTENDEE:mailto:jan@example.org", "ATTENDEE:mailto:lea@example.org"),
            )
            val form = assertNotNull(e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL))
            assertEquals(listOf("jan@example.org", "lea@example.org"), form.attendees!!.map { it.key })
            e.service.updateEvent(e.ref(id), SeriesScope.ALL, form.copy(attendees = form.attendees!!.filter { it.key != "lea@example.org" }))
            assertContains(e.text(id), "ATTENDEE;PARTSTAT=ACCEPTED:mailto:me@example.org")
            val again = assertNotNull(e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL))
            e.service.updateEvent(e.ref(id), SeriesScope.ALL, again.copy(attendees = emptyList()))
            val text = e.text(id)
            assertFalse("ATTENDEE" in text)
            assertFalse("ORGANIZER" in text)
        }
    }

    // ---- TN-02 ----

    @Test
    fun `TN-02 the detail lists organizer and answers, an invitation can be answered in a writable calendar`() = runTest {
        withOccQueries { e, queries ->
            val id = e.server(invitationIcs)
            val detail = assertNotNull(queries.detail(e.ref(id)))
            assertTrue(detail.isInvitation)
            assertTrue(detail.canAnswer)
            assertFalse(detail.canEdit)
            assertFalse(detail.canDelete)
            assertEquals(AttendeeStatus.NEEDS_ACTION, detail.ownAnswer)
            assertEquals(listOf(true, false, false), detail.attendees.map { it.isOrganizer })
            assertEquals(listOf(AttendeeStatus.ACCEPTED, AttendeeStatus.NEEDS_ACTION, AttendeeStatus.ACCEPTED), detail.attendees.map { it.status })
            assertEquals("Jan Beispiel", detail.organizerName)
        }
    }

    @Test
    fun `TN-02 an own event shows the answers but nothing to answer`() = runTest {
        withOccQueries { e, queries ->
            val id = e.server(singleIcs("own-3", "ORGANIZER:mailto:me@example.org", "ATTENDEE;PARTSTAT=TENTATIVE:mailto:jan@example.org"))
            val detail = assertNotNull(queries.detail(e.ref(id)))
            assertFalse(detail.canAnswer)
            assertNull(detail.ownAnswer)
            assertEquals(listOf(AttendeeStatus.ACCEPTED, AttendeeStatus.TENTATIVE), detail.attendees.map { it.status })
        }
    }

    // ---- TN-03, TN-04 ----

    @Test
    fun `TN-03 answering sets PARTSTAT, keeps SEQUENCE, is queued like an edit and asks for a sync`() = runTest {
        withEvents { e ->
            val id = e.server(invitationIcs)
            assertEquals(ChangeResult.Saved(null), e.service.answerInvitation(e.ref(id), InvitationAnswer.ACCEPT))
            val text = e.text(id).replace("\r\n ", "")
            assertContains(text, "ATTENDEE;CN=Ich;PARTSTAT=ACCEPTED;RSVP=TRUE:mailto:me@example.org")
            assertContains(text, "SEQUENCE:4")
            assertContains(text, "ATTENDEE;CN=Hannah;PARTSTAT=ACCEPTED:mailto:hannah@example.org")
            assertEquals(listOf(id to QueueOp.PUT), e.queue())
            assertFalse(e.obj(id)!!.suppressScheduling, "the server sends the REPLY")
            assertEquals(SyncTrigger.LOCAL_CHANGE, e.syncRequests.last())
            // The same answer again writes nothing new.
            val version = e.obj(id)!!.localVersion
            assertEquals(ChangeResult.Saved(null), e.service.answerInvitation(e.ref(id), InvitationAnswer.ACCEPT))
            assertEquals(version, e.obj(id)!!.localVersion)
            // A new answer replaces it, the queue keeps one PUT.
            e.service.answerInvitation(e.ref(id), InvitationAnswer.DECLINE)
            assertContains(e.text(id), "PARTSTAT=DECLINED;RSVP=TRUE:mailto:me@example.org")
            assertEquals(1, e.queue().size)
        }
    }

    @Test
    fun `TN-03 the answer of a series goes to the master and its overrides`() = runTest {
        withEvents { e ->
            val id = e.server(seriesInvitation)
            assertEquals(ChangeResult.Saved(null), e.service.answerInvitation(e.ref(id, SECOND), InvitationAnswer.MAYBE))
            assertEquals(2, Regex("PARTSTAT=TENTATIVE:mailto:me@example.org").findAll(e.text(id)).count())
        }
    }

    @Test
    fun `TN-04 editing and deleting an invitation stay refused after an answer`() = runTest {
        withEvents { e ->
            val id = e.server(invitationIcs)
            e.service.answerInvitation(e.ref(id), InvitationAnswer.ACCEPT)
            assertNull(e.service.fieldsForEdit(e.ref(id), SeriesScope.ALL))
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.deleteEvent(e.ref(id), SeriesScope.ALL))
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.updateEvent(e.ref(id), SeriesScope.ALL, e.fields(title = "x")))
        }
    }

    @Test
    fun `TN-03 guards - own event, imported invitation, read-only calendar, no address`() = runTest {
        withEvents { e ->
            val own = e.server(singleIcs("own-4", "ORGANIZER:mailto:me@example.org", "ATTENDEE:mailto:jan@example.org"))
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.answerInvitation(e.ref(own), InvitationAnswer.ACCEPT))

            val imported = e.store.insertLocalObject(e.work, "/cal/imported.ics", "inv-1", invitationIcs, ObjectDerived(), e.clock.now(), suppressScheduling = true)
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.answerInvitation(e.ref(imported), InvitationAnswer.ACCEPT))

            val shared = e.readOnlyCalendar("shared")
            val foreign = e.server(invitationIcs.replace("UID:inv-1", "UID:inv-2"), shared)
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.answerInvitation(e.ref(foreign), InvitationAnswer.ACCEPT))

            e.account()
            val unknown = e.server(invitationIcs.replace("UID:inv-1", "UID:inv-3"))
            assertEquals(ChangeResult.Rejected(ChangeRejection.READ_ONLY), e.service.answerInvitation(e.ref(unknown), InvitationAnswer.ACCEPT))
            assertContains(e.text(unknown), "PARTSTAT=NEEDS-ACTION;RSVP=TRUE:mailto:me@example.org")
        }
    }

    @Test
    fun `TN-03 an imported invitation is shown without answer buttons`() = runTest {
        withOccQueries { e, queries ->
            val imported = e.store.insertLocalObject(e.work, "/cal/imported.ics", "inv-1", invitationIcs, ObjectDerived(), e.clock.now(), suppressScheduling = true)
            val detail = assertNotNull(queries.detail(e.ref(imported)))
            assertTrue(detail.isInvitation)
            assertFalse(detail.canAnswer)
        }
    }

    /** The event env with the detail queries over the same database. */
    private inline fun withOccQueries(block: (EventEnv, EventQueries) -> Unit) = withEvents { e ->
        val materializer = de.lulurobb.nckalender.core.occurrence.OccurrenceMaterializer(e.db, e.clock, e.reader, e.resolver) { e.store.objectContent(it) }
        block(e, EventQueries(e.store, materializer, e.reader, e.clock))
    }
}
