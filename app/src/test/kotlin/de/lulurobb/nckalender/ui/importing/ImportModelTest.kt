package de.lulurobb.nckalender.ui.importing

import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.EventFields
import de.lulurobb.nckalender.model.event.RecurrenceChoice
import de.lulurobb.nckalender.model.importing.ImportItem
import de.lulurobb.nckalender.model.importing.ImportPreview
import de.lulurobb.nckalender.model.importing.ImportProblem
import de.lulurobb.nckalender.model.importing.ImportResult
import de.lulurobb.nckalender.model.importing.ImportTarget
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.ImportSource
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.form.HIDDEN
import de.lulurobb.nckalender.ui.form.OWN
import de.lulurobb.nckalender.ui.form.READ_ONLY
import de.lulurobb.nckalender.ui.form.SHARED
import de.lulurobb.nckalender.ui.form.TEST_CALENDARS
import de.lulurobb.nckalender.ui.form.TIMED_EVENT
import de.lulurobb.nckalender.ui.form.testPlatform
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ImportModelTest {

    private fun item(index: Int, title: String, target: ImportTarget = ImportTarget.New) =
        ImportItem(index, title, TIMED_EVENT, if (index == 0) "Gleis 7" else null, target)

    private fun preview(items: List<ImportItem>, session: Long = 4, older: Int = 0, tasks: Int = 0, problem: ImportProblem? = null) =
        ImportPreview(session, "einladung.ics", items, tasks, problem, older)

    private val source = ImportSource("BEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n", "einladung.ics")

    private class Env(val platform: FakeAppPlatform, val messages: AppMessages, val model: ImportModel, val cleanup: CoroutineScope)

    private fun withModel(
        items: List<ImportItem> = listOf(item(0, "Zugfahrt")),
        configure: FakeAppPlatform.() -> Unit = {},
        src: ImportSource = source,
        block: suspend TestScope.(Env) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val platform = testPlatform().apply {
            importPreview = preview(items)
            importResult = ImportResult(created = items.size, updated = 0)
            configure()
        }
        val messages = AppMessages()
        block(Env(platform, messages, ImportModel(platform, backgroundScope, messages, src), backgroundScope))
    }

    @Test
    fun `the preview opens for the calendar of TE-15 with the counts (IM-02)`() = withModel(
        items = listOf(item(0, "Hinfahrt"), item(1, "Rückfahrt")),
    ) { env ->
        val state = env.model.state.value
        assertFalse(state.loading)
        assertNull(state.problem)
        assertEquals("einladung.ics", state.fileName)
        assertEquals(listOf("Hinfahrt", "Rückfahrt"), state.items.map { it.title })
        assertEquals(2, state.newCount)
        assertEquals(0, state.updatedCount)
        assertEquals(OWN, state.calendarId)
        val asked = env.platform.importPreviews.single()
        assertEquals(source.text, asked.first)
        assertEquals("einladung.ics", asked.second)
        assertEquals(OWN, asked.third)
        assertTrue(state.canImport)
    }

    @Test
    fun `a calendar of the form default other than the first is preselected`() = withModel(
        configure = { baseFields = fieldsFor(SHARED) },
    ) { env ->
        assertEquals(SHARED, env.model.state.value.calendarId)
        assertEquals(SHARED, env.platform.importPreviews.single().third)
    }

    @Test
    fun `a default that takes no events falls back to the first writable calendar`() = withModel(
        configure = { baseFields = fieldsFor(READ_ONLY) },
    ) { env ->
        assertEquals(OWN, env.model.state.value.calendarId)
    }

    @Test
    fun `only calendars that take events are offered as chips (IM-02)`() = withModel { env ->
        // writable and with events: own and shared; not the hidden (as in the form), read-only, subscription and tasks calendars
        assertEquals(listOf(OWN, SHARED), env.model.state.value.calendars.map { it.id })
        assertEquals("Persönlich", env.model.state.value.calendars.first().name)
    }

    @Test
    fun `a hidden calendar is not chosen as the default either`() = withModel(
        configure = { baseFields = fieldsFor(HIDDEN) },
    ) { env ->
        assertEquals(OWN, env.model.state.value.calendarId)
        assertEquals(OWN, env.platform.importPreviews.single().third)
    }

    @Test
    fun `new, updated and older skipped events are counted apart (IM-04)`() = withModel(
        items = listOf(
            item(0, "Neu"),
            item(1, "Neu 2"),
            item(2, "Vorhanden", ImportTarget.Update(ObjectId(11), OWN)),
            item(3, "Vorhanden in anderem Kalender", ImportTarget.Update(ObjectId(12), SHARED)),
            item(4, "Älter", ImportTarget.Update(ObjectId(13), OWN)),
        ),
        configure = { importPreview = preview(importPreview.items, older = 1, tasks = 2) },
    ) { env ->
        val state = env.model.state.value
        assertEquals(2, state.newCount)
        assertEquals(2, state.updatedCount)
        assertEquals(1, state.olderSkipped)
        assertEquals(2, state.skippedTasks)
        assertEquals(listOf(false, false, true, true, true), state.items.map { it.existing })
        // the tag names the calendar only when the copy is not in the chosen one
        assertEquals(listOf(null, null, null, "Familie", null), state.items.map { it.existingCalendar })
    }

    @Test
    fun `changing the calendar retargets the session and shows the new targets (IM-04)`() = withModel(
        items = listOf(item(0, "Zugfahrt")),
    ) { env ->
        env.platform.importPreview = preview(listOf(item(0, "Zugfahrt", ImportTarget.Update(ObjectId(5), SHARED))))
        env.model.selectCalendar(SHARED)
        val state = env.model.state.value
        assertEquals(listOf(4L to SHARED), env.platform.retargetedImports)
        assertEquals(SHARED, state.calendarId)
        assertEquals(1, state.updatedCount)
        assertEquals(0, state.newCount)
        assertEquals("einladung.ics", state.fileName)
        assertFalse(state.retargeting)
    }

    @Test
    fun `the same chip, a calendar that is not offered and a chip during the import do nothing`() = withModel { env ->
        env.model.selectCalendar(OWN)
        env.model.selectCalendar(READ_ONLY)
        env.model.selectCalendar(CalendarId(99))
        assertTrue(env.platform.retargetedImports.isEmpty())
        assertEquals(OWN, env.model.state.value.calendarId)
    }

    @Test
    fun `importing commits once for the chosen calendar, posts the result and closes (IM-02)`() = withModel(
        configure = { importResult = ImportResult(created = 2, updated = 1) },
    ) { env ->
        env.model.selectCalendar(SHARED)
        env.model.commit()
        assertEquals(listOf(4L to SHARED), env.platform.committedImports)
        assertEquals(UiMessage.Imported(2, 1), env.messages.message.value)
        assertEquals(ImportEffect.Done, env.model.effects.first())
    }

    @Test
    fun `a second tap on Importieren does not import again`() = withModel { env ->
        env.model.commit()
        env.model.commit()
        env.model.commit()
        assertEquals(1, env.platform.committedImports.size)
        // after the import the button is off, too
        assertFalse(env.model.state.value.canImport)
    }

    @Test
    fun `a commit that writes nothing keeps the screen open with a hint and may be tried again`() = withModel(
        configure = { importResult = ImportResult(0, 0) },
    ) { env ->
        env.model.commit()
        assertEquals(ImportNotice.NOTHING_IMPORTED, env.model.state.value.notice)
        assertTrue(env.model.state.value.canImport)
        assertNull(env.messages.message.value)
        env.platform.importResult = ImportResult(1, 0)
        env.model.commit()
        assertEquals(2, env.platform.committedImports.size)
        assertEquals(UiMessage.Imported(1, 0), env.messages.message.value)
    }

    @Test
    fun `after a commit that wrote nothing the retry uses a new session for the same text (IM-02)`() = withModel(
        configure = { importResult = ImportResult(0, 0) },
    ) { env ->
        env.platform.importPreview = preview(listOf(item(0, "Zugfahrt")), session = 9)
        env.model.commit()
        assertEquals(2, env.platform.importPreviews.size)
        assertEquals(source.text, env.platform.importPreviews.last().first)
        assertEquals(OWN, env.platform.importPreviews.last().third)
        assertEquals(listOf(4L), env.platform.cancelledImports)
        env.platform.importResult = ImportResult(1, 0)
        env.model.commit()
        assertEquals(listOf(4L to OWN, 9L to OWN), env.platform.committedImports)
    }

    @Test
    fun `the first calendar list is awaited before the chip is chosen (IM-02)`() = withModel(
        configure = { calendars.value = emptyList() },
    ) { env ->
        assertTrue(env.model.state.value.loading)
        assertTrue(env.platform.importPreviews.isEmpty())
        env.platform.calendars.value = TEST_CALENDARS
        assertFalse(env.model.state.value.loading)
        assertEquals(OWN, env.model.state.value.calendarId)
        assertEquals(OWN, env.platform.importPreviews.single().third)
    }

    @Test
    fun `calendars that never come end the wait after a timeout and the screen says so`() = withModel(
        configure = { calendars.value = emptyList() },
    ) { env ->
        testScheduler.advanceTimeBy(3_001)
        testScheduler.runCurrent()
        val state = env.model.state.value
        assertFalse(state.loading)
        assertFalse(state.hasCalendars)
        assertNull(state.calendarId)
    }

    // ---- a platform that throws ----

    private class Throwing(
        private val inner: FakeAppPlatform,
        var failFields: Boolean = false,
        var failPreview: Boolean = false,
        var failRetarget: Boolean = false,
        var failCommit: Boolean = false,
        var failCancel: Boolean = false,
    ) : AppPlatform by inner {
        override suspend fun newEventFields(start: LocalDateTime?, end: LocalDateTime?, allDay: Boolean): EventFields {
            if (failFields) throw IllegalStateException("fields")
            return inner.newEventFields(start, end, allDay)
        }

        override suspend fun previewImport(text: String, fileName: String?, calendarId: CalendarId?): ImportPreview {
            if (failPreview) throw IllegalStateException("preview")
            return inner.previewImport(text, fileName, calendarId)
        }

        override suspend fun retargetImport(sessionId: Long, calendarId: CalendarId): ImportPreview {
            if (failRetarget) throw IllegalStateException("retarget")
            return inner.retargetImport(sessionId, calendarId)
        }

        override suspend fun commitImport(sessionId: Long, calendarId: CalendarId): ImportResult {
            if (failCommit) throw IllegalStateException("commit")
            return inner.commitImport(sessionId, calendarId)
        }

        override suspend fun cancelImport(sessionId: Long) {
            if (failCancel) throw IllegalStateException("cancel")
            inner.cancelImport(sessionId)
        }
    }

    private fun withThrowing(
        failFields: Boolean = false,
        failPreview: Boolean = false,
        block: suspend TestScope.(Throwing, FakeAppPlatform, ImportModel, AppMessages) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val fake = testPlatform().apply {
            importPreview = preview(listOf(item(0, "Zugfahrt")))
            importResult = ImportResult(created = 1, updated = 0)
        }
        val platform = Throwing(fake, failFields = failFields, failPreview = failPreview)
        val messages = AppMessages()
        block(platform, fake, ImportModel(platform, backgroundScope, messages, source), messages)
    }

    @Test
    fun `a failing default calendar lookup still opens the preview with the first calendar`() = withThrowing(failFields = true) { _, fake, model, _ ->
        assertFalse(model.state.value.loading)
        assertNull(model.state.value.problem)
        assertEquals(OWN, model.state.value.calendarId)
        assertEquals(1, fake.importPreviews.size)
    }

    @Test
    fun `a failing preview shows the unreadable problem and offers no import`() = withThrowing(failPreview = true) { _, _, model, _ ->
        assertFalse(model.state.value.loading)
        assertEquals(ImportProblem.UNREADABLE, model.state.value.problem)
        assertFalse(model.state.value.canImport)
        model.discard()
    }

    @Test
    fun `a failing chip change goes back to the old chip with a notice and the busy flag is off`() = withThrowing { platform, _, model, _ ->
        platform.failRetarget = true
        model.selectCalendar(SHARED)
        val state = model.state.value
        assertEquals(OWN, state.calendarId)
        assertFalse(state.retargeting)
        assertEquals(ImportNotice.FAILED, state.notice)
        assertTrue(state.canImport)
    }

    @Test
    fun `a failing import resets the busy flag, shows a notice and can be tried again`() = withThrowing { platform, fake, model, messages ->
        platform.failCommit = true
        model.commit()
        assertFalse(model.state.value.committing)
        assertEquals(ImportNotice.FAILED, model.state.value.notice)
        assertNull(messages.message.value)
        assertTrue(model.state.value.canImport)

        platform.failCommit = false
        model.commit()
        assertEquals(1, fake.committedImports.size)
        assertEquals(UiMessage.Imported(1, 0), messages.message.value)
    }

    @Test
    fun `a failing cancel on leaving the screen does not throw`() = withThrowing { platform, _, model, _ ->
        platform.failCancel = true
        model.discard()
    }

    @Test
    fun `a failing re-preview after a commit that wrote nothing keeps the hint`() = withThrowing { platform, fake, model, _ ->
        fake.importResult = ImportResult(0, 0)
        platform.failPreview = true
        model.commit()
        assertEquals(ImportNotice.NOTHING_IMPORTED, model.state.value.notice)
        assertFalse(model.state.value.committing)
        assertTrue(model.state.value.canImport)
    }

    @Test
    fun `only older versions in the file still end the import with the result (IM-04)`() = withModel(
        items = listOf(item(0, "Älter", ImportTarget.Update(ObjectId(1), OWN))),
        configure = { importResult = ImportResult(0, 0, olderSkipped = 1) },
    ) { env ->
        env.model.commit()
        assertEquals(ImportEffect.Done, env.model.effects.first())
    }

    @Test
    fun `leaving the screen drops the session once`() = withModel { env ->
        env.model.discard()
        env.model.discard()
        assertEquals(listOf(4L), env.platform.cancelledImports)
    }

    @Test
    fun `leaving the screen after the import does not drop anything`() = withModel { env ->
        env.model.commit()
        env.model.discard()
        assertTrue(env.platform.cancelledImports.isEmpty())
    }

    @Test
    fun `a file without events shows the problem and offers no import`() = withModel(
        items = emptyList(),
        configure = { importPreview = ImportPreview(0, "leer.ics", emptyList(), 0, ImportProblem.NO_EVENTS) },
    ) { env ->
        val state = env.model.state.value
        assertEquals(ImportProblem.NO_EVENTS, state.problem)
        assertFalse(state.canImport)
        env.model.commit()
        assertTrue(env.platform.committedImports.isEmpty())
        // no session was opened: nothing to drop
        env.model.discard()
        assertTrue(env.platform.cancelledImports.isEmpty())
    }

    @Test
    fun `a file that was not read shows its problem without asking the platform (IM-02)`() {
        for (problem in listOf(ImportProblem.UNREADABLE, ImportProblem.TOO_LARGE)) {
            withModel(src = ImportSource("", "gross.ics", problem)) { env ->
                assertEquals(problem, env.model.state.value.problem)
                assertFalse(env.model.state.value.loading)
                assertEquals("gross.ics", env.model.state.value.fileName)
                assertTrue(env.platform.importPreviews.isEmpty())
                assertFalse(env.model.state.value.canImport)
            }
        }
    }

    @Test
    fun `a lost session after a chip change shows the problem`() = withModel { env ->
        env.platform.importPreview = ImportPreview(4, null, emptyList(), 0, ImportProblem.SESSION_GONE)
        env.model.selectCalendar(SHARED)
        assertEquals(ImportProblem.SESSION_GONE, env.model.state.value.problem)
        assertFalse(env.model.state.value.canImport)
    }

    @Test
    fun `without a writable calendar the import is off and says why`() = withModel(
        configure = { calendars.value = TEST_CALENDARS.filter { it.rights.readOnly } },
    ) { env ->
        val state = env.model.state.value
        assertFalse(state.hasCalendars)
        assertNull(state.calendarId)
        assertFalse(state.canImport)
        // the file is still shown
        assertEquals(1, state.items.size)
    }

    @Test
    fun `every problem of a file has a German text`() {
        val xml = java.io.File(de.lulurobb.nckalender.RepoFiles.root, "app/src/main/res/values/strings_import.xml").readText()
        val names = de.lulurobb.nckalender.R.string::class.java.fields.associate { it.getInt(null) to it.name }
        for (problem in ImportProblem.entries) {
            val name = requireNotNull(names[importProblemText(problem)]) { "no resource for $problem" }
            assertTrue(Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml), "$name is not in strings_import.xml")
        }
    }

    @Test
    fun `the fake platform keeps the prefill of a call from another app (IM-03)`() = runTest {
        val platform = testPlatform()
        assertNull(platform.insertPrefill(mapOf("title" to "Zahnarzt")))
        val fields = EventFields(
            "Zahnarzt", TIMED_EVENT, OWN, null, null, emptyList(), RecurrenceChoice.None,
        )
        platform.insertPrefillResult = fields
        assertEquals(fields, platform.insertPrefill(mapOf("title" to "Zahnarzt")))
        assertEquals(2, platform.insertPrefillRequests.size)
    }

    private fun fieldsFor(calendar: CalendarId) =
        EventFields("", TIMED_EVENT, calendar, null, null, emptyList(), RecurrenceChoice.None)
}
