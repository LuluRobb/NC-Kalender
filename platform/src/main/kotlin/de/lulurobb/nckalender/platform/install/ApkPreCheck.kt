package de.lulurobb.nckalender.platform.install

import android.content.Context
import android.content.pm.PackageManager
import de.lulurobb.nckalender.model.update.UpdateFailure
import java.io.File
import java.security.MessageDigest

/** What the pre-check compares of an APK file or of the installed app. */
internal data class ApkFacts(val packageName: String, val versionCode: Long, val signerDigests: Set<String>)

/** Reads [ApkFacts]; the device implementation asks the package manager, tests use fakes. */
internal interface ApkInspector {
    /** The facts of the APK file, or null when it cannot be read as an APK. */
    fun archive(file: File): ApkFacts?

    /** The facts of the installed app, or null when they cannot be read. */
    fun installed(): ApkFacts?
}

/**
 * Checks a downloaded APK before a session is opened, so the user gets a precise message instead of a generic install
 * failure (UP-05). Android checks the certificate again when it installs; this is not a replacement, only an earlier and
 * clearer answer. The app keeps no keys.
 */
internal object ApkPreCheck {

    /**
     * The failure to report, or null when the APK may be installed. Order: unreadable file or app
     * ([UpdateFailure.INSTALL_FAILED]), other package name ([UpdateFailure.WRONG_PACKAGE]), version code not higher than the
     * installed one ([UpdateFailure.NOT_NEWER]), other signing certificates ([UpdateFailure.SIGNATURE_MISMATCH]). An APK
     * without a readable certificate cannot be trusted and is [UpdateFailure.INSTALL_FAILED].
     */
    fun check(archive: ApkFacts?, installed: ApkFacts?, ownPackage: String): UpdateFailure? = when {
        archive == null || installed == null -> UpdateFailure.INSTALL_FAILED
        archive.packageName != ownPackage -> UpdateFailure.WRONG_PACKAGE
        archive.versionCode <= installed.versionCode -> UpdateFailure.NOT_NEWER
        archive.signerDigests.isEmpty() || installed.signerDigests.isEmpty() -> UpdateFailure.INSTALL_FAILED
        archive.signerDigests != installed.signerDigests -> UpdateFailure.SIGNATURE_MISMATCH
        else -> null
    }

    /** Lower-case hex SHA-256 of a certificate. */
    fun digest(certificate: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }
}

/** [ApkInspector] on `PackageManager.getPackageArchiveInfo` and `getPackageInfo` with the signing certificates. */
internal class PackageManagerApkInspector(private val context: Context) : ApkInspector {

    override fun archive(file: File): ApkFacts? = try {
        context.packageManager.getPackageArchiveInfo(file.path, flags())?.let(::toFacts)
    } catch (_: RuntimeException) {
        null
    }

    override fun installed(): ApkFacts? = try {
        toFacts(context.packageManager.getPackageInfo(context.packageName, flags()))
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun flags() = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())

    private fun toFacts(info: android.content.pm.PackageInfo): ApkFacts =
        ApkFacts(
            packageName = info.packageName.orEmpty(),
            versionCode = info.longVersionCode,
            signerDigests = info.signingInfo?.apkContentsSigners.orEmpty().map { ApkPreCheck.digest(it.toByteArray()) }.toSet(),
        )
}
