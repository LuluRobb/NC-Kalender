package de.lulurobb.nckalender.platform.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import de.lulurobb.nckalender.core.update.ApkInstaller
import de.lulurobb.nckalender.core.update.InstallResult
import de.lulurobb.nckalender.model.update.UpdateFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * [ApkInstaller] on `PackageInstaller` sessions (UP-02, UP-03, UP-05, 10.3). The app does no key handling. Before a
 * session is opened the downloaded file is read with the package manager and refused with a precise reason
 * ([ApkPreCheck]): unreadable, other package name, version not higher, other signing certificate. Android checks the
 * certificate again at install.
 *
 * [install] writes the file into a full-install session for this package (`setAppPackageName`), commits it with a
 * mutable `PendingIntent` to [InstallResultReceiver] and suspends until the receiver reports a result. The system
 * confirmation (UP-02) is started, or offered as a notification, by the receiver. The wait ends in a failure when no
 * event of the session comes for [InstallStatus.EVENT_TIMEOUT_MILLIS] (also after the confirmation was offered); the
 * session is abandoned then, and also when the calling coroutine is cancelled. `REQUEST_INSTALL_PACKAGES` is declared by
 * the app manifest; [canRequestInstalls] is the "install unknown apps" setting (UP-03).
 */
class PackageInstallerApkInstaller internal constructor(
    private val context: Context,
    private val inspector: ApkInspector,
) : ApkInstaller {

    constructor(context: Context) : this(context, PackageManagerApkInspector(context))

    private val packageInstaller: PackageInstaller get() = context.packageManager.packageInstaller

    override fun canRequestInstalls(): Boolean = context.packageManager.canRequestPackageInstalls()

    override suspend fun install(apk: File): InstallResult {
        if (!apk.isFile) return InstallResult.Failed(UpdateFailure.INSTALL_FAILED)
        ApkPreCheck.check(inspector.archive(apk), inspector.installed(), context.packageName)?.let {
            return InstallResult.Failed(it)
        }
        val sessionId = try {
            withContext(Dispatchers.IO) { createAndWrite(apk) }
        } catch (_: IOException) {
            return InstallResult.Failed(UpdateFailure.INSTALL_FAILED)
        } catch (_: SecurityException) {
            return InstallResult.Failed(UpdateFailure.INSTALL_FAILED)
        }
        val events = InstallResults.register(sessionId)
        var result: InstallResult? = null
        try {
            result = if (commit(sessionId)) InstallStatus.await(events) else InstallResult.Failed(UpdateFailure.INSTALL_FAILED)
            return result
        } finally {
            InstallResults.remove(sessionId)
            UpdateReadyNotification.cancel(context)
            // Cancelled, timed out or failed: the session must not stay open. After a success it is finished already.
            if (result == null || result is InstallResult.Failed) abandonQuietly(sessionId)
        }
    }

    /** Creates the session and copies [apk] into it; the session is abandoned again if that fails. */
    private fun createAndWrite(apk: File): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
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

    /** Commits the session; false when the system refused. */
    private fun commit(sessionId: Int): Boolean = try {
        val intent = Intent(context, InstallResultReceiver::class.java)
            .setAction(InstallResultReceiver.ACTION_RESULT)
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
        // Mutable: the system adds the status extras to this intent.
        val pending = PendingIntent.getBroadcast(context, sessionId, intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        packageInstaller.openSession(sessionId).use { it.commit(pending.intentSender) }
        true
    } catch (_: Exception) {
        false
    }

    private fun abandonQuietly(sessionId: Int) {
        try {
            packageInstaller.abandonSession(sessionId)
        } catch (_: Exception) {
            // The session may be gone already.
        }
    }
}

/** The event channels of the waiting `install` calls by session id; the receiver fills them. */
internal object InstallResults {
    private val waiting = ConcurrentHashMap<Int, Channel<InstallEvent>>()

    /** Registers the session and returns the channel its events arrive on. Register before the commit. */
    fun register(sessionId: Int): Channel<InstallEvent> = Channel<InstallEvent>(Channel.UNLIMITED).also { waiting[sessionId] = it }

    fun remove(sessionId: Int) {
        waiting.remove(sessionId)?.close()
    }

    /** Passes [event] to the call waiting for [sessionId]; nothing happens if nobody waits. */
    fun send(sessionId: Int, event: InstallEvent) {
        waiting[sessionId]?.trySend(event)
    }
}
