package de.lulurobb.nckalender.ui.setup

/** The first step of a tap on "Öffnen" at the notifications row (ER-07, 8.6). */
enum class NotificationStep {
    /** Ask the runtime permission `POST_NOTIFICATIONS` (Android 13 and later). */
    REQUEST_PERMISSION,

    /** Open the notification settings of the app: before Android 13 there is no runtime permission, or the permission is granted but the notifications are switched off. */
    OPEN_SETTINGS,
}

/**
 * What a tap on "Öffnen" at the notifications row does first. From Android 13 ([sdkInt] 33) the runtime dialog is
 * asked, unless the permission is already granted ([runtimeGranted]) and the notifications are switched off in the
 * system settings; then only the settings help.
 */
fun notificationStep(sdkInt: Int, runtimeGranted: Boolean): NotificationStep =
    if (sdkInt >= RUNTIME_NOTIFICATION_SDK && !runtimeGranted) NotificationStep.REQUEST_PERMISSION else NotificationStep.OPEN_SETTINGS

/**
 * True when the notification settings should open after the runtime dialog returned: the answer was "no" and the system
 * will not show the dialog again ([rationaleNeeded] false), so only the settings can still help (8.6: permanently
 * refused). After a first "no" the rationale flag is true and a second tap asks again.
 */
fun openSettingsAfterRequest(granted: Boolean, rationaleNeeded: Boolean): Boolean = !granted && !rationaleNeeded

/** The first Android version with the runtime permission for notifications. */
const val RUNTIME_NOTIFICATION_SDK = 33
