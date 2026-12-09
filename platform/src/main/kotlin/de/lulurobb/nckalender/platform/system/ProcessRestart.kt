package de.lulurobb.nckalender.platform.system

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process

/**
 * Restarts the app process after a logout or a remote wipe (B1): the database was closed for good and nothing in the
 * running process can replace it, so the process must end and the launcher activity must start in a new one.
 *
 * How (the technique of the common "process phoenix", without a library): with the app in the foreground
 * (`importance == IMPORTANCE_FOREGROUND`, not just visible), the launcher activity is started from [RestartActivity],
 * which lives in its own process (`:restart`, declared in the library manifest). That process has a visible window, so
 * background activity start rules do not apply, and it kills the old process by its id. An alarm or a notification would
 * need a background activity start, which Android 14 and later restrict. With the app in the background nobody is looking:
 * all app tasks are finished and removed first (so Recents cannot restore stale screens over an empty database), then the
 * process is killed.
 *
 * In both cases a fallback kill of the old process is posted ([FALLBACK_KILL_MILLIS]), in case the restart activity could
 * not do it.
 *
 * **Processes.** `:restart` runs `Application.onCreate` too. `NcPlatform.init` and `start` must run only in the main process
 * ([NcPlatform.isMainProcess]); the app returns early from `NcApplication.onCreate` elsewhere. `NcPlatform.start` does
 * nothing outside the main process.
 */
object ProcessRestart {

    /** What to do for the state of the app. */
    internal enum class Plan { RESTART_ACTIVITY, KILL_ONLY }

    internal fun plan(appInForeground: Boolean): Plan = if (appInForeground) Plan.RESTART_ACTIVITY else Plan.KILL_ONLY

    /** The app counts as foreground only when its process importance is exactly "foreground" (a screen the user uses). */
    internal fun isForeground(importance: Int): Boolean = importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

    /** The old process is killed this long after the restart was started, whatever else happens (milliseconds). */
    internal const val FALLBACK_KILL_MILLIS = 1_500L

    /** Restarts the process. The caller must not use the database afterwards. */
    fun restart(context: Context) {
        val app = context.applicationContext
        postFallbackKill()
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)
        if (launch != null && plan(isForeground(importance())) == Plan.RESTART_ACTIVITY) {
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
        removeTasks(app)
        Process.killProcess(Process.myPid())
    }

    private fun postFallbackKill() {
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, FALLBACK_KILL_MILLIS)
    }

    private fun removeTasks(app: Context) {
        try {
            app.getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
        } catch (_: RuntimeException) {
            // Best effort: the kill below ends the process anyway.
        }
    }

    private fun importance(): Int {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        return state.importance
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
