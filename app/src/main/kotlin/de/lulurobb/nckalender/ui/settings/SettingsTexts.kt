package de.lulurobb.nckalender.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.settings.AccentSource
import de.lulurobb.nckalender.model.settings.DefaultAllDayReminder
import de.lulurobb.nckalender.model.settings.DefaultTimedReminder
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.settings.ThemeMode
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.model.sync.Notice
import de.lulurobb.nckalender.model.sync.NoticeKind
import de.lulurobb.nckalender.model.sync.SyncOutcome
import de.lulurobb.nckalender.model.sync.SyncProblem
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.ui.calendar.formatDe

/* The texts of the settings values (strings_settings.xml); the state holders only deal in enums and numbers (DA-03). */

/**
 * A string with numbers, filled with the German locale (DA-03, the app is German only): the resource is read without
 * arguments and formatted here, so the digits do not depend on the device language.
 */
@Composable
internal fun germanString(@StringRes id: Int, vararg args: Any?): String = stringResource(id).formatDe(*args)

/** The plural for [count] filled with the German locale; [args] are the placeholders in order (usually [count] among them). */
@Composable
internal fun germanPlural(@PluralsRes id: Int, count: Int, vararg args: Any?): String = pluralStringResource(id, count).formatDe(*args)

@Composable
internal fun themeText(mode: ThemeMode): String = stringResource(
    when (mode) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
    },
)

@Composable
internal fun accentSourceText(source: AccentSource): String = stringResource(
    when (source) {
        AccentSource.NEXTCLOUD -> R.string.settings_accent_nextcloud
        AccentSource.WALLPAPER -> R.string.settings_accent_wallpaper
        AccentSource.DEFAULT -> R.string.settings_accent_default
    },
)

@Composable
internal fun weekStartText(start: WeekStart): String = stringResource(
    when (start) {
        WeekStart.MONDAY -> R.string.settings_week_start_monday
        WeekStart.SATURDAY -> R.string.settings_week_start_saturday
        WeekStart.SUNDAY -> R.string.settings_week_start_sunday
    },
)

/** The value line of the "Berechtigungen" row on the root. */
@Composable
internal fun permissionSummaryText(summary: PermissionSummary): String = stringResource(
    when (summary) {
        PermissionSummary.ALL_ALLOWED -> R.string.settings_value_permissions_ok
        PermissionSummary.NOTIFICATIONS_MISSING -> R.string.settings_value_permissions_notifications
        PermissionSummary.EXACT_ALARMS_MISSING -> R.string.settings_value_permissions_alarms
        PermissionSummary.BOTH_MISSING -> R.string.settings_value_permissions_both
    },
)

@Composable
internal fun durationText(minutes: Int): String = germanString(R.string.settings_duration_minutes, minutes)

@Composable
internal fun timedReminderText(value: DefaultTimedReminder): String = stringResource(
    when (value) {
        DefaultTimedReminder.NONE -> R.string.settings_reminder_none
        DefaultTimedReminder.AT_START -> R.string.settings_reminder_at_start
        DefaultTimedReminder.MINUTES_5 -> R.string.settings_reminder_minutes_5
        DefaultTimedReminder.MINUTES_10 -> R.string.settings_reminder_minutes_10
        DefaultTimedReminder.MINUTES_15 -> R.string.settings_reminder_minutes_15
        DefaultTimedReminder.MINUTES_30 -> R.string.settings_reminder_minutes_30
        DefaultTimedReminder.HOUR_1 -> R.string.settings_reminder_hour_1
        DefaultTimedReminder.DAY_1 -> R.string.settings_reminder_day_1
    },
)

@Composable
internal fun allDayReminderText(value: DefaultAllDayReminder): String = stringResource(
    when (value) {
        DefaultAllDayReminder.NONE -> R.string.settings_reminder_none
        DefaultAllDayReminder.SAME_DAY_9 -> R.string.settings_reminder_same_day_9
        DefaultAllDayReminder.DAY_BEFORE_9 -> R.string.settings_reminder_day_before_9
        DefaultAllDayReminder.DAY_BEFORE_18 -> R.string.settings_reminder_day_before_18
    },
)

@Composable
internal fun intervalText(interval: SyncInterval): String = stringResource(
    when (interval) {
        SyncInterval.MIN_15 -> R.string.sync_interval_15
        SyncInterval.HOUR_1 -> R.string.sync_interval_60
        SyncInterval.MANUAL -> R.string.sync_interval_manual
    },
)

