package de.lulurobb.nckalender.ui.conflict

import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.event.ConflictChoice
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_ACCOUNT
import de.lulurobb.nckalender.state.testTime
import de.lulurobb.nckalender.ui.common.UiMessage
import de.lulurobb.nckalender.ui.drawer.deletedOnServerConflict
import de.lulurobb.nckalender.ui.drawer.modifiedConflict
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

/** The conflict dialog as the app uses it: through the controller's dialog slot (AN-18 rule 1). */
@OptIn(ExperimentalCoroutinesApi::class)
class ConflictFlowTest {

    private fun withFlow(block: suspend TestScope.(ConflictFlow, AppController, FakeAppPlatform) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val platform = FakeAppPlatform(testTime())
            platform.account.value = TEST_ACCOUNT
            val controller = AppController(platform, backgroundScope, testTime())
            block(ConflictFlow(controller, backgroundScope, testTime()), controller, platform)
        }

    @Test
    fun `without a conflict no dialog opens`() = withFlow { flow, controller, _ ->
        flow.open()
        assertNull(controller.state.value.dialog)
    }

    @Test
    fun `the tap on the hint opens the dialog with the first conflict`() = withFlow { flow, controller, platform ->
        platform.conflictList.value = listOf(modifiedConflict(1))

        flow.open()

        assertNotNull(controller.state.value.dialog)
        assertEquals(ObjectId(1), flow.model.step.value?.conflict?.objectId)
    }

    @Test
    fun `a second tap while the dialog is open does not open another one`() = withFlow { flow, controller, platform ->
        platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))
        flow.open()
        val dialog = controller.state.value.dialog

        flow.open()

        assertTrue(dialog === controller.state.value.dialog)
        assertEquals(1, flow.model.step.value?.position)
    }

    @Test
    fun `the dialog is gone after the choice for the last conflict`() = withFlow { flow, controller, platform ->
        platform.conflictList.value = listOf(modifiedConflict(1))
        flow.open()

        flow.model.choose(ConflictChoice.TAKE_SERVER)

        assertNull(controller.state.value.dialog)
        assertEquals(UiMessage.ConflictResolved(ConflictKind.BOTH_CHANGED, ConflictChoice.TAKE_SERVER), controller.messages.message.value)
    }

    @Test
    fun `the dialog stays between two conflicts and closes after the second`() = withFlow { flow, controller, platform ->
        platform.conflictList.value = listOf(modifiedConflict(1), deletedOnServerConflict(2))
        flow.open()

        flow.model.choose(ConflictChoice.KEEP_MINE)
        assertNotNull(controller.state.value.dialog)
        assertEquals(ObjectId(2), flow.model.step.value?.conflict?.objectId)

        flow.model.choose(ConflictChoice.TAKE_SERVER)
        assertNull(controller.state.value.dialog)
    }

    @Test
    fun `back closes the dialog and leaves the conflicts for later`() = withFlow { flow, controller, platform ->
        platform.conflictList.value = listOf(modifiedConflict(1), modifiedConflict(2))
        flow.open()

        assertTrue(controller.onBack())

        assertNull(controller.state.value.dialog)
        assertFalse(flow.model.isOpen)
        assertEquals(2, platform.conflictList.value.size)
        assertTrue(platform.resolvedConflicts.isEmpty())
    }

    @Test
    fun `after later the hint can open the dialog again`() = withFlow { flow, controller, platform ->
        platform.conflictList.value = listOf(modifiedConflict(1))
        flow.open()
        controller.cancelDialog()

        flow.open()

        assertNotNull(controller.state.value.dialog)
        assertTrue(flow.model.isOpen)
    }

    @Test
    fun `logging out closes the session by itself`() = withFlow { flow, controller, platform ->
        platform.conflictList.value = listOf(modifiedConflict(1))
        flow.open()

        platform.logout()

        assertNull(controller.state.value.dialog)
        assertFalse(flow.model.isOpen)
    }
}
