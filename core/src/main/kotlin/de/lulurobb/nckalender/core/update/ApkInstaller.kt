package de.lulurobb.nckalender.core.update

import de.lulurobb.nckalender.model.update.UpdateFailure
import java.io.File

/** Outcome of handing an APK to the system installer (UP-02, UP-05). */
sealed interface InstallResult {
    /** The system accepted the installation; the app is replaced and restarted by the system. */
    data object Started : InstallResult

    /** The installation did not happen; the installed version is unchanged. */
    data class Failed(val reason: UpdateFailure) : InstallResult
}

/** Port to the package installer of the system (UP-02, 10.3). `:platform` implements it with PackageInstaller. */
interface ApkInstaller {
    /** Installs [apk]. Suspends until the system reports a result or the user cancels. */
    suspend fun install(apk: File): InstallResult

    /** True if the app may install packages (UP-03). */
    fun canRequestInstalls(): Boolean
}

/** Installs nothing: every call fails with [UpdateFailure.INSTALL_FAILED]. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpApkInstaller : ApkInstaller {
    override suspend fun install(apk: File): InstallResult = InstallResult.Failed(UpdateFailure.INSTALL_FAILED)

    override fun canRequestInstalls(): Boolean = false
}
