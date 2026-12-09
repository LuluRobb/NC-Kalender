package de.lulurobb.nckalender.platform.system

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process

/**
 * Restarts the app process after a logout or a remote wipe (B1): the database was closed for good and nothing in the
 * running process can replace it, so the process must end and the launcher activity must start in a new one.
 *
 * How (the technique of the common "process phoenix", without a library): with the app in the foreground, the launcher
 * activity is started from [RestartActivity], which lives in its own process (`:restart`, declared in the library
 * manifest). That process has a visible window, so background activity start rules do not apply, and it kills the old
 * process by its id, then starts the launcher intent in a new one. An alarm or a notification would need a background
 * activity start, which Android 14 and later restrict. With the app in the background nobody is looking: the process is
 * simply killed, and the next launch (or the next worker) starts a fresh one.
 */
object ProcessRestart {

    /** What to do for the state of the app. */
    internal enum class Plan { RESTART_ACTIVITY, KILL_ONLY }

    internal fun plan(appInForeground: Boolean): Plan = if (appInForeground) Plan.RESTART_ACTIVITY else Plan.KILL_ONLY

    /** Restarts the process; returns only if the kill takes a moment. The caller must not use the database afterwards. */
    fun restart(context: Context) {
        val app = context.applicationContext
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)
        if (launch != null && plan(appInForeground()) == Plan.RESTART_ACTIVITY) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val restart = Intent(app, RestartActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(RestartActivity.EXTRA_LAUNCH, launch)
                .putExtra(RestartActivity.EXTRA_PID, Process.myPid())
            try {
                app.startActivity(restart)
                return
            } catch (_: RuntimeException) {
                // Not startable: kill below, the next launch starts clean.
            }
        }
        Process.killProcess(Process.myPid())
    }

    private fun appInForeground(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        return state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }
}

/**
 * The activity of the process `:restart` (see [ProcessRestart]): starts the launcher intent, kills the old process and
 * ends itself. Not exported; it shows nothing.
 */
class RestartActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launch = intent.getParcelableExtra(EXTRA_LAUNCH, Intent::class.java)
        val pid = intent.getIntExtra(EXTRA_PID, -1)
        if (launch != null) startActivity(launch)
        if (pid > 0 && pid != Process.myPid()) Process.killProcess(pid)
        finish()
        Runtime.getRuntime().exit(0)
    }

    internal companion object {
        const val EXTRA_LAUNCH = "de.lulurobb.nckalender.platform.extra.LAUNCH"
        const val EXTRA_PID = "de.lulurobb.nckalender.platform.extra.PID"
    }
}
