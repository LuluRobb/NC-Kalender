package de.lulurobb.nckalender.platform.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

/**
 * Receives the status of an install session (10.3). The `PendingIntent` that carries it must be mutable (the system adds
 * the status extras), so the receiver is not exported and the intent is explicit. A status that needs the user (the
 * system confirmation, UP-02) starts the confirmation screen the system provides; everything else is passed to
 * [PackageInstallerApkInstaller], which wakes the waiting `install` call. If the process was restarted meanwhile (the
 * app replaced itself) nobody waits and the status is ignored.
 */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RESULT) return
        val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (InstallStatus.step(status) is InstallStep.NeedsUserAction) {
            val confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(confirm)
            }
            return
        }
        InstallResults.deliver(sessionId, status)
    }

    internal companion object {
        /** Action of the result intent. */
        const val ACTION_RESULT = "de.lulurobb.nckalender.platform.INSTALL_RESULT"
    }
}
