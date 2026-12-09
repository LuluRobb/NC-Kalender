package de.lulurobb.nckalender.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import java.time.Instant
import java.time.LocalDate

/**
 * What the about page shows of the build (10.5): [version] is the version name, [buildDate] the day of the build and
 * [commit] the short commit id; both are null for a local build (empty build fields).
 */
data class AboutInfo(val version: String, val buildDate: LocalDate?, val commit: String?)

/**
 * The [AboutInfo] from the build fields: [buildTime] is an ISO-8601 instant or empty, [commit] a hex id or empty (10.5,
 * `app/build.gradle.kts`). An unreadable time counts as unknown; the commit is cut to 7 characters.
 */
fun aboutInfo(version: String, buildTime: String, commit: String, time: TimeSource = TimeSource()): AboutInfo {
    val date = buildTime.takeIf { it.isNotBlank() }?.let { raw ->
        try {
            time.local(Instant.parse(raw.trim())).toLocalDate()
        } catch (_: java.time.format.DateTimeParseException) {
            null
        }
    }
    return AboutInfo(version, date, commit.trim().takeIf { it.isNotEmpty() }?.take(COMMIT_LENGTH))
}

private const val COMMIT_LENGTH = 7

/**
 * "Über die App" (10.5, DESIGN 5.11): version, build and commit when known, the license GPLv3, the hint that the app
 * is unofficial, and the entry to the open source licenses.
 */
@Composable
fun AboutScreen(
    info: AboutInfo,
    onOpenLicenses: () -> Unit,
    onBack: () -> Unit,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
) {
    SettingsScrollPage(settingsPageTitle(SettingsPage.ABOUT), onBack, bottomBarHeight, modifier) {
        val rows = buildList {
            add(stringResource(R.string.about_key_version) to info.version)
            info.buildDate?.let { add(stringResource(R.string.about_key_build) to formatLongDate(it)) }
            info.commit?.let { add(stringResource(R.string.about_key_commit) to it) }
            add(stringResource(R.string.about_key_license) to stringResource(R.string.about_license_value))
        }
        KeyValueGroup(rows)
        Text(
            stringResource(R.string.about_note),
            style = NcTheme.type.bodySmall,
            color = NcTheme.colors.label2,
            modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 16.dp, bottom = 8.dp),
        )
        NcGroup(Modifier.padding(top = 8.dp)) {
            NcListRow(
                title = stringResource(R.string.about_open_licenses),
                subtitle = stringResource(R.string.about_open_licenses_hint),
                onClick = onOpenLicenses,
                trailing = { NcIcon(NcIcons.ChevronRight, contentDescription = null, tint = NcTheme.colors.label3, size = 20.dp) },
            )
        }
    }
}
