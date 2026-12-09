package de.lulurobb.nckalender.core.reminder

import de.lulurobb.nckalender.model.system.PermissionState

/** Port that reads the permissions reminders depend on (ER-07, 8.6). `:platform` asks the system. */
interface PermissionReader {
    /** Reads the current state; call again on every resume, the user can change it in the system settings. */
    fun read(): PermissionState
}

/** Reports everything as allowed. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpPermissionReader : PermissionReader {
    override fun read(): PermissionState = PermissionState(notificationsAllowed = true, exactAlarmsAllowed = true)
}
