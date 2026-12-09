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
        // writable and with events: own, shared and the hidden one (like the form); not the read-only, subscription and tasks calendars
        assertEquals(listOf(OWN, SHARED, HIDDEN), env.model.state.value.calendars.map { it.id })
        assertEquals("Persönlich", env.model.state.value.calendars.first().name)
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
