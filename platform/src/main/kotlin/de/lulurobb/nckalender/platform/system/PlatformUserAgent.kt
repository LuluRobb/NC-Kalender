package de.lulurobb.nckalender.platform.system

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import de.lulurobb.nckalender.remote.http.UserAgent

/**
 * The User-Agent of all requests (7.1): `NC Kalender/<versionName> (Android <release>; <model>)`. Nextcloud shows it as
 * the device name of the app password, so it carries the app version and the phone model and nothing from the account.
 * The text is cleaned by [UserAgent.build] (printable ASCII only, at most 128 characters).
 */
object PlatformUserAgent {

    /** The User-Agent of this installation. */
    fun create(context: Context): String = compose(versionName(context), Build.VERSION.RELEASE, Build.MODEL)

    /** Builds the text from values that may be missing; a missing value becomes `unknown`. */
    internal fun compose(versionName: String?, androidRelease: String?, deviceModel: String?): String =
        UserAgent.build(versionName.orEmpty(), androidRelease.orEmpty(), deviceModel.orEmpty())

    /** The version name of the installed app (`0.1.0-dev`), or `0.0.0` if it cannot be read. */
    fun installedVersion(context: Context): String = versionName(context) ?: "0.0.0"

    private fun versionName(context: Context): String? = try {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)).versionName
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
