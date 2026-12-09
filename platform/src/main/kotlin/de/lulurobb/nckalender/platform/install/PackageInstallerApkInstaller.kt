package de.lulurobb.nckalender.platform.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import de.lulurobb.nckalender.core.update.ApkInstaller
import de.lulurobb.nckalender.core.update.InstallResult
import de.lulurobb.nckalender.model.update.UpdateFailure
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * [ApkInstaller] on `PackageInstaller` sessions (UP-02, UP-03, UP-05, 10.3). The app does no key handling and no
 * signature check of its own: Android refuses an APK that is not signed with the same certificate as the installed app.
 * Before a session is opened the package name of the downloaded file is checked against this app
 * ([UpdateFailure.WRONG_PACKAGE]); a file that cannot be read as an APK is [UpdateFailure.INSTALL_FAILED].
 *
 * [install] writes the file into a full-install session, commits it with a mutable `PendingIntent` to
 * [InstallResultReceiver] and suspends until the receiver reports a result. The system confirmation (UP-02) is started by
 * the receiver. If the calling coroutine is cancelled the session is abandoned. `REQUEST_INSTALL_PACKAGES` is declared by
 * the app manifest; [canRequestInstalls] is the "install unknown apps" setting (UP-03).
 */
class PackageInstallerApkInstaller internal constructor(
    private val context: Context,
    private val archivePackageName: (File) -> String?,
) : ApkInstaller {

    constructor(context: Context) : this(context, { file -> readArchivePackageName(context, file) })

    private val packageInstaller: PackageInstaller get() = context.packageManager.packageInstaller

    override fun canRequestInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()

    override suspend fun install(apk: File): InstallResult {
        if (!apk.isFile) return InstallResult.Failed(UpdateFailure.INSTALL_FAILED)
        val name = archivePackageName(apk) ?: return InstallResult.Failed(UpdateFailure.INSTALL_FAILED)
        if (name != context.packageName) return InstallResult.Failed(UpdateFailure.WRONG_PACKAGE)
        val sessionId = try {
            withContext(Dispatchers.IO) { createAndWrite(apk) }
        } catch (_: IOException) {
            return InstallResult.Failed(UpdateFailure.INSTALL_FAILED)
        } catch (_: SecurityException) {
            return InstallResult.Failed(UpdateFailure.INSTALL_FAILED)
        }
        return awaitResult(sessionId)
    }

    /** Creates the session and copies [apk] into it; the session is abandoned again if that fails. */
    private fun createAndWrite(apk: File): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setSize(apk.length())
        val sessionId = packageInstaller.createSession(params)
        try {
            packageInstaller.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("update.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
            }
        } catch (e: Exception) {
            abandonQuietly(sessionId)
            throw e
        }
        return sessionId
    }

    private suspend fun awaitResult(sessionId: Int): InstallResult =
        suspendCancellableCoroutine { continuation ->
            InstallResults.register(sessionId, continuation)
            continuation.invokeOnCancellation {
                InstallResults.remove(sessionId)
                abandonQuietly(sessionId)
            }
            try {
                val intent = Intent(context, InstallResultReceiver::class.java)
                    .setAction(InstallResultReceiver.ACTION_RESULT)
                    .putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
                // Mutable: the system adds the status extras to this intent.
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    intent,
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                packageInstaller.openSession(sessionId).use { it.commit(pending.intentSender) }
            } catch (_: Exception) {
                InstallResults.remove(sessionId)
                abandonQuietly(sessionId)
                if (continuation.isActive) continuation.resume(InstallResult.Failed(UpdateFailure.INSTALL_FAILED))
            }
        }

    private fun abandonQuietly(sessionId: Int) {
        try {
            packageInstaller.abandonSession(sessionId)
        } catch (_: Exception) {
            // The session may be gone already.
        }
    }

    internal companion object {
        /** The package name of the APK file, or null when it cannot be read as an APK. */
        fun readArchivePackageName(context: Context, file: File): String? =
            context.packageManager.getPackageArchiveInfo(file.path, 0)?.packageName
    }
}

/** The waiting `install` calls by session id; the receiver wakes them with the status of their session. */
internal object InstallResults {
    private val waiting = ConcurrentHashMap<Int, CancellableContinuation<InstallResult>>()

    fun register(sessionId: Int, continuation: CancellableContinuation<InstallResult>) {
        waiting[sessionId] = continuation
    }

    fun remove(sessionId: Int) {
        waiting.remove(sessionId)
    }

    /** Wakes the call waiting for [sessionId] with the result of [status]; nothing happens if nobody waits. */
    fun deliver(sessionId: Int, status: Int) {
        val continuation = waiting.remove(sessionId) ?: return
        val step = InstallStatus.step(status)
        if (step is InstallStep.Done && continuation.isActive) continuation.resume(step.result)
    }
}
