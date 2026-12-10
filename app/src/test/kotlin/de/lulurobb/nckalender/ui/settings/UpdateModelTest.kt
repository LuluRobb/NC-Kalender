package de.lulurobb.nckalender.ui.settings

import androidx.lifecycle.SavedStateHandle
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.state.FakeAppPlatform
import de.lulurobb.nckalender.state.TEST_NOW
import de.lulurobb.nckalender.state.testTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The updates page (UP-01 to UP-05, 10.3): every [UpdateState], the actions, and the permission step of UP-03. */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateModelTest {

    private fun withModel(block: suspend TestScope.(UpdateModel, FakeAppPlatform) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        platform.versionName = "0.1.0"
        block(UpdateModel(platform, backgroundScope), platform)
    }

    private fun FakeAppPlatform.shows(state: UpdateState) {
        update.value = state
    }

    // ---- States ----

    @Test
    fun `not configured is calm, nothing can be started`() = withModel { model, platform ->
        assertEquals(UpdateState.NotConfigured, model.state.value.update)
        assertEquals("0.1.0", model.state.value.installedVersion)
        assertFalse(model.state.value.canCheck)
        assertFalse(model.state.value.canInstall)
        assertFalse(model.state.value.busy)
        model.check()
        model.install()
        assertEquals(0, platform.updateChecks)
        assertEquals(0, platform.updateStarts)
    }

    @Test
    fun `idle shows the last check and can check`() = withModel { model, platform ->
        platform.shows(UpdateState.Idle(TEST_NOW.minus(Duration.ofHours(20))))
        val state = model.state.value
        assertTrue(state.canCheck)
        assertFalse(state.canInstall)
        assertEquals(DayTime.Yesterday(LocalTime.of(14, 0)), dayTimeOf(state.lastCheckAt!!, testTime()))
        model.check()
        assertEquals(1, platform.updateChecks)
    }

    @Test
    fun `idle without a check has no last check`() = withModel { model, platform ->
        platform.shows(UpdateState.Idle(null))
        assertNull(model.state.value.lastCheckAt)
        assertTrue(model.state.value.canCheck)
    }

    @Test
    fun `checking blocks a second check`() = withModel { model, platform ->
        platform.shows(UpdateState.Checking)
        val state = model.state.value
        assertTrue(state.busy)
        assertFalse(state.canCheck)
        model.check()
        assertEquals(0, platform.updateChecks)
    }

    @Test
    fun `up to date can check again and shows when`() = withModel { model, platform ->
        platform.shows(UpdateState.UpToDate(TEST_NOW.minus(Duration.ofMinutes(2))))
        val state = model.state.value
        assertTrue(state.canCheck)
        assertFalse(state.canInstall)
        assertEquals(DayTime.Today(LocalTime.of(9, 58)), dayTimeOf(state.lastCheckAt!!, testTime()))
    }

    @Test
    fun `available offers the version and starts the update`() = withModel { model, platform ->
        platform.shows(UpdateState.Available("0.2.0", 6_400_000))
        val state = model.state.value
        assertEquals("0.2.0", state.offeredVersion)
        assertTrue(state.canInstall)
        assertTrue(state.canCheck)
        model.install()
        assertEquals(1, platform.updateStarts)
    }

    @Test
    fun `downloading shows progress and allows nothing`() = withModel { model, platform ->
        platform.shows(UpdateState.Downloading("0.2.0", 0.42f))
        val state = model.state.value
        assertTrue(state.busy)
        assertEquals("0.2.0", state.offeredVersion)
        assertFalse(state.canCheck)
        assertFalse(state.canInstall)
        model.check()
        model.install()
        assertEquals(0, platform.updateChecks)
        assertEquals(0, platform.updateStarts)
    }

    @Test
    fun `installing allows nothing`() = withModel { model, platform ->
        platform.shows(UpdateState.Installing("0.2.0"))
        val state = model.state.value
        assertTrue(state.busy)
        assertFalse(state.canCheck)
        assertFalse(state.canInstall)
        assertEquals("0.2.0", state.offeredVersion)
    }

    @Test
    fun `failed can check again and keeps no version`() = withModel { model, platform ->
        platform.shows(UpdateState.Failed(UpdateFailure.DOWNLOAD))
        val state = model.state.value
        assertTrue(state.canCheck)
        assertFalse(state.canInstall)
        assertNull(state.offeredVersion)
        assertEquals("0.1.0", state.installedVersion)
    }

    @Test
    fun `the state follows the platform through a whole update`() = withModel { model, platform ->
        val seen = mutableListOf<UpdateState>()
        for (next in listOf(
            UpdateState.Checking,
            UpdateState.Available("0.2.0", null),
            UpdateState.Downloading("0.2.0", 0.5f),
            UpdateState.Installing("0.2.0"),
        )) {
            platform.shows(next)
            seen += model.state.value.update
        }
        assertEquals(
            listOf(
                UpdateState.Checking,
                UpdateState.Available("0.2.0", null),
                UpdateState.Downloading("0.2.0", 0.5f),
                UpdateState.Installing("0.2.0"),
            ),
            seen,
        )
    }

    @Test
    fun `only operational failures are calm`() {
        val calm = UpdateFailure.entries.filter { it.isCalm }.toSet()
        assertEquals(setOf(UpdateFailure.OFFLINE, UpdateFailure.NO_RELEASE, UpdateFailure.NOT_NEWER, UpdateFailure.CANCELLED), calm)
    }

    // ---- Permission step (UP-03) ----

    @Test
    fun `without the permission the page asks and opens the system setting`() = withModel { model, platform ->
        platform.shows(UpdateState.NeedsInstallPermission("0.2.0"))
        var opened = 0
        assertTrue(model.state.value.canCheck)
        assertFalse(model.state.value.canInstall)
        model.openInstallPermission { opened++; true }
        assertEquals(1, opened)
        assertEquals(0, platform.updateStarts)
    }

    @Test
    fun `coming back from the setting continues the update once`() = withModel { model, platform ->
        platform.shows(UpdateState.NeedsInstallPermission("0.2.0"))
        model.openInstallPermission { true }
        model.onResumed()
        assertEquals(1, platform.updateStarts)
        model.onResumed()
        assertEquals(1, platform.updateStarts)
    }

    @Test
    fun `the wait for the setting survives the death of the process`() = runTest(UnconfinedTestDispatcher()) {
        val platform = FakeAppPlatform(testTime())
        platform.shows(UpdateState.NeedsInstallPermission("0.2.0"))
        val saved = SavedStateHandle()
        UpdateModel(platform, backgroundScope, saved).openInstallPermission { true }
        // A new model on the restored state, as after the death of the process.
        val restored = UpdateModel(platform, backgroundScope, saved)
        restored.onResumed()
        assertEquals(1, platform.updateStarts)
    }

    @Test
    fun `a setting that could not be opened is not awaited`() = withModel { model, platform ->
        platform.shows(UpdateState.NeedsInstallPermission("0.2.0"))
        model.openInstallPermission { false }
        model.onResumed()
        assertEquals(0, platform.updateStarts)
    }

    @Test
    fun `a setting that throws is not awaited either`() = withModel { model, platform ->
        platform.shows(UpdateState.NeedsInstallPermission("0.2.0"))
        assertFailsWith<IllegalStateException> { model.openInstallPermission { throw IllegalStateException("no screen") } }
        model.onResumed()
        assertEquals(0, platform.updateStarts)
    }

    @Test
    fun `a resume without the permission step does nothing`() = withModel { model, platform ->
        platform.shows(UpdateState.NeedsInstallPermission("0.2.0"))
        model.onResumed()
        assertEquals(0, platform.updateStarts)
    }

    @Test
    fun `the setting is only opened in the permission state`() = withModel { model, platform ->
        platform.shows(UpdateState.Available("0.2.0", null))
        var opened = 0
        model.openInstallPermission { opened++; true }
        model.onResumed()
        assertEquals(0, opened)
        assertEquals(0, platform.updateStarts)
    }

    @Test
    fun `when the state moved on during the setting the update is not started again`() = withModel { model, platform ->
        platform.shows(UpdateState.NeedsInstallPermission("0.2.0"))
        model.openInstallPermission { true }
        platform.shows(UpdateState.Downloading("0.2.0", 0.1f))
        model.onResumed()
        assertEquals(0, platform.updateStarts)
    }

    // ---- Helpers ----

    @Test
    fun `progress is a whole percent between 0 and 100`() {
        assertEquals(0, progressPercent(0f))
        assertEquals(42, progressPercent(0.42f))
        assertEquals(100, progressPercent(1f))
        assertEquals(100, progressPercent(1.7f))
        assertEquals(0, progressPercent(-0.3f))
    }

    @Test
    fun `sizes are shown in KB below one megabyte and in MB above`() {
        assertEquals(SizeText("1", megabytes = false), sizeText(100))
        assertEquals(SizeText("640", megabytes = false), sizeText(655_360))
        assertEquals(SizeText("6,1", megabytes = true), sizeText(6_400_000))
        assertEquals(SizeText("1,0", megabytes = true), sizeText(1_048_576))
        assertEquals(SizeText("95,4", megabytes = true), sizeText(100_000_000))
    }
}
