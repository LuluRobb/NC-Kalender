package de.lulurobb.nckalender.ui.detail

import de.lulurobb.nckalender.state.ScopePurpose
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.ChangeResult
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.form.EVENT_REF
import de.lulurobb.nckalender.ui.form.EVENT_ZONE
import de.lulurobb.nckalender.ui.form.HIDDEN
import de.lulurobb.nckalender.ui.form.OWN
import de.lulurobb.nckalender.ui.form.READ_ONLY
import de.lulurobb.nckalender.ui.form.SHARED
import de.lulurobb.nckalender.ui.form.SUBSCRIPTION
import de.lulurobb.nckalender.ui.form.TEST_CALENDARS
import de.lulurobb.nckalender.ui.form.date
import de.lulurobb.nckalender.ui.form.detailOf
import de.lulurobb.nckalender.ui.form.eventTime
import de.lulurobb.nckalender.ui.form.instantOf
import de.lulurobb.nckalender.ui.form.testPlatform
import de.lulurobb.nckalender.model.event.EventDetail
import de.lulurobb.nckalender.model.ShareKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DetailModelTest {

    private class Env(
        val platform: FakeAppPlatform,
        val messages: AppMessages,
        val effects: MutableList<DetailEffect>,
        val model: DetailModel,
    ) {
        val view: DetailView get() = requireNotNull(model.state.value.view)
    }

    private fun withDetail(
        detail: EventDetail? = detailOf(),
        setup: FakeAppPlatform.() -> Unit = {},
        block: suspend TestScope.(Env) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val platform = testPlatform().apply {
            if (detail != null) details.value = mapOf(detail.ref to detail)
            setup()
        }
        val messages = AppMessages()
        val model = DetailModel(platform, backgroundScope, eventTime(), messages, EVENT_REF)
        val effects = mutableListOf<DetailEffect>()
        backgroundScope.launch { model.effects.toList(effects) }
        advanceUntilIdle()
        block(Env(platform, messages, effects, model))
    }

    private val series = detailOf(recurrence = RecurrenceInfo.Representable(RecurrenceSpec(Frequency.WEEKLY)))

    // ---- The view ----

    @Test
    fun `an event of an own calendar can be edited and deleted and has no notice`() = withDetail { env ->
        val view = env.view
        assertTrue(view.canEdit)
        assertTrue(view.canDelete)
        assertNull(view.readOnly)
        assertEquals("Teamrunde", view.title)
        assertFalse(view.isRecurring)
        assertFalse(env.model.state.value.loading)
    }

    @Test
    fun `an event of a read-only calendar offers neither edit nor delete and says why`() = withDetail(
        detailOf(calendar = READ_ONLY, canEdit = false, canDelete = false),
    ) { env ->
        assertFalse(env.view.canEdit)
        assertFalse(env.view.canDelete)
        assertEquals(ReadOnlyReason.CALENDAR, env.view.readOnly)
        assertTrue(env.view.calendar.readOnly)
    }

    @Test
    fun `an invitation is read-only even when the calendar would allow changes`() = withDetail(
        detailOf(isInvitation = true, canEdit = true, canDelete = true),
    ) { env ->
        assertFalse(env.view.canEdit)
        assertFalse(env.view.canDelete)
        assertEquals(ReadOnlyReason.INVITATION, env.view.readOnly)
        env.model.onEdit()
        env.model.onDelete()
        assertTrue(env.effects.isEmpty())
    }

    @Test
    fun `an invitation carries the name of its organizer`() = withDetail(
        detailOf(isInvitation = true).copy(organizerName = "  Anna Muster "),
    ) { env ->
        assertEquals("Anna Muster", env.view.organizerName)
        assertEquals(ReadOnlyReason.INVITATION, env.view.readOnly)
    }

    @Test
    fun `an invitation without a known organizer has no name`() = withDetail(detailOf(isInvitation = true).copy(organizerName = " ")) { env ->
        assertNull(env.view.organizerName)
    }

    @Test
    fun `an event that can be edited but not deleted shows no read-only notice`() = withDetail(detailOf(canDelete = false)) { env ->
        assertTrue(env.view.canEdit)
        assertFalse(env.view.canDelete)
        assertNull(env.view.readOnly)
    }

    @Test
    fun `conflict and rejected upload are passed on`() = withDetail(detailOf(hasConflict = true, uploadRejected = true)) { env ->
        assertTrue(env.view.hasConflict)
        assertTrue(env.view.uploadRejected)
    }

    @Test
    fun `an event that is gone has no view`() = withDetail(detail = null) { env ->
        assertNull(env.model.state.value.view)
        assertFalse(env.model.state.value.loading)
        env.model.onEdit()
        env.model.onDelete()
        assertTrue(env.effects.isEmpty())
    }

    @Test
    fun `reminders kept silently are not listed`() = withDetail(
        detailOf(reminders = listOf(ReminderSpec.Kept("mail", false), ReminderSpec.BeforeStart(10), ReminderSpec.Kept("x", true))),
    ) { env ->
        assertEquals(listOf(ReminderSpec.BeforeStart(10), ReminderSpec.Kept("x", true)), env.view.reminders)
    }

    @Test
    fun `blank location and description become null`() = withDetail(detailOf(location = "  ", description = "")) { env ->
        assertNull(env.view.location)
        assertNull(env.view.description)
    }

    @Test
    fun `times are shown in the device zone`() {
        val timed = EventTime.Timed(instantOf(2026, 12, 10, 14, 0), instantOf(2026, 12, 10, 15, 30), "America/New_York")
        assertEquals(
            TimeView.Timed(LocalDateTime.of(2026, 12, 10, 14, 0), LocalDateTime.of(2026, 12, 10, 15, 30)),
            DetailModel.timeView(timed, EVENT_ZONE),
        )
        assertEquals(
            TimeView.AllDay(date(2026, 12, 11), date(2026, 12, 13)),
            DetailModel.timeView(EventTime.AllDay(date(2026, 12, 11), date(2026, 12, 13)), EVENT_ZONE),
        )
        assertEquals(3, TimeView.AllDay(date(2026, 12, 11), date(2026, 12, 13)).days)
    }

    @Test
    fun `the calendar row names the calendar and how it reached the user`() {
        fun lineOf(calendar: de.lulurobb.nckalender.model.CalendarId) =
            DetailModel.viewOf(detailOf(calendar = calendar), TEST_CALENDARS, EVENT_ZONE).calendar
        assertEquals(CalendarRelation.OWN, lineOf(OWN).relation)
        assertEquals("Persönlich", lineOf(OWN).name)
        assertEquals(CalendarRelation.SHARED, lineOf(SHARED).relation)
        assertEquals(CalendarRelation.SUBSCRIPTION, lineOf(SUBSCRIPTION).relation)
        assertTrue(lineOf(SUBSCRIPTION).readOnly)
        val group = TEST_CALENDARS.map { if (it.id == SHARED) it.copy(shareKind = ShareKind.GROUP) else it }
        assertEquals(CalendarRelation.GROUP, DetailModel.viewOf(detailOf(calendar = SHARED), group, EVENT_ZONE).calendar.relation)
        val unknown = DetailModel.viewOf(detailOf(calendar = HIDDEN), emptyList(), EVENT_ZONE).calendar
        assertNull(unknown.name)
    }

    // ---- Edit ----

    @Test
    fun `edit of a single event opens the form for all`() = withDetail { env ->
        env.model.onEdit()
        assertEquals(listOf<DetailEffect>(DetailEffect.OpenForm(EVENT_REF, SeriesScope.ALL)), env.effects)
    }

    @Test
    fun `edit of a series asks the scope with the allowed scopes in dialog order`() = withDetail(series) { env ->
        env.model.onEdit()
        assertEquals(
            listOf<DetailEffect>(DetailEffect.AskScope(ScopePurpose.EDIT, listOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING, SeriesScope.ALL))),
            env.effects,
        )
    }

    @Test
    fun `the scope question offers only what the platform allows`() = withDetail(
        series,
        setup = { allowedScopeSet = setOf(SeriesScope.ALL, SeriesScope.THIS) },
    ) { env ->
        env.model.onEdit()
        assertEquals(listOf<DetailEffect>(DetailEffect.AskScope(ScopePurpose.EDIT, listOf(SeriesScope.THIS, SeriesScope.ALL))), env.effects)
    }

    @Test
    fun `with one allowed scope the question is skipped`() = withDetail(series, setup = { allowedScopeSet = setOf(SeriesScope.THIS) }) { env ->
        env.model.onEdit()
        assertEquals(listOf<DetailEffect>(DetailEffect.OpenForm(EVENT_REF, SeriesScope.THIS)), env.effects)
    }

    @Test
    fun `no allowed scope refuses a series`() = withDetail(series, setup = { allowedScopeSet = emptySet() }) { env ->
        env.model.onEdit()
        env.model.onDelete()
        assertTrue(env.effects.isEmpty())
        assertEquals(UiMessage.ChangeRejected(ChangeRejection.SCOPE_NOT_ALLOWED), env.messages.message.value)
    }

    @Test
    fun `the chosen scope opens the form`() = withDetail(series) { env ->
        env.model.onScopeChosen(ScopePurpose.EDIT, SeriesScope.THIS_AND_FOLLOWING)
        assertEquals(listOf<DetailEffect>(DetailEffect.OpenForm(EVENT_REF, SeriesScope.THIS_AND_FOLLOWING)), env.effects)
    }

    // ---- Delete ----

    @Test
    fun `delete of a single event asks for confirmation`() = withDetail { env ->
        env.model.onDelete()
        assertEquals(listOf<DetailEffect>(DetailEffect.ConfirmDelete("Teamrunde", SeriesScope.ALL)), env.effects)
        assertEquals(emptyList(), env.platform.deletedEvents)
    }

    @Test
    fun `delete of a series asks the scope`() = withDetail(series) { env ->
        env.model.onDelete()
        val ask = assertIs<DetailEffect.AskScope>(env.effects.single())
        assertEquals(ScopePurpose.DELETE, ask.purpose)
        assertEquals(3, ask.allowed.size)
    }

    @Test
    fun `the scope question asks the platform with the purpose of the action`() = withDetail(series) { env ->
        env.model.onEdit()
        env.model.onDelete()
        assertEquals(listOf(ScopePurpose.EDIT, ScopePurpose.DELETE), env.platform.scopePurposes)
    }

    @Test
    fun `delete with one allowed scope of a series confirms for that scope`() = withDetail(
        series,
        setup = { allowedScopeSet = setOf(SeriesScope.THIS_AND_FOLLOWING) },
    ) { env ->
        env.model.onDelete()
        assertEquals(listOf<DetailEffect>(DetailEffect.ConfirmDelete("Teamrunde", SeriesScope.THIS_AND_FOLLOWING)), env.effects)
    }

    @Test
    fun `deleting passes the scope on, posts the message with undo and closes the screen`() {
        for (scope in SeriesScope.entries) {
            withDetail(series) { env ->
                env.model.onScopeChosen(ScopePurpose.DELETE, scope)
                assertEquals(listOf(EVENT_REF to scope), env.platform.deletedEvents)
                assertEquals(UiMessage.EventDeleted(UndoToken(1)), env.messages.message.value)
                assertEquals(listOf<DetailEffect>(DetailEffect.Close), env.effects)
                assertFalse(env.model.state.value.busy)
            }
        }
    }

    @Test
    fun `a refused deletion keeps the screen and posts the reason`() = withDetail { env ->
        env.platform.rejectChanges(ChangeRejection.READ_ONLY)
        env.model.delete(SeriesScope.ALL)
        assertEquals(UiMessage.ChangeRejected(ChangeRejection.READ_ONLY), env.messages.message.value)
        assertTrue(env.effects.isEmpty())
        assertFalse(env.model.state.value.busy)
    }

    @Test
    fun `a platform that throws on delete posts a failure and keeps the screen`() = runTest(UnconfinedTestDispatcher()) {
        val fake = testPlatform().apply { details.value = mapOf(EVENT_REF to detailOf()) }
        val failing = object : AppPlatform by fake {
            override suspend fun deleteEvent(ref: de.lulurobb.nckalender.model.OccurrenceRef, scope: SeriesScope): ChangeResult = error("boom")
        }
        val messages = AppMessages()
        val model = DetailModel(failing, backgroundScope, eventTime(), messages, EVENT_REF)
        val effects = mutableListOf<DetailEffect>()
        backgroundScope.launch { model.effects.toList(effects) }
        advanceUntilIdle()
        model.delete(SeriesScope.ALL)
        assertEquals(UiMessage.ChangeFailed, messages.message.value)
        assertTrue(effects.isEmpty())
        assertFalse(model.state.value.busy)
    }

    @Test
    fun `a second delete while one runs does nothing`() = runTest(UnconfinedTestDispatcher()) {
        val fake = testPlatform().apply { details.value = mapOf(EVENT_REF to detailOf()) }
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val slow = object : AppPlatform by fake {
            override suspend fun deleteEvent(ref: de.lulurobb.nckalender.model.OccurrenceRef, scope: SeriesScope): ChangeResult {
                calls++
                gate.await()
                return fake.deleteEvent(ref, scope)
            }
        }
        val model = DetailModel(slow, backgroundScope, eventTime(), AppMessages(), EVENT_REF)
        advanceUntilIdle()
        model.delete(SeriesScope.ALL)
        assertTrue(model.state.value.busy)
        model.delete(SeriesScope.ALL)
        model.onEdit()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, calls)
        assertFalse(model.state.value.busy)
    }

    @Test
    fun `undo from the snackbar brings the deleted event back`() = runTest(UnconfinedTestDispatcher()) {
        val platform = testPlatform().apply {
            account.value = de.lulurobb.nckalender.state.TEST_ACCOUNT
            details.value = mapOf(EVENT_REF to detailOf())
        }
        val controller = AppController(platform, backgroundScope, eventTime())
        val model = DetailModel(platform, backgroundScope, eventTime(), controller.messages, EVENT_REF)
        advanceUntilIdle()
        model.delete(SeriesScope.ALL)
        assertNull(platform.details.value[EVENT_REF])
        assertNull(model.state.value.view)
        val slot = assertNotNull(controller.messages.slot.value)
        assertEquals(UiMessage.EventDeleted(UndoToken(1)), slot.message)
        controller.onMessageAction(slot)
        advanceUntilIdle()
        assertEquals(listOf(UndoToken(1)), platform.undoneTokens)
        assertNotNull(platform.details.value[EVENT_REF])
        assertNotNull(model.state.value.view)
        assertEquals(UiMessage.UndoDone, controller.messages.message.value)
    }

    @Test
    fun `an undo that is too late says so`() = runTest(UnconfinedTestDispatcher()) {
        val platform = testPlatform().apply {
            account.value = de.lulurobb.nckalender.state.TEST_ACCOUNT
            details.value = mapOf(EVENT_REF to detailOf())
        }
        val controller = AppController(platform, backgroundScope, eventTime())
        val model = DetailModel(platform, backgroundScope, eventTime(), controller.messages, EVENT_REF)
        advanceUntilIdle()
        model.delete(SeriesScope.ALL)
        val slot = assertNotNull(controller.messages.slot.value)
        platform.changeResult = ChangeResult.Rejected(ChangeRejection.NOT_FOUND)
        controller.onMessageAction(slot)
        advanceUntilIdle()
        assertEquals(UiMessage.ChangeRejected(ChangeRejection.NOT_FOUND), controller.messages.message.value)
    }
}
