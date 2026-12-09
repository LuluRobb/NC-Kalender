package de.lulurobb.nckalender.platform.install

import android.content.pm.PackageInstaller
import de.lulurobb.nckalender.core.update.InstallResult
import de.lulurobb.nckalender.model.update.UpdateFailure
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class InstallStatusTest {

    private fun failed(reason: UpdateFailure) = InstallStep.Done(InstallResult.Failed(reason))

    @Test
    fun `UP-02 success means the installation started`() {
        assertEquals(InstallStep.Done(InstallResult.Started), InstallStatus.step(PackageInstaller.STATUS_SUCCESS))
    }

    @Test
    fun `UP-02 the system confirmation is not a result, the call keeps waiting`() {
        assertEquals(InstallStep.NeedsUserAction, InstallStatus.step(PackageInstaller.STATUS_PENDING_USER_ACTION))
    }

    @Test
    fun `UP-05 the user cancelling is reported as cancelled`() {
        assertEquals(failed(UpdateFailure.CANCELLED), InstallStatus.step(PackageInstaller.STATUS_FAILURE_ABORTED))
    }

    @Test
    fun `UP-05 a conflict or incompatibility with the installed app is a signature mismatch`() {
        assertEquals(failed(UpdateFailure.SIGNATURE_MISMATCH), InstallStatus.step(PackageInstaller.STATUS_FAILURE_CONFLICT))
        assertEquals(failed(UpdateFailure.SIGNATURE_MISMATCH), InstallStatus.step(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE))
    }

    @Test
    fun `UP-05 every other failure is an install failure`() {
        for (status in listOf(
            PackageInstaller.STATUS_FAILURE,
            PackageInstaller.STATUS_FAILURE_BLOCKED,
            PackageInstaller.STATUS_FAILURE_INVALID,
            PackageInstaller.STATUS_FAILURE_STORAGE,
            999,
            -5,
        )) {
            assertEquals(failed(UpdateFailure.INSTALL_FAILED), InstallStatus.step(status), "status $status")
        }
    }
}
