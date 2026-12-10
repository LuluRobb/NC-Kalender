package de.lulurobb.nckalender.platform.install

import android.content.pm.PackageInstaller
import de.lulurobb.nckalender.core.update.InstallResult
import de.lulurobb.nckalender.model.update.UpdateFailure
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeoutOrNull

/** What the status of a `PackageInstaller` session means for the update flow (UP-02, UP-05). */
internal sealed interface InstallStep {
    /** The system needs the user to confirm: show the confirmation, keep waiting. */
    data object NeedsUserAction : InstallStep

    /** The session ended with [result]. */
    data class Done(val result: InstallResult) : InstallStep
}

/** What the receiver tells the waiting `install` call. */
internal sealed interface InstallEvent {
    /** The confirmation was offered to the user (started, or posted as a notification). */
    data object ConfirmationShown : InstallEvent

    /** A status of the session. The text of `EXTRA_STATUS_MESSAGE` is never passed on (SE-02). */
    data class Status(val code: Int) : InstallEvent
}

internal object InstallStatus {

    /**
     * Maps a session status to the next step (UP-02, UP-05). The app does no signature check of its own at this point;
     * [ApkPreCheck] already refused a wrong package, version or certificate before the session. What Android reports:
     *
     * - `CONFLICT`: the certificate (or a package conflict) does not fit the installed app: [UpdateFailure.SIGNATURE_MISMATCH].
     * - `ABORTED`: the user cancelled, but this status is also what a verifier (Play Protect) produces. It counts as
     *   [UpdateFailure.CANCELLED] only if the confirmation was really offered ([confirmationShown]); otherwise it is a
     *   failure.
     * - `INCOMPATIBLE`: the APK does not fit this device (ABI, SDK, feature). `UpdateFailure` has no value for that, so
     *   it is [UpdateFailure.INSTALL_FAILED], the closest one.
     * - `INVALID` (corrupt or badly signed APK, downgrade), `STORAGE`, `BLOCKED`, `FAILURE` and anything unknown:
     *   [UpdateFailure.INSTALL_FAILED].
     *
     * The installed version is unchanged in every failure.
     */
    fun step(status: Int, confirmationShown: Boolean): InstallStep = when (status) {
        PackageInstaller.STATUS_PENDING_USER_ACTION -> InstallStep.NeedsUserAction
        PackageInstaller.STATUS_SUCCESS -> InstallStep.Done(InstallResult.Started)
        PackageInstaller.STATUS_FAILURE_ABORTED ->
            InstallStep.Done(InstallResult.Failed(if (confirmationShown) UpdateFailure.CANCELLED else UpdateFailure.INSTALL_FAILED))
        PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallStep.Done(InstallResult.Failed(UpdateFailure.SIGNATURE_MISMATCH))
        else -> InstallStep.Done(InstallResult.Failed(UpdateFailure.INSTALL_FAILED))
    }

    /** How long the call waits for the next event of the session; also after the confirmation was offered (B1). */
    const val EVENT_TIMEOUT_MILLIS = 2 * 60 * 1000L

    /**
     * Waits for the events of one session until it ends. After every event the timer starts again; if no event comes
     * within [timeoutMillis] the call ends with [UpdateFailure.INSTALL_FAILED] (the caller abandons the session).
     */
    suspend fun await(events: ReceiveChannel<InstallEvent>, timeoutMillis: Long = EVENT_TIMEOUT_MILLIS): InstallResult {
        var shown = false
        while (true) {
            val event = withTimeoutOrNull(timeoutMillis) { events.receive() }
                ?: return InstallResult.Failed(UpdateFailure.INSTALL_FAILED)
            when (event) {
                InstallEvent.ConfirmationShown -> shown = true
                is InstallEvent.Status -> when (val step = step(event.code, shown)) {
                    InstallStep.NeedsUserAction -> Unit
                    is InstallStep.Done -> return step.result
                }
            }
        }
    }
}

/** How the confirmation of the system is offered (B1). */
internal enum class ConfirmationRoute {
    /** The app is in the foreground: start the confirmation screen at once. */
    START_ACTIVITY,

    /** The app is in the background (the user left during the download): background activity starts are blocked, so a notification opens it. */
    NOTIFICATION,
    ;

    companion object {
        fun choose(appInForeground: Boolean): ConfirmationRoute = if (appInForeground) START_ACTIVITY else NOTIFICATION
    }
}
