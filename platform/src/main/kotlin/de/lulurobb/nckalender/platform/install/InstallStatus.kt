package de.lulurobb.nckalender.platform.install

import android.content.pm.PackageInstaller
import de.lulurobb.nckalender.core.update.InstallResult
import de.lulurobb.nckalender.model.update.UpdateFailure

/** What the status of a `PackageInstaller` session means for the update flow (UP-02, UP-05). */
internal sealed interface InstallStep {
    /** The system needs the user to confirm: start the confirmation screen, keep waiting. */
    data object NeedsUserAction : InstallStep

    /** The session ended with [result]. */
    data class Done(val result: InstallResult) : InstallStep
}

internal object InstallStatus {

    /**
     * Maps a session status to the next step. Only the statuses Android reports are used; the app does no signature
     * check of its own. A signature or version conflict with the installed app is reported by Android as a conflict or
     * incompatibility and becomes [UpdateFailure.SIGNATURE_MISMATCH]; the user cancelling is [UpdateFailure.CANCELLED];
     * everything else is [UpdateFailure.INSTALL_FAILED] (UP-05). The installed version is unchanged in all failures.
     */
    fun step(status: Int): InstallStep = when (status) {
        PackageInstaller.STATUS_PENDING_USER_ACTION -> InstallStep.NeedsUserAction
        PackageInstaller.STATUS_SUCCESS -> InstallStep.Done(InstallResult.Started)
        PackageInstaller.STATUS_FAILURE_ABORTED -> InstallStep.Done(InstallResult.Failed(UpdateFailure.CANCELLED))
        PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
            InstallStep.Done(InstallResult.Failed(UpdateFailure.SIGNATURE_MISMATCH))
        else -> InstallStep.Done(InstallResult.Failed(UpdateFailure.INSTALL_FAILED))
    }
}
