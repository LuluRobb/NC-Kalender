package de.lulurobb.nckalender.ui.form

import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.event.ChangeRejection
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.event.RecurrenceInfo
import de.lulurobb.nckalender.model.event.RecurrenceSpec
import de.lulurobb.nckalender.model.event.ReminderSpec
import de.lulurobb.nckalender.model.event.SeriesScope
import de.lulurobb.nckalender.model.event.UndoToken
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class FormModelTest {

    private class Env(
        val platform: FakeAppPlatform,
        val messages: AppMessages,
        val effects: MutableList<FormEffect>,
        val model: FormModel,
    ) {
        val state: FormState get() = model.state.value
    }

    private fun withForm(
        target: FormTarget,
        setup: FakeAppPlatform.() -> Unit = {},
        block: suspend TestScope.(Env) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val platform = testPlatform().apply(setup)
        val messages = AppMessages()
        val model = FormModel(platform, backgroundScope, eventTime(), messages, target)
        val effects = mutableListOf<FormEffect>()
        backgroundScope.launch { model.effects.toList(effects) }
        advanceUntilIdle()
        block(Env(platform, messages, effects, model))
    }

    private fun existing(detail: de.lulurobb.nckalender.model.event.EventDetail = detailOf()): FakeAppPlatform.() -> Unit = {
        details.value = mapOf(detail.ref to detail)
        occurrenceList.value = emptyList()
    }

    private val editAll = FormTarget.Edit(EVENT_REF, SeriesScope.ALL)

    // ---- New event ----

    @Test
    fun `a new form starts at the next full hour with the default duration and the default reminder`() = withForm(FormTarget.New()) { env ->
        val state = env.state
        assertTrue(state.loaded)
        assertTrue(state.isNew)
        assertFalse(state.allDay)
        assertEquals(date(2026, 12, 9), state.startDate)
        assertEquals(LocalTime.of(11, 0), state.startTime)
        assertEquals(LocalTime.of(12, 0), state.endTime)
        assertEquals(listOf<ReminderSpec>(ReminderSpec.BeforeStart(15)), state.reminders)
        assertEquals(RecurrenceState(), state.recurrence)
        assertFalse(state.dirty)
    }

    @Test
    fun `a form for a given start and end uses them`() = withForm(
        FormTarget.New(LocalDateTime.of(2026, 12, 11, 8, 30), LocalDateTime.of(2026, 12, 11, 9, 15)),
    ) { env ->
        assertEquals(date(2026, 12, 11), env.state.startDate)
        assertEquals(LocalTime.of(8, 30), env.state.startTime)
        assertEquals(LocalTime.of(9, 15), env.state.endTime)
    }

    @Test
    fun `the default reminder follows the settings`() = withForm(
        FormTarget.New(),
        setup = { updateSettings { it.copy(defaultTimedReminder = DefaultTimedReminder.HOUR_1) } },
    ) { env ->
        assertEquals(listOf<ReminderSpec>(ReminderSpec.BeforeStart(60)), env.state.reminders)
    }

    @Test
    fun `no default reminder when the settings say none`() = withForm(
        FormTarget.New(),
        setup = { updateSettings { it.copy(defaultTimedReminder = DefaultTimedReminder.NONE) } },
    ) { env ->
        assertEquals(emptyList(), env.state.reminders)
    }

    @Test
    fun `an all-day form starts with the all-day default reminder`() = withForm(
        FormTarget.New(LocalDateTime.of(2026, 12, 12, 0, 0), null, allDay = true),
    ) { env ->
        assertTrue(env.state.allDay)
        assertEquals(listOf<ReminderSpec>(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0))), env.state.reminders)
    }

    @Test
    fun `switching all-day swaps the default reminder while the user has not touched the reminders`() = withForm(FormTarget.New()) { env ->
        env.model.setAllDay(true)
        assertEquals(listOf<ReminderSpec>(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0))), env.state.reminders)
        env.model.setAllDay(false)
        assertEquals(listOf<ReminderSpec>(ReminderSpec.BeforeStart(15)), env.state.reminders)
    }

    @Test
    fun `switching all-day uses the all-day setting`() = withForm(
        FormTarget.New(),
        setup = { updateSettings { it.copy(defaultAllDayReminder = DefaultAllDayReminder.SAME_DAY_9) } },
    ) { env ->
        env.model.setAllDay(true)
        assertEquals(listOf<ReminderSpec>(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0))), env.state.reminders)
    }

    @Test
    fun `switching all-day after the user changed the reminders converts them and adds no default`() = withForm(FormTarget.New()) { env ->
        env.model.addReminder(ReminderSpec.BeforeStart(2880))
        env.model.setAllDay(true)
        assertEquals(listOf<ReminderSpec>(ReminderSpec.AllDayAt(0, LocalTime.of(9, 0)), ReminderSpec.AllDayAt(2, LocalTime.of(9, 0))), env.state.reminders)
        env.model.setAllDay(false)
        assertEquals(listOf<ReminderSpec>(ReminderSpec.BeforeStart(0), ReminderSpec.BeforeStart(2880)), env.state.reminders)
    }

    @Test
    fun `an all-day switch keeps the kept alarms and converts the other reminders to the nearest kind`() = withForm(
        editAll,
        setup = existing(detailOf(reminders = listOf(ReminderSpec.Kept("k1", true), ReminderSpec.BeforeStart(15), ReminderSpec.Kept("k2", false)))),
    ) { env ->
        env.model.setAllDay(true)
        assertEquals(listOf(ReminderSpec.Kept("k1", true), ReminderSpec.AllDayAt(0, LocalTime.of(9, 0)), ReminderSpec.Kept("k2", false)), env.state.reminders)
        env.model.setAllDay(false)
        assertEquals(listOf(ReminderSpec.Kept("k1", true), ReminderSpec.BeforeStart(0), ReminderSpec.Kept("k2", false)), env.state.reminders)
    }

    @Test
    fun `converting reminders of an existing event loses nothing and merges duplicates`() = withForm(
        editAll,
        setup = existing(detailOf(reminders = listOf(ReminderSpec.BeforeStart(1440), ReminderSpec.BeforeStart(2880), ReminderSpec.BeforeStart(1500)))),
    ) { env ->
        env.model.setAllDay(true)
        assertEquals(listOf(ReminderSpec.AllDayAt(1, LocalTime.of(9, 0)), ReminderSpec.AllDayAt(2, LocalTime.of(9, 0))), env.state.reminders)
        env.model.setAllDay(false)
        assertEquals(listOf(ReminderSpec.BeforeStart(1440), ReminderSpec.BeforeStart(2880)), env.state.reminders)
    }

    @Test
    fun `the all-day switch remembers the times for a switch back`() = withForm(FormTarget.New(LocalDateTime.of(2026, 12, 11, 8, 30), LocalDateTime.of(2026, 12, 11, 9, 15))) { env ->
        env.model.setAllDay(true)
        assertEquals(date(2026, 12, 11), env.state.endDate)
        env.model.setAllDay(false)
        assertEquals(LocalTime.of(8, 30), env.state.startTime)
        assertEquals(LocalTime.of(9, 15), env.state.endTime)
        assertEquals(date(2026, 12, 11), env.state.endDate)
    }

    @Test
    fun `an all-day event switched to timed starts at nine and lasts the default duration`() = withForm(
        FormTarget.New(LocalDateTime.of(2026, 12, 11, 0, 0), null, allDay = true),
    ) { env ->
        env.model.setAllDay(false)
        assertEquals(LocalTime.of(9, 0), env.state.startTime)
        assertEquals(LocalTime.of(10, 0), env.state.endTime)
        assertEquals(date(2026, 12, 11), env.state.endDate)
    }

    @Test
    fun `a multi-day all-day event switched to timed lasts the default duration on its first day`() = withForm(
        FormTarget.New(LocalDateTime.of(2026, 12, 11, 0, 0), LocalDateTime.of(2026, 12, 13, 0, 0), allDay = true),
    ) { env ->
        assertEquals(date(2026, 12, 13), env.state.endDate)
        env.model.setAllDay(false)
        assertEquals(date(2026, 12, 11), env.state.endDate)
        assertEquals(LocalTime.of(9, 0), env.state.startTime)
        assertEquals(LocalTime.of(10, 0), env.state.endTime)
    }

    @Test
    fun `a timed event ending at midnight becomes an all-day event of the day before`() = withForm(
        FormTarget.New(LocalDateTime.of(2026, 12, 11, 20, 0), LocalDateTime.of(2026, 12, 12, 0, 0)),
    ) { env ->
        env.model.setAllDay(true)
        assertEquals(date(2026, 12, 11), env.state.startDate)
        assertEquals(date(2026, 12, 11), env.state.endDate)
    }

    // ---- Calendar chips ----

    @Test
    fun `only writable visible calendars that take events are offered`() = withForm(FormTarget.New()) { env ->
        assertEquals(listOf(OWN, SHARED), env.state.calendars.map { it.id })
    }

    @Test
    fun `a hidden calendar stays selectable only as the current calendar of an edited event`() = withForm(
        editAll,
        setup = existing(detailOf(calendar = HIDDEN)),
    ) { env ->
        assertEquals(listOf(OWN, SHARED, HIDDEN), env.state.calendars.map { it.id })
        assertEquals(HIDDEN, env.state.calendarId)
    }

    @Test
    fun `choosing a calendar changes it and marks the form changed`() = withForm(FormTarget.New()) { env ->
        env.model.setCalendar(SHARED)
        assertEquals(SHARED, env.state.calendarId)
        assertTrue(env.state.dirty)
    }

    @Test
    fun `the reminder hint of shared calendars shows only for a shared calendar`() = withForm(FormTarget.New()) { env ->
        assertFalse(env.state.sharedCalendarHint)
        env.model.setCalendar(SHARED)
        assertTrue(env.state.sharedCalendarHint)
        env.model.setCalendar(OWN)
        assertFalse(env.state.sharedCalendarHint)
    }

    @Test
    fun `the current calendar of an event stays on offer even if it only allows changes`() = withForm(
        editAll,
        setup = {
            existing(detailOf(calendar = READ_ONLY))()
            calendars.value = calendars.value.map { if (it.id == READ_ONLY) it.copy(rights = it.rights.copy(canModify = true)) else it }
        },
    ) { env ->
        assertTrue(READ_ONLY in env.state.calendars.map { it.id })
    }

    // ---- Time ----

    @Test
    fun `moving the start moves the end and keeps the duration`() = withForm(editAll, setup = existing()) { env ->
        env.model.setStartTime(LocalTime.of(16, 30))
        assertEquals(LocalTime.of(16, 30), env.state.startTime)
        assertEquals(LocalTime.of(17, 30), env.state.endTime)
        env.model.setStartDate(date(2026, 12, 12))
        assertEquals(date(2026, 12, 12), env.state.endDate)
        assertEquals(LocalTime.of(17, 30), env.state.endTime)
    }

    @Test
    fun `an end before the start shows an error only after the first save and blocks saving`() = withForm(editAll, setup = existing()) { env ->
        env.model.setEndTime(LocalTime.of(13, 0))
        assertNull(env.state.error)
        env.model.save()
        assertEquals(FormError.END_BEFORE_START, env.state.error)
        assertEquals(emptyList(), env.platform.updatedEvents)
        assertTrue(env.effects.isEmpty())
        env.model.setEndTime(LocalTime.of(15, 0))
        assertNull(env.state.error)
    }

    @Test
    fun `an end equal to the start is an error unless the event was zero-length`() {
        val same = instantOf(2026, 12, 10, 14, 0)
        withForm(editAll, setup = existing(detailOf())) { env ->
            env.model.setEndTime(LocalTime.of(14, 0))
            env.model.save()
            assertEquals(FormError.END_NOT_AFTER_START, env.state.error)
            assertEquals(emptyList(), env.platform.updatedEvents)
        }
        withForm(editAll, setup = existing(detailOf(time = EventTime.Timed(same, same, "Europe/Berlin")))) { env ->
            env.model.setTitle("x")
            env.model.save()
            assertNull(env.state.error)
            assertEquals(1, env.platform.updatedEvents.size)
        }
        withForm(FormTarget.New()) { env ->
            env.model.setEndTime(LocalTime.of(11, 0))
            env.model.save()
            assertEquals(FormError.END_NOT_AFTER_START, env.state.error)
        }
    }

    @Test
    fun `the end rule compares instants so a DST overlap with equal local times is fine`() {
        // 25 October 2026: 02:30 happens twice in Berlin (00:30Z is CEST, 01:30Z is CET).
        val start = java.time.Instant.parse("2026-10-25T00:30:00Z")
        val end = java.time.Instant.parse("2026-10-25T01:30:00Z")
        withForm(editAll, setup = existing(detailOf(time = EventTime.Timed(start, end, "Europe/Berlin")))) { env ->
            assertEquals(env.state.startTime, env.state.endTime)
            env.model.setTitle("x")
            env.model.save()
            assertNull(env.state.error)
            val saved = env.platform.updatedEvents.single().third.time as EventTime.Timed
            // The untouched fields keep the original instants, not the first 02:30 twice.
            assertEquals(start, saved.start)
            assertEquals(end, saved.end)
        }
    }

    @Test
    fun `a refusal of the end by the service shows the error until a time field changes`() = withForm(editAll, setup = existing()) { env ->
        env.platform.rejectChanges(ChangeRejection.END_BEFORE_START)
        env.model.setTitle("x")
        env.model.save()
        assertNotNull(env.state.error)
        env.model.setEndTime(LocalTime.of(16, 0))
        assertNull(env.state.error)
    }

    @Test
    fun `an all-day end before the start is an error too`() = withForm(FormTarget.New(LocalDateTime.of(2026, 12, 11, 0, 0), null, allDay = true)) { env ->
        env.model.setEndDate(date(2026, 12, 10))
        env.model.save()
        assertEquals(FormError.END_BEFORE_START, env.state.error)
        assertEquals(emptyList(), env.platform.createdEvents)
    }

    // ---- Reminders ----

    @Test
    fun `the sheet offers presets of the event kind that are not in the form yet`() = withForm(FormTarget.New()) { env ->
        val timed = env.model.reminderOptions()
        assertTrue(ReminderSpec.BeforeStart(15) !in timed)
        assertTrue(ReminderSpec.BeforeStart(30) in timed)
        assertTrue(timed.all { it is ReminderSpec.BeforeStart })
        env.model.setAllDay(true)
        val allDay = env.model.reminderOptions()
        assertTrue(allDay.isNotEmpty() && allDay.all { it is ReminderSpec.AllDayAt })
        assertTrue(ReminderSpec.AllDayAt(1, LocalTime.of(18, 0)) !in allDay)
    }

    @Test
    fun `kept alarms show as chips when visible and stay hidden otherwise but are saved`() = withForm(
        editAll,
        setup = existing(detailOf(reminders = listOf(ReminderSpec.Kept("silent", false), ReminderSpec.BeforeStart(10), ReminderSpec.Kept("loud", true)))),
    ) { env ->
        assertEquals(listOf(1, 2), env.state.reminderChips.map { it.index })
        assertEquals(ReminderSpec.Kept("loud", true), env.state.reminderChips.last().spec)
        env.model.removeReminder(env.state.reminderChips.last().index)
        assertEquals(listOf(ReminderSpec.Kept("silent", false), ReminderSpec.BeforeStart(10)), env.state.reminders)
        env.model.save()
        val saved = env.platform.updatedEvents.single().third
        assertEquals(listOf(ReminderSpec.Kept("silent", false), ReminderSpec.BeforeStart(10)), saved.reminders)
    }

    @Test
    fun `adding a reminder twice adds it once`() = withForm(FormTarget.New()) { env ->
        env.model.addReminder(ReminderSpec.BeforeStart(30))
        env.model.addReminder(ReminderSpec.BeforeStart(30))
        assertEquals(listOf(ReminderSpec.BeforeStart(15), ReminderSpec.BeforeStart(30)), env.state.reminders)
    }

    // ---- Dirty ----

    @Test
    fun `the form is dirty only while its values differ from the start`() = withForm(FormTarget.New()) { env ->
        assertFalse(env.state.dirty)
        env.model.setTitle("T")
        assertTrue(env.state.dirty)
        env.model.setTitle("")
        assertFalse(env.state.dirty)
        env.model.removeReminder(0)
        assertTrue(env.state.dirty)
        env.model.addReminder(ReminderSpec.BeforeStart(15))
        assertFalse(env.state.dirty)
        env.model.recurrence.setFrequency(Frequency.DAILY)
        assertTrue(env.state.dirty)
    }

    @Test
    fun `an unchanged edit form is not dirty and a changed location is`() = withForm(editAll, setup = existing()) { env ->
        assertFalse(env.state.dirty)
        env.model.setLocation("Anderswo")
        assertTrue(env.state.dirty)
    }

    // ---- Saving a new event ----

    @Test
    fun `saving a new event creates it, posts the message and ends the form`() = withForm(FormTarget.New()) { env ->
        env.model.setTitle("  Zahnarzt  ")
        env.model.setLocation("   ")
        env.model.setDescription("Kontrolle")
        env.model.save()
        val fields = env.platform.createdEvents.single()
        assertEquals("Zahnarzt", fields.title)
        assertNull(fields.location)
        assertEquals("Kontrolle", fields.description)
        assertEquals(OWN, fields.calendarId)
        assertEquals(RecurrenceChoice.None, fields.recurrence)
        val time = assertIs<EventTime.Timed>(fields.time)
        assertEquals(instantOf(2026, 12, 9, 11, 0), time.start)
        assertEquals(instantOf(2026, 12, 9, 12, 0), time.end)
        assertEquals(UiMessage.EventCreated, env.messages.message.value)
        assertEquals(listOf<FormEffect>(FormEffect.Saved), env.effects)
    }

    @Test
    fun `a change of an event in a hidden calendar says changed`() = withForm(editAll, setup = existing(detailOf(calendar = HIDDEN))) { env ->
        env.model.setTitle("x")
        env.model.save()
        assertIs<UiMessage.EventChanged>(env.messages.message.value)
    }

    @Test
    fun `a new all-day event is saved as all-day with its last day`() = withForm(FormTarget.New(LocalDateTime.of(2026, 12, 11, 0, 0), null, allDay = true)) { env ->
        env.model.setEndDate(date(2026, 12, 13))
        env.model.save()
        assertEquals(EventTime.AllDay(date(2026, 12, 11), date(2026, 12, 13)), env.platform.createdEvents.single().time)
    }

    @Test
    fun `a new event with a recurrence is saved with it`() = withForm(FormTarget.New()) { env ->
        env.model.recurrence.setFrequency(Frequency.WEEKLY)
        env.model.recurrence.setInterval(2)
        env.model.save()
        val choice = assertIs<RecurrenceChoice.Set>(env.platform.createdEvents.single().recurrence)
        assertEquals(Frequency.WEEKLY, choice.spec.frequency)
        assertEquals(2, choice.spec.interval)
        assertEquals(setOf(DayOfWeek.WEDNESDAY), choice.spec.weekdays)
    }

    @Test
    fun `a refused save keeps the form open and posts the reason`() = withForm(FormTarget.New()) { env ->
        env.platform.rejectChanges(ChangeRejection.READ_ONLY)
        env.model.save()
        assertEquals(UiMessage.ChangeRejected(ChangeRejection.READ_ONLY), env.messages.message.value)
        assertTrue(env.effects.isEmpty())
        assertFalse(env.state.saving)
        env.platform.changeResult = null
        env.model.save()
        assertEquals(listOf<FormEffect>(FormEffect.Saved), env.effects)
    }

    @Test
    fun `a double tap on save saves once`() = withForm(FormTarget.New()) { env ->
        env.model.save()
        env.model.save()
        assertEquals(1, env.platform.createdEvents.size)
    }

    // ---- Editing ----

    @Test
    fun `an edit form shows the event and saves a change with undo`() = withForm(editAll, setup = existing()) { env ->
        val state = env.state
        assertFalse(state.isNew)
        assertEquals("Teamrunde", state.title)
        assertEquals(LocalTime.of(14, 0), state.startTime)
        assertEquals("Beispielstraße 1", state.location)
        env.model.setTitle("Teamrunde neu")
        env.model.save()
        val (ref, scope, fields) = env.platform.updatedEvents.single()
        assertEquals(EVENT_REF, ref)
        assertEquals(SeriesScope.ALL, scope)
        assertEquals("Teamrunde neu", fields.title)
        assertEquals(RecurrenceChoice.Unchanged, fields.recurrence)
        val message = assertIs<UiMessage.EventChanged>(env.messages.message.value)
        assertEquals(UndoToken(1), message.undo)
    }

    @Test
    fun `saving an unchanged edit form just closes without a call or a snackbar`() = withForm(editAll, setup = existing()) { env ->
        env.model.save()
        assertEquals(emptyList(), env.platform.updatedEvents)
        assertNull(env.messages.message.value)
        assertEquals(listOf<FormEffect>(FormEffect.Saved), env.effects)
    }

    @Test
    fun `text the user did not touch is handed back as it was`() = withForm(
        editAll,
        setup = existing(detailOf(title = "  Teamrunde ", description = " Notiz\n", location = " Raum ")),
    ) { env ->
        env.model.setLocation("Raum 2")
        env.model.save()
        val saved = env.platform.updatedEvents.single().third
        assertEquals("  Teamrunde ", saved.title)
        assertEquals(" Notiz\n", saved.description)
        assertEquals("Raum 2", saved.location)
    }

    @Test
    fun `dates of all events of a series with a custom rule are locked`() = withForm(
        editAll,
        setup = existing(detailOf(recurrence = RecurrenceInfo.Custom("FREQ=DAILY;BYHOUR=9,17"))),
    ) { env ->
        assertTrue(env.state.datesLocked)
        env.model.setStartDate(date(2026, 12, 20))
        env.model.setEndDate(date(2026, 12, 21))
        assertEquals(date(2026, 12, 10), env.state.startDate)
        assertEquals(date(2026, 12, 10), env.state.endDate)
        env.model.setStartTime(LocalTime.of(15, 0))
        assertEquals(LocalTime.of(15, 0), env.state.startTime)
        env.model.recurrence.setFrequency(Frequency.DAILY)
        assertFalse(env.state.datesLocked)
    }

    @Test
    fun `only this event and following of a custom rule keep their dates editable`() {
        for (scope in listOf(SeriesScope.THIS, SeriesScope.THIS_AND_FOLLOWING)) {
            withForm(
                FormTarget.Edit(EVENT_REF, scope),
                setup = existing(detailOf(recurrence = RecurrenceInfo.Custom("FREQ=DAILY;BYHOUR=9,17"))),
            ) { env -> assertFalse(env.state.datesLocked) }
        }
    }

    @Test
    fun `a save outlives the form that started it`() = runTest(UnconfinedTestDispatcher()) {
        val platform = testPlatform()
        val messages = AppMessages()
        val formJob = kotlinx.coroutines.SupervisorJob()
        val formScope = kotlinx.coroutines.CoroutineScope(coroutineContext + formJob)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val slow = object : de.lulurobb.nckalender.state.AppPlatform by platform {
            override suspend fun createEvent(fields: EventFields): de.lulurobb.nckalender.model.event.ChangeResult {
                gate.await()
                return platform.createEvent(fields)
            }
        }
        val model = FormModel(slow, formScope, eventTime(), messages, FormTarget.New(), saveScope = backgroundScope)
        advanceUntilIdle()
        model.save()
        formJob.cancel()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(UiMessage.EventCreated, messages.message.value)
    }

    @Test
    fun `an event keeps its time zone when it is saved`() = withForm(
        editAll,
        setup = existing(detailOf(time = EventTime.Timed(instantOf(2026, 12, 10, 14, 0), instantOf(2026, 12, 10, 15, 0), "America/New_York"))),
    ) { env ->
        env.model.setTitle("x")
        env.model.save()
        assertEquals("America/New_York", (env.platform.updatedEvents.single().third.time as EventTime.Timed).zoneId)
    }

    @Test
    fun `a floating event stays floating`() = withForm(
        editAll,
        setup = existing(detailOf(time = EventTime.Timed(instantOf(2026, 12, 10, 14, 0), instantOf(2026, 12, 10, 15, 0), null))),
    ) { env ->
        env.model.setTitle("x")
        env.model.save()
        assertNull((env.platform.updatedEvents.single().third.time as EventTime.Timed).zoneId)
    }

    @Test
    fun `an edit form of an event that is gone shows not found`() = withForm(editAll) { env ->
        assertTrue(env.state.notFound)
        env.model.save()
        assertEquals(emptyList(), env.platform.updatedEvents)
        assertFalse(env.state.dirty)
    }

    // ---- Only this event of a series ----

    private val seriesDetail = detailOf(
        calendar = SHARED,
        recurrence = RecurrenceInfo.Representable(RecurrenceSpec(Frequency.WEEKLY, weekdays = setOf(DayOfWeek.THURSDAY))),
    )

    @Test
    fun `only this event locks the calendar and the recurrence`() = withForm(
        FormTarget.Edit(EVENT_REF, SeriesScope.THIS),
        setup = existing(seriesDetail),
    ) { env ->
        assertTrue(env.state.calendarLocked)
        assertTrue(env.state.recurrenceLocked)
        env.model.setCalendar(OWN)
        assertEquals(SHARED, env.state.calendarId)
        env.model.recurrence.setFrequency(Frequency.DAILY)
        env.model.setTitle("Nur heute")
        env.model.save()
        val (_, scope, fields) = env.platform.updatedEvents.single()
        assertEquals(SeriesScope.THIS, scope)
        assertEquals(SHARED, fields.calendarId)
        assertEquals(RecurrenceChoice.Unchanged, fields.recurrence)
        assertFalse(env.state.removesSeries)
    }

    @Test
    fun `all events of a series can change calendar and recurrence`() = withForm(
        FormTarget.Edit(EVENT_REF, SeriesScope.ALL),
        setup = existing(seriesDetail),
    ) { env ->
        assertFalse(env.state.calendarLocked)
        assertFalse(env.state.recurrenceLocked)
        env.model.setCalendar(OWN)
        assertEquals(OWN, env.state.calendarId)
    }

    // ---- Recurrence of an existing event ----

    @Test
    fun `an untouched recurrence is saved as unchanged`() = withForm(FormTarget.Edit(EVENT_REF, SeriesScope.ALL), setup = existing(seriesDetail)) { env ->
        assertEquals(Frequency.WEEKLY, env.state.recurrence.frequency)
        env.model.setTitle("x")
        env.model.save()
        assertEquals(RecurrenceChoice.Unchanged, env.platform.updatedEvents.single().third.recurrence)
    }

    @Test
    fun `a custom rule is shown as custom and kept unless the user sets a new rule`() = withForm(
        editAll,
        setup = existing(detailOf(recurrence = RecurrenceInfo.Custom("FREQ=YEARLY;BYMONTH=2;BYDAY=-1MO"))),
    ) { env ->
        assertTrue(env.state.recurrence.isCustom)
        assertFalse(env.state.removesSeries)
        env.model.setTitle("x")
        env.model.save()
        assertEquals(RecurrenceChoice.Unchanged, env.platform.updatedEvents.single().third.recurrence)
    }

    @Test
    fun `a new rule replaces a custom rule`() = withForm(
        editAll,
        setup = existing(detailOf(recurrence = RecurrenceInfo.Custom("FREQ=YEARLY;BYMONTH=2;BYDAY=-1MO"))),
    ) { env ->
        env.model.recurrence.setFrequency(Frequency.MONTHLY)
        assertFalse(env.state.recurrence.isCustom)
        env.model.save()
        val choice = assertIs<RecurrenceChoice.Set>(env.platform.updatedEvents.single().third.recurrence)
        assertEquals(Frequency.MONTHLY, choice.spec.frequency)
    }

    @Test
    fun `choosing never on a series removes it and warns before saving`() = withForm(FormTarget.Edit(EVENT_REF, SeriesScope.ALL), setup = existing(seriesDetail)) { env ->
        assertFalse(env.state.removesSeries)
        env.model.recurrence.setFrequency(null)
        assertTrue(env.state.removesSeries)
        env.model.save()
        assertEquals(RecurrenceChoice.None, env.platform.updatedEvents.single().third.recurrence)
    }

    @Test
    fun `choosing never on an event without recurrence warns about nothing`() = withForm(editAll, setup = existing()) { env ->
        env.model.recurrence.setFrequency(Frequency.DAILY)
        env.model.recurrence.setFrequency(null)
        assertFalse(env.state.removesSeries)
        assertFalse(env.state.dirty)
    }

    // ---- Start of the form follows the recurrence ----

    @Test
    fun `moving the start moves the weekday of a weekly rule that followed it`() = withForm(FormTarget.New()) { env ->
        env.model.recurrence.setFrequency(Frequency.WEEKLY)
        assertEquals(setOf(DayOfWeek.WEDNESDAY), env.state.recurrence.weekdays)
        env.model.setStartDate(date(2026, 12, 11))
        assertEquals(setOf(DayOfWeek.FRIDAY), env.state.recurrence.weekdays)
    }

    @Test
    fun `a prefilled form starts from its fields and counts the recurrence as set`() = withForm(
        FormTarget.New(
            prefill = EventFields(
                title = "Import",
                time = TIMED_EVENT,
                calendarId = SHARED,
                description = null,
                location = null,
                reminders = emptyList(),
                recurrence = RecurrenceChoice.Set(RecurrenceSpec(Frequency.DAILY)),
            ),
        ),
    ) { env ->
        assertEquals("Import", env.state.title)
        assertEquals(SHARED, env.state.calendarId)
        // No reminder in the prefill: the default of the settings applies (IM-03, 8.7).
        assertEquals(listOf<ReminderSpec>(ReminderSpec.BeforeStart(15)), env.state.reminders)
        assertEquals(Frequency.DAILY, env.state.recurrence.frequency)
        env.model.save()
        assertIs<RecurrenceChoice.Set>(env.platform.createdEvents.single().recurrence)
    }

    @Test
    fun `TE-03 a picked location replaces the text, is trimmed and marks the form as changed`() = withForm(FormTarget.New()) { env ->
        env.model.setLocation("Rathaus")
        env.model.applyPickedLocation("  Rathausplatz 1, 12345 Musterstadt  ")
        assertEquals("Rathausplatz 1, 12345 Musterstadt", env.state.location)
        assertTrue(env.state.dirty)
    }

    @Test
    fun `TE-03 a picked location on an unchanged edit form makes it dirty`() = withForm(editAll, setup = existing()) { env ->
        assertFalse(env.state.dirty)
        env.model.applyPickedLocation("Marktplatz 3")
        assertEquals("Marktplatz 3", env.state.location)
        assertTrue(env.state.dirty)
    }

    @Test
    fun `TE-03 a picked location closes the suggestion list`() = withForm(FormTarget.New(), setup = existing()) { env ->
        env.model.setLocation("Bei")
        advanceUntilIdle()
        assertTrue(env.state.locationSuggestions.isNotEmpty())
        env.model.applyPickedLocation("Marktplatz 3")
        assertTrue(env.state.locationSuggestions.isEmpty())
    }

    @Test
    fun `TE-03 a late suggestion result does not reopen the list after a picked location`() = runTest(UnconfinedTestDispatcher()) {
        val base = testPlatform()
        val gate = kotlinx.coroutines.CompletableDeferred<List<String>>()
        val slow = object : de.lulurobb.nckalender.state.AppPlatform by base {
            override suspend fun locationSuggestions(input: String): List<String> = gate.await()
        }
        val model = FormModel(slow, backgroundScope, eventTime(), AppMessages(), FormTarget.New())
        advanceUntilIdle()
        model.setLocation("Rat")
        model.applyPickedLocation("Marktplatz 3")
        gate.complete(listOf("Rathaus"))
        advanceUntilIdle()
        assertTrue(model.state.value.locationSuggestions.isEmpty())
        assertEquals("Marktplatz 3", model.state.value.location)
    }

    @Test
    fun `TE-03 a blank picked location is ignored`() = withForm(FormTarget.New()) { env ->
        env.model.setLocation("Rathaus")
        env.model.applyPickedLocation("   ")
        env.model.applyPickedLocation("")
        assertEquals("Rathaus", env.state.location)
    }

    @Test
    fun `TE-03 a picked location is refused while saving`() = runTest(UnconfinedTestDispatcher()) {
        val base = testPlatform()
        val stuck = object : de.lulurobb.nckalender.state.AppPlatform by base {
            override suspend fun createEvent(fields: EventFields): de.lulurobb.nckalender.model.event.ChangeResult = kotlinx.coroutines.awaitCancellation()
        }
        val model = FormModel(stuck, backgroundScope, eventTime(), AppMessages(), FormTarget.New())
        advanceUntilIdle()
        model.setLocation("Rathaus")
        model.save()
        assertTrue(model.state.value.saving)
        model.applyPickedLocation("Marktplatz 3")
        assertEquals("Rathaus", model.state.value.location)
    }

    @Test
    fun `TE-03 a picked location is refused while the form is not loaded`() = runTest(UnconfinedTestDispatcher()) {
        val queued = CoroutineScope(backgroundScope.coroutineContext + StandardTestDispatcher(testScheduler))
        val model = FormModel(testPlatform(), queued, eventTime(), AppMessages(), FormTarget.New())
        assertFalse(model.state.value.loaded)
        model.applyPickedLocation("Marktplatz 3")
        advanceUntilIdle()
        assertEquals("", model.state.value.location)
    }

    @Test
    fun `TE-03 a picked location is refused for an event that is gone`() = withForm(editAll) { env ->
        assertTrue(env.state.notFound)
        env.model.applyPickedLocation("Marktplatz 3")
        assertEquals("", env.state.location)
        assertFalse(env.state.dirty)
    }

    @Test
    fun `a platform that throws on save posts a failure and keeps the form`() = withForm(FormTarget.New(), setup = { }) { env ->
        val failing = object : de.lulurobb.nckalender.state.AppPlatform by env.platform {
            override suspend fun createEvent(fields: EventFields): de.lulurobb.nckalender.model.event.ChangeResult = error("boom")
        }
        val model = FormModel(failing, backgroundScope, eventTime(), env.messages, FormTarget.New())
        advanceUntilIdle()
        model.save()
        assertEquals(UiMessage.ChangeFailed, env.messages.message.value)
        assertFalse(model.state.value.saving)
    }
}
