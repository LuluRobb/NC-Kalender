package de.lulurobb.nckalender.ui.conflict

import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.model.event.ConflictView
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.testTime
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.drawer.deletedLocallyConflict
import de.lulurobb.nckalender.ui.drawer.deletedOnServerConflict
import de.lulurobb.nckalender.ui.drawer.modifiedConflict
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ConflictModelTest {

    private class Setup(val model: ConflictModel, val platform: FakeAppPlatform, val messages: AppMessages) {
        var finished = 0
    }

    private fun withModel(
        platformFactory: () -> FakeAppPlatform = { FakeAppPlatform(testTime()) },
        block: suspend TestScope.(Setup) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val platform = platformFactory()
        val messages = AppMessages()
        lateinit var setup: Setup
        val model = ConflictModel(platform, backgroundScope, messages, onFinished = { setup.finished++ })
        setup = Setup(model, platform, messages)
        block(setup)
    }

    private fun ConflictModel.current(): ConflictStep = assertNotNull(step.value)

    @Test
    fun `without a conflict nothing opens`() = withModel { s ->
        assertFalse(s.model.open())
        assertNull(s.model.step.value)
        assertFalse(s.model.isOpen)
    }

    @Test
    fun `the first conflict is shown with its kind and position`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1))
        assertTrue(s.model.open())
        val step = s.model.current()
        assertEquals(ObjectId(1), step.conflict.objectId)
        assertEquals(ConflictKind.BOTH_CHANGED, step.kind)
        assertEquals(1, step.position)
        assertEquals(1, step.total)
        assertFalse(step.busy)
    }

    @Test
    fun `the kind follows the missing side`() {
        assertEquals(ConflictKind.BOTH_CHANGED, modifiedConflict(1).kind)
        assertEquals(ConflictKind.DELETED_ON_SERVER, deletedOnServerConflict(1).kind)
        assertEquals(ConflictKind.DELETED_LOCALLY, deletedLocallyConflict(1).kind)
        assertEquals(ConflictKind.DELETED_ON_SERVER, ConflictView(ObjectId(1), null, null).kind)
    }

    @Test
    fun `keep mine is passed to the platform and the dialog ends after the only conflict`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1))
        s.model.open()

        s.model.choose(ConflictChoice.KEEP_MINE)

        assertEquals(listOf(ObjectId(1) to ConflictChoice.KEEP_MINE), s.platform.resolvedConflicts)
        assertNull(s.model.step.value)
        assertFalse(s.model.isOpen)
        assertEquals(1, s.finished)
        assertEquals(UiMessage.ConflictResolved(ConflictKind.BOTH_CHANGED, ConflictChoice.KEEP_MINE), s.messages.message.value)
    }

    @Test
    fun `take server is passed to the platform`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1))
        s.model.open()

        s.model.choose(ConflictChoice.TAKE_SERVER)

        assertEquals(listOf(ObjectId(1) to ConflictChoice.TAKE_SERVER), s.platform.resolvedConflicts)
        assertEquals(UiMessage.ConflictResolved(ConflictKind.BOTH_CHANGED, ConflictChoice.TAKE_SERVER), s.messages.message.value)
    }

    @Test
    fun `deleted on the server offers keep mine and accept the deletion`() = withModel { s ->
        s.platform.conflictList.value = listOf(deletedOnServerConflict(1), deletedOnServerConflict(2))
        s.model.open()
        assertEquals(ConflictKind.DELETED_ON_SERVER, s.model.current().kind)

        s.model.choose(ConflictChoice.KEEP_MINE)
        s.model.choose(ConflictChoice.TAKE_SERVER)

        assertEquals(
            listOf(ObjectId(1) to ConflictChoice.KEEP_MINE, ObjectId(2) to ConflictChoice.TAKE_SERVER),
            s.platform.resolvedConflicts,
        )
        assertEquals(UiMessage.ConflictResolved(ConflictKind.DELETED_ON_SERVER, ConflictChoice.TAKE_SERVER), s.messages.message.value)
    }

    @Test
    fun `the user's own deletion is a conflict with both choices`() = withModel { s ->
        s.platform.conflictList.value = listOf(deletedLocallyConflict(1))
        s.model.open()
        assertEquals(ConflictKind.DELETED_LOCALLY, s.model.current().kind)

        s.model.choose(ConflictChoice.KEEP_MINE)

        assertEquals(UiMessage.ConflictResolved(ConflictKind.DELETED_LOCALLY, ConflictChoice.KEEP_MINE), s.messages.message.value)
    }

    @Test
    fun `several conflicts are offered one after another and the dialog ends after the last`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1), deletedOnServerConflict(2), deletedLocallyConflict(3))
        s.model.open()
        assertEquals(1 to 3, s.model.current().position to s.model.current().total)

        s.model.choose(ConflictChoice.KEEP_MINE)
        assertEquals(ObjectId(2), s.model.current().conflict.objectId)
        assertEquals(2 to 3, s.model.current().position to s.model.current().total)
        assertEquals(0, s.finished)
        assertNull(s.messages.message.value, "no snackbar while the session runs")

        s.model.choose(ConflictChoice.TAKE_SERVER)
        assertEquals(ObjectId(3), s.model.current().conflict.objectId)
        assertEquals(3 to 3, s.model.current().position to s.model.current().total)

        s.model.choose(ConflictChoice.TAKE_SERVER)
        assertNull(s.model.step.value, "the dialog disappears after the last choice")
        assertEquals(1, s.finished)
        assertEquals(
            listOf(
                ObjectId(1) to ConflictChoice.KEEP_MINE,
                ObjectId(2) to ConflictChoice.TAKE_SERVER,
                ObjectId(3) to ConflictChoice.TAKE_SERVER,
            ),
            s.platform.resolvedConflicts,
        )
        assertTrue(s.platform.conflictList.value.isEmpty())
    }

    @Test
    fun `later ends the session and keeps all undecided conflicts`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))
        s.model.open()

        s.model.later()

        assertNull(s.model.step.value)
        assertFalse(s.model.isOpen)
        assertTrue(s.platform.resolvedConflicts.isEmpty())
        assertEquals(2, s.platform.conflictList.value.size)
        assertEquals(0, s.finished, "the dialog is closed by the cancel effect, not by the model")
        assertNull(s.messages.message.value)
    }

    @Test
    fun `later after one choice keeps the rest and posts the message of the choice`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))
        s.model.open()
        s.model.choose(ConflictChoice.TAKE_SERVER)

        s.model.later()

        assertEquals(listOf(ObjectId(2)), s.platform.conflictList.value.map { it.objectId })
        assertEquals(UiMessage.ConflictResolved(ConflictKind.BOTH_CHANGED, ConflictChoice.TAKE_SERVER), s.messages.message.value)
    }

    @Test
    fun `a new session after later starts again with the remaining conflicts`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))
        s.model.open()
        s.model.choose(ConflictChoice.KEEP_MINE)
        s.model.later()

        assertTrue(s.model.open())

        assertEquals(ObjectId(2), s.model.current().conflict.objectId)
        assertEquals(1 to 1, s.model.current().position to s.model.current().total)
    }

    @Test
    fun `open does nothing while a session runs`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))
        assertTrue(s.model.open())
        s.model.choose(ConflictChoice.KEEP_MINE)

        assertFalse(s.model.open())

        assertEquals(ObjectId(2), s.model.current().conflict.objectId)
    }

    @Test
    fun `a conflict that disappears by itself is skipped`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))
        s.model.open()

        // The sync found both sides equal: the platform no longer lists conflict 1.
        s.platform.conflictList.value = listOf(modifiedConflict(2))

        assertEquals(ObjectId(2), s.model.current().conflict.objectId)
        assertEquals(1 to 1, s.model.current().position to s.model.current().total)
    }

    @Test
    fun `when the last conflict disappears by itself the dialog ends`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1))
        s.model.open()

        s.platform.conflictList.value = emptyList()

        assertNull(s.model.step.value)
        assertEquals(1, s.finished)
    }

    @Test
    fun `a changed server version is shown at once`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1, server = "Version A"))
        s.model.open()

        s.platform.conflictList.value = listOf(modifiedConflict(1, server = "Version B"))

        assertEquals("Version B", s.model.current().conflict.server?.title)
    }

    @Test
    fun `a conflict that comes up during the session is added at the end`() = withModel { s ->
        s.platform.conflictList.value = listOf(modifiedConflict(1))
        s.model.open()

        s.platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))

        assertEquals(ObjectId(1), s.model.current().conflict.objectId)
        assertEquals(1 to 2, s.model.current().position to s.model.current().total)
        s.model.choose(ConflictChoice.KEEP_MINE)
        assertEquals(ObjectId(2), s.model.current().conflict.objectId)
    }

    @Test
    fun `a conflict decided in the session is not offered again while the platform still lists it`() = runTest(UnconfinedTestDispatcher()) {
        // A platform whose resolve call does not change the list at once (the real one writes to the database first).
        val platform = object : FakeAppPlatformSlowResolve() {}
        platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))
        val messages = AppMessages()
        val model = ConflictModel(platform, backgroundScope, messages)
        model.open()

        model.choose(ConflictChoice.KEEP_MINE)

        assertEquals(ObjectId(2), assertNotNull(model.step.value).conflict.objectId)
        assertEquals(2 to 2, model.current().position to model.current().total)
    }

    @Test
    fun `a second tap while the choice is being saved does nothing`() = runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        val platform = object : FakeAppPlatformSlowResolve() {
            override suspend fun resolveConflict(objectId: ObjectId, choice: ConflictChoice) {
                gate.await()
                super.resolveConflict(objectId, choice)
            }
        }
        platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))
        val model = ConflictModel(platform, backgroundScope, AppMessages())
        model.open()

        model.choose(ConflictChoice.KEEP_MINE)
        assertTrue(model.current().busy)
        model.choose(ConflictChoice.TAKE_SERVER)
        gate.complete(Unit)

        assertEquals(listOf(ObjectId(1) to ConflictChoice.KEEP_MINE), platform.resolvedConflicts)
        assertEquals(ObjectId(2), model.current().conflict.objectId)
        assertFalse(model.current().busy)
    }

    @Test
    fun `a failing platform call keeps the conflict open and posts a message`() = runTest(UnconfinedTestDispatcher()) {
        val platform = object : FakeAppPlatformSlowResolve() {
            override suspend fun resolveConflict(objectId: ObjectId, choice: ConflictChoice) {
                throw IllegalStateException("disk full")
            }
        }
        platform.conflictList.value = listOf(modifiedConflict(1))
        val messages = AppMessages()
        val model = ConflictModel(platform, backgroundScope, messages)
        model.open()

        model.choose(ConflictChoice.KEEP_MINE)

        assertEquals(ObjectId(1), model.current().conflict.objectId)
        assertFalse(model.current().busy)
        assertEquals(UiMessage.ChangeFailed, messages.message.value)
    }
}

/** The fake platform with a resolve call that records the choice but leaves the list as it is. */
private open class FakeAppPlatformSlowResolve : de.lulurobb.nckalender.state.AppPlatform by FakeAppPlatform(testTime()) {
    val conflictList = kotlinx.coroutines.flow.MutableStateFlow<List<ConflictView>>(emptyList())
    val resolvedConflicts = mutableListOf<Pair<ObjectId, ConflictChoice>>()

    override fun conflicts() = conflictList

    override suspend fun resolveConflict(objectId: ObjectId, choice: ConflictChoice) {
        resolvedConflicts += objectId to choice
    }
}
