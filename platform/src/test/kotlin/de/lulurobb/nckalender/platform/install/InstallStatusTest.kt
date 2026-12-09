package de.lulurobb.nckalender.platform.install

import android.content.pm.PackageInstaller
import de.lulurobb.nckalender.core.update.InstallResult
import de.lulurobb.nckalender.model.update.UpdateFailure
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InstallStatusTest {

    @TempDir
    lateinit var dir: File

    private fun failed(reason: UpdateFailure) = InstallStep.Done(InstallResult.Failed(reason))

    // ---- status mapping ----

    @Test
    fun `UP-02 success means the installation started`() {
        assertEquals(InstallStep.Done(InstallResult.Started), InstallStatus.step(PackageInstaller.STATUS_SUCCESS, confirmationShown = true))
    }

    @Test
    fun `UP-02 the system confirmation is not a result, the call keeps waiting`() {
        assertEquals(InstallStep.NeedsUserAction, InstallStatus.step(PackageInstaller.STATUS_PENDING_USER_ACTION, confirmationShown = false))
    }

    @Test
    fun `UP-05 aborted is cancelled only if the confirmation was really offered`() {
        assertEquals(failed(UpdateFailure.CANCELLED), InstallStatus.step(PackageInstaller.STATUS_FAILURE_ABORTED, confirmationShown = true))
        // Without a confirmation an abort comes from a verifier (Play Protect) and is a failure, not a user choice.
        assertEquals(failed(UpdateFailure.INSTALL_FAILED), InstallStatus.step(PackageInstaller.STATUS_FAILURE_ABORTED, confirmationShown = false))
    }

    @Test
    fun `UP-05 a conflict is the signature case`() {
        assertEquals(failed(UpdateFailure.SIGNATURE_MISMATCH), InstallStatus.step(PackageInstaller.STATUS_FAILURE_CONFLICT, confirmationShown = true))
    }

    @Test
    fun `UP-05 incompatible with the device is not a signature problem`() {
        assertEquals(failed(UpdateFailure.INSTALL_FAILED), InstallStatus.step(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, confirmationShown = true))
    }

    @Test
    fun `UP-05 every other failure is an install failure`() {
        for (status in listOf(
            PackageInstaller.STATUS_FAILURE,
            PackageInstaller.STATUS_FAILURE_BLOCKED,
            PackageInstaller.STATUS_FAILURE_INVALID,
            PackageInstaller.STATUS_FAILURE_STORAGE,
            999,
            -5,
        )) {
            assertEquals(failed(UpdateFailure.INSTALL_FAILED), InstallStatus.step(status, true), "status $status")
        }
    }

    // ---- waiting for the session (B1) ----

    private fun channel(vararg events: InstallEvent) = Channel<InstallEvent>(Channel.UNLIMITED).also { c -> events.forEach { c.trySend(it) } }

    @Test
    fun `the wait ends with the first final status`() = runTest {
        val events = channel(InstallEvent.Status(PackageInstaller.STATUS_SUCCESS))

        assertEquals(InstallResult.Started, InstallStatus.await(events, 1_000))
    }

    @Test
    fun `after the confirmation the user cancelling is cancelled`() = runTest {
        val events = channel(
            InstallEvent.ConfirmationShown,
            InstallEvent.Status(PackageInstaller.STATUS_PENDING_USER_ACTION),
            InstallEvent.Status(PackageInstaller.STATUS_FAILURE_ABORTED),
        )

        assertEquals(InstallResult.Failed(UpdateFailure.CANCELLED), InstallStatus.await(events, 1_000))
    }

    @Test
    fun `an abort without a shown confirmation is a failure`() = runTest {
        val events = channel(InstallEvent.Status(PackageInstaller.STATUS_FAILURE_ABORTED))

        assertEquals(InstallResult.Failed(UpdateFailure.INSTALL_FAILED), InstallStatus.await(events, 1_000))
    }

    @Test
    fun `no answer within the timeout after the confirmation ends in a failure instead of waiting forever`() = runTest {
        val events = channel(InstallEvent.ConfirmationShown, InstallEvent.Status(PackageInstaller.STATUS_PENDING_USER_ACTION))

        assertEquals(InstallResult.Failed(UpdateFailure.INSTALL_FAILED), InstallStatus.await(events, InstallStatus.EVENT_TIMEOUT_MILLIS))
    }

    @Test
    fun `silence from the start ends in a failure and the timeout is two minutes`() = runTest {
        assertEquals(120_000L, InstallStatus.EVENT_TIMEOUT_MILLIS)
        assertEquals(InstallResult.Failed(UpdateFailure.INSTALL_FAILED), InstallStatus.await(channel(), InstallStatus.EVENT_TIMEOUT_MILLIS))
    }

    // ---- how the confirmation is offered (B1) ----

    @Test
    fun `the confirmation is started in the foreground and posted as a notification in the background`() {
        assertEquals(ConfirmationRoute.START_ACTIVITY, ConfirmationRoute.choose(appInForeground = true))
        assertEquals(ConfirmationRoute.NOTIFICATION, ConfirmationRoute.choose(appInForeground = false))
    }

    // ---- pre-check of the downloaded APK (B2) ----

    private val installed = ApkFacts("de.lulurobb.nckalender", 10, setOf("aa11"))

    private fun archive(
        packageName: String = "de.lulurobb.nckalender",
        versionCode: Long = 11,
        signers: Set<String> = setOf("aa11"),
    ) = ApkFacts(packageName, versionCode, signers)

    private fun check(archive: ApkFacts?, installed: ApkFacts? = this.installed) =
        ApkPreCheck.check(archive, installed, "de.lulurobb.nckalender")

    @Test
    fun `a newer APK of this app with the same certificate passes`() {
        assertEquals(null, check(archive()))
    }

    @Test
    fun `UP-05 an unreadable file or app is an install failure`() {
        assertEquals(UpdateFailure.INSTALL_FAILED, check(null))
        assertEquals(UpdateFailure.INSTALL_FAILED, check(archive(), installed = null))
    }

    @Test
    fun `UP-05 another package name is refused first`() {
        assertEquals(UpdateFailure.WRONG_PACKAGE, check(archive(packageName = "org.example.other", versionCode = 1, signers = setOf("zz"))))
    }

    @Test
    fun `UP-05 a version that is not higher is refused`() {
        assertEquals(UpdateFailure.NOT_NEWER, check(archive(versionCode = 10)))
        assertEquals(UpdateFailure.NOT_NEWER, check(archive(versionCode = 3)))
    }

    @Test
    fun `UP-05 other signing certificates are refused`() {
        assertEquals(UpdateFailure.SIGNATURE_MISMATCH, check(archive(signers = setOf("bb22"))))
        assertEquals(UpdateFailure.SIGNATURE_MISMATCH, check(archive(signers = setOf("aa11", "bb22"))))
    }

    @Test
    fun `an APK without a readable certificate cannot be trusted`() {
        assertEquals(UpdateFailure.INSTALL_FAILED, check(archive(signers = emptySet())))
        assertEquals(UpdateFailure.INSTALL_FAILED, check(archive(), installed = installed.copy(signerDigests = emptySet())))
    }

    @Test
    fun `the certificate digest is the lower-case hex SHA-256`() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ApkPreCheck.digest("abc".toByteArray()))
    }

    // ---- leftover update files (B9) ----

    @Test
    fun `leftover update files are deleted and a missing folder is fine`() {
        val updates = File(dir, "updates")
        assertTrue(UpdateCache.cleanUp(updates))

        File(updates, "sub").mkdirs()
        File(updates, "update.apk").writeText("apk")
        File(updates, "sub/part.tmp").writeText("x")

        assertTrue(UpdateCache.cleanUp(updates))
        assertFalse(updates.exists())
    }
}