@Composable
internal fun syncIssueText(issue: SyncIssue): String = when (issue) {
    SyncIssue.None -> stringResource(R.string.sync_error_none)
    SyncIssue.AuthRejected -> stringResource(R.string.sync_error_auth)
    SyncIssue.Offline -> stringResource(R.string.sync_error_offline)
    SyncIssue.UploadFailed -> stringResource(R.string.sync_error_upload)
    is SyncIssue.Problem -> stringResource(
        when (issue.problem) {
            SyncProblem.AUTH_INVALID -> R.string.sync_problem_auth
            SyncProblem.CERTIFICATE -> R.string.sync_problem_certificate
            SyncProblem.FORBIDDEN -> R.string.sync_problem_forbidden
            SyncProblem.CALENDAR_GONE -> R.string.sync_problem_calendar_gone
            SyncProblem.SERVER_ERROR -> R.string.sync_problem_server_error
            SyncProblem.THROTTLED -> R.string.sync_problem_throttled
            SyncProblem.STORAGE_FULL -> R.string.sync_problem_storage_full
            SyncProblem.PROTOCOL -> R.string.sync_problem_protocol
        },
    )
}

/** "Erfolgreich, 2 hochgeladen, 3 geladen" for the last run (7.10). */
@Composable
internal fun runSummaryText(run: RunSummary): String {
    val outcome = stringResource(
        when (run.outcome) {
            SyncOutcome.SUCCESS -> R.string.sync_outcome_success
            SyncOutcome.PARTIAL -> R.string.sync_outcome_partial
            SyncOutcome.OFFLINE -> R.string.sync_outcome_offline
            SyncOutcome.AUTH_INVALID -> R.string.sync_outcome_auth
            SyncOutcome.FAILED -> R.string.sync_outcome_failed
            SyncOutcome.NO_ACCOUNT -> R.string.sync_outcome_no_account
        },
    )
    return stringResource(
        R.string.sync_run_summary,
        outcome,
        germanPlural(R.plurals.sync_run_uploaded, run.uploaded, run.uploaded),
        germanPlural(R.plurals.sync_run_downloaded, run.downloaded, run.downloaded),
    )
}

/** The text of a note in the sync details (SY-07). */
@Composable
internal fun noticeText(notice: Notice): String = when (notice.kind) {
    NoticeKind.CALENDAR_GONE -> {
        val gone = stringResource(R.string.sync_notice_calendar_gone, notice.calendarName ?: stringResource(R.string.sync_notice_unnamed_calendar))
        if (notice.count > 0) gone + " " + germanPlural(R.plurals.sync_notice_dropped, notice.count, notice.count) else gone
    }
    NoticeKind.WRITE_REVOKED -> germanPlural(
        R.plurals.sync_notice_write_revoked,
        notice.count,
        notice.calendarName ?: stringResource(R.string.sync_notice_unnamed_calendar),
        notice.count,
    )
    NoticeKind.OBJECT_REJECTED -> stringResource(R.string.sync_notice_rejected, notice.eventTitle.orEmpty())
}

/** The explanation of a failed update (UP-05). */
@Composable
internal fun updateFailureText(reason: UpdateFailure): String = stringResource(
    when (reason) {
        UpdateFailure.OFFLINE -> R.string.update_failed_offline
        UpdateFailure.NO_RELEASE -> R.string.update_failed_no_release
        UpdateFailure.NO_APK -> R.string.update_failed_no_apk
        UpdateFailure.DOWNLOAD -> R.string.update_failed_download
        UpdateFailure.NOT_NEWER -> R.string.update_failed_not_newer
        UpdateFailure.WRONG_PACKAGE -> R.string.update_failed_wrong_package
        UpdateFailure.SIGNATURE_MISMATCH -> R.string.update_failed_signature
        UpdateFailure.INSTALL_FAILED -> R.string.update_failed_install
        UpdateFailure.CANCELLED -> R.string.update_failed_cancelled
    },
)

/** "12,3 MB" or "640 KB". */
@Composable
internal fun sizeLabel(bytes: Long): String {
    val size = sizeText(bytes)
    return stringResource(if (size.megabytes) R.string.update_size_mb else R.string.update_size_kb, size.value)
}
