package de.lulurobb.nckalender.platform

import android.app.NotificationManager
import android.os.SystemClock
import android.service.notification.StatusBarNotification

/**
 * The active notifications once [condition] holds, at the latest after [timeoutMs]. `notify` and `cancel` are carried out
 * by the system service asynchronously, so a read right after the call may still see the old state. After the timeout the
 * last state is returned and the assertions of the test report it.
 */
internal fun NotificationManager.awaitActive(
    timeoutMs: Long = 5_000,
    condition: (Array<StatusBarNotification>) -> Boolean,
): Array<StatusBarNotification> {
    val end = SystemClock.uptimeMillis() + timeoutMs
    while (true) {
        val active = activeNotifications
        if (condition(active) || SystemClock.uptimeMillis() >= end) return active
        SystemClock.sleep(50)
    }
}
