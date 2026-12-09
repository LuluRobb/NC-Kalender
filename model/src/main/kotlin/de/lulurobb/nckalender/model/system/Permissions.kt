package de.lulurobb.nckalender.model.system

/** Permissions the reminders depend on (ER-07). */
data class PermissionState(val notificationsAllowed: Boolean, val exactAlarmsAllowed: Boolean)
