package de.lulurobb.nckalender.ui.detail

import de.lulurobb.nckalender.model.event.Attendee
import de.lulurobb.nckalender.model.event.AttendeeStatus
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.event.InvitationAnswer
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.form.EVENT_REF
import de.lulurobb.nckalender.ui.form.TEST_CALENDARS
import de.lulurobb.nckalender.ui.form.detailOf
import de.lulurobb.nckalender.ui.form.eventTime
import de.lulurobb.nckalender.ui.form.testPlatform
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** TN-02 to TN-04 in the detail: the attendee list, the answer buttons and their snackbar, no edit and no delete for invitations. */
@OptIn(ExperimentalCoroutinesApi::class)
class DetailInvitationTest {

    private val organizer = Attendee("jan@example.org", "Jan Beispiel", AttendeeStatus.ACCEPTED, isOrganizer = true)
    private val me = Attendee("ich@example.org", "Ich", AttendeeStatus.NEEDS_ACTION, isUser = true)

    private fun invitation(canAnswer: Boolean = true, answer: AttendeeStatus = AttendeeStatus.NEEDS_ACTION): EventDetail =
        detailOf(canEdit = false, canDelete = false, isInvitation = true).copy(
            organizerName = "Jan Beispiel",
            attendees = listOf(organizer, me.copy(status = answer)),
            canAnswer = canAnswer,
            ownAnswer = answer,
        )

    private fun withDetail(detail: EventDetail, setup: FakeAppPlatform.() -> Unit = {}, block: suspend TestScope.(DetailModel, FakeAppPlatform, AppMessages) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val platform = testPlatform().apply {
                details.value = mapOf(detail.ref to detail)
                setup()
            }
            val messages = AppMessages()
            val model = DetailModel(platform, backgroundScope, eventTime(), messages, EVENT_REF)
            advanceUntilIdle()
            block(model, platform, messages)
        }

    @Test
    fun `TN-02 TN-04 an invitation shows the attendees and the answer, but neither edit nor delete`() = withDetail(invitation()) { model, _, _ ->
        val view = model.state.value.view!!
        assertTrue(view.canAnswer)
        assertFalse(view.canEdit)
        assertFalse(view.canDelete)
        assertEquals(ReadOnlyReason.INVITATION, view.readOnly)
        assertEquals(listOf(organizer, me), view.attendees)
        assertEquals(AttendeeStatus.NEEDS_ACTION, view.ownAnswer)
    }

    @Test
    fun `TN-03 an answer goes to the platform and says it was sent`() = withDetail(invitation()) { model, platform, messages ->
        model.answer(InvitationAnswer.ACCEPT)
        advanceUntilIdle()
        assertEquals(listOf(EVENT_REF to InvitationAnswer.ACCEPT), platform.answeredInvitations)
        assertEquals(UiMessage.InvitationAnswered(queued = false), messages.slot.value?.message)
        assertEquals(AttendeeStatus.ACCEPTED, model.state.value.view!!.ownAnswer)
        // The same answer again does nothing.
        model.answer(InvitationAnswer.ACCEPT)
        advanceUntilIdle()
        assertEquals(1, platform.answeredInvitations.size)
    }

    @Test
    fun `TN-03 offline the answer waits in the queue and the snackbar says so`() =
        withDetail(invitation(), { syncOverview.value = syncOverview.value.copy(offline = true) }) { model, platform, messages ->
            model.answer(InvitationAnswer.DECLINE)
            advanceUntilIdle()
            assertEquals(UiMessage.InvitationAnswered(queued = true), messages.slot.value?.message)
            assertEquals(1, platform.syncOverview.value.pendingCount)
        }

    @Test
    fun `TN-03 a refusal is its reason, an invitation that cannot be answered offers nothing`() =
        withDetail(invitation(), { changeResult = ChangeResult.Rejected(ChangeRejection.READ_ONLY) }) { model, _, messages ->
            model.answer(InvitationAnswer.MAYBE)
            advanceUntilIdle()
            assertEquals(UiMessage.ChangeRejected(ChangeRejection.READ_ONLY), messages.slot.value?.message)
        }

    @Test
    fun `TN-03 an imported invitation keeps the read-only notice and ignores answers`() = withDetail(invitation(canAnswer = false)) { model, platform, _ ->
        assertFalse(model.state.value.view!!.canAnswer)
        model.answer(InvitationAnswer.ACCEPT)
        advanceUntilIdle()
        assertTrue(platform.answeredInvitations.isEmpty())
    }

    @Test
    fun `TN-02 an own event lists the people without answer buttons`() {
        val own = detailOf().copy(attendees = listOf(organizer.copy(isUser = true), Attendee("lea@example.org", null, AttendeeStatus.TENTATIVE)))
        val view = DetailModel.viewOf(own, TEST_CALENDARS, de.lulurobb.nckalender.ui.form.EVENT_ZONE)
        assertFalse(view.canAnswer)
        assertNull(view.readOnly)
        assertEquals(2, view.attendees.size)
    }
}
