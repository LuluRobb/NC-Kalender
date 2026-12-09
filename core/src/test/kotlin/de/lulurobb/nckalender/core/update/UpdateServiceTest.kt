package de.lulurobb.nckalender.core.update

import de.lulurobb.nckalender.core.settings.InMemorySettingsStore
import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.sync.SyncScheduler
import de.lulurobb.nckalender.core.time.MutableClock
import de.lulurobb.nckalender.model.settings.SyncInterval
import de.lulurobb.nckalender.model.sync.SyncTrigger
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.remote.github.GitHubReleasesApi
import de.lulurobb.nckalender.remote.github.LatestRelease
import de.lulurobb.nckalender.remote.github.ReleaseAsset
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.RemoteFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Update check, throttle, download and installation (UP-01 to UP-05, docs/architektur.md 10.3). No request goes to GitHub: fakes of the ports. */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateServiceTest {

    private val repo = "example-owner/example-repo"
    private val t0 = Instant.parse("2026-12-09T08:00:00Z")
    private val apkBytes = 2048L

    private class FakeReleasesApi : GitHubReleasesApi {
        var result: DavResult<LatestRelease?> = DavResult.Ok(null)
        var gate: CompletableDeferred<Unit>? = null
        var failure: Exception? = null
        val repos = mutableListOf<String>()

        override suspend fun latest(repo: String): DavResult<LatestRelease?> {
            repos += repo
            failure?.let { throw it }
            gate?.await()
            return result
        }
    }

    private class FakeDownloader(private val bytes: Long) : ApkDownloader {
        var result: DownloadResult = DownloadResult.Done
        var writtenBytes: Long = bytes
        var gate: CompletableDeferred<Unit>? = null
        var failure: Exception? = null
        val urls = mutableListOf<String>()
        val targets = mutableListOf<File>()

        override suspend fun download(url: String, expectedBytes: Long, target: File, onProgress: (Float) -> Unit): DownloadResult {
            urls += url
            targets += target
            failure?.let { throw it }
            onProgress(0.5f)
            target.writeBytes(ByteArray(writtenBytes.toInt()))
            gate?.await()
            onProgress(1f)
            return result
        }
    }

    private class FakeInstaller : ApkInstaller {
        var allowed = true
        var result: InstallResult = InstallResult.Started
        val installed = mutableListOf<File>()
        var fileExistedAtInstall = false
        var gate: CompletableDeferred<Unit>? = null
        var failure: Exception? = null

        override suspend fun install(apk: File): InstallResult {
            installed += apk
            fileExistedAtInstall = apk.isFile
            failure?.let { throw it }
            gate?.await()
            return result
        }

        override fun canRequestInstalls(): Boolean = allowed
    }

    private object NoSyncScheduler : SyncScheduler {
        override fun requestSoon(trigger: SyncTrigger) = Unit
        override fun setInterval(interval: SyncInterval) = Unit
        override fun cancelAll() = Unit
    }

    private val api = FakeReleasesApi()
    private val downloader = FakeDownloader(apkBytes)
    private val installer = FakeInstaller()
    private val clock = MutableClock(t0)
    private val settings = SettingsService(InMemorySettingsStore(), NoSyncScheduler)
    private val store = InMemoryAvailableUpdateStore()
    private val directory: File = Files.createTempDirectory("nck-update").toFile().resolve("updates")

    @AfterTest
    fun cleanUp() {
        directory.parentFile.deleteRecursively()
    }

    private fun service(repository: String? = repo, installedVersion: String = "0.1.0") =
        UpdateService(repository, installedVersion, api, downloader, installer, settings, clock, directory, store, ioDispatcher = Dispatchers.Unconfined)

    private fun asset(name: String = "nc-kalender-0.2.0.apk", size: Long = apkBytes) =
        ReleaseAsset(name, size, "https://github.com/example-owner/example-repo/releases/download/v0.2.0/$name")

    private fun release(tag: String = "v0.2.0", assets: List<ReleaseAsset> = listOf(asset())) =
        LatestRelease(tag, "https://github.com/example-owner/example-repo/releases/tag/$tag", "2026-12-01T10:00:00Z", assets)

    private fun answer(release: LatestRelease?) {
        api.result = DavResult.Ok(release)
    }

    // ---- not configured ----

    @Test
    fun `UP-01 without a repository the state is not configured and nothing goes to the network`() = runTest {
        for (repository in listOf(null, "", "   ")) {
            val service = service(repository)
            assertEquals(UpdateState.NotConfigured, service.state.value)
            assertEquals(UpdateState.NotConfigured, service.checkOnStart())
            assertEquals(UpdateState.NotConfigured, service.checkNow())
            assertEquals(UpdateState.NotConfigured, service.update())
        }
        assertTrue(api.repos.isEmpty())
        assertTrue(downloader.urls.isEmpty())
        assertNull(settings.settings.value.lastUpdateCheckAt)
    }

    @Test
    fun `a configured service starts idle with the stored time of the last check`() = runTest {
        settings.setLastUpdateCheckAt(t0.minusSeconds(60).toEpochMilli())
        assertEquals(UpdateState.Idle(t0.minusSeconds(60)), service().state.value)
        assertEquals(UpdateState.Idle(t0.minusSeconds(60)), service(repository = " $repo ").state.value)
    }

    // ---- check ----

    @Test
    fun `UP-02 a newer final release with one apk is available with its version and size, and the check time is stored`() = runTest {
        answer(release("v0.2.0"))
        val state = service().checkNow()
        assertEquals(UpdateState.Available("0.2.0", apkBytes), state)
        assertEquals(listOf(repo), api.repos)
        assertEquals(t0.toEpochMilli(), settings.settings.value.lastUpdateCheckAt)
    }

    @Test
    fun `UP-01 the same or an older release means up to date, also without an apk`() = runTest {
        answer(release("v0.1.0"))
        assertEquals(UpdateState.UpToDate(t0), service().checkNow())
        answer(release("v0.0.9", emptyList()))
        assertEquals(UpdateState.UpToDate(t0), service().checkNow())
        answer(release("v0.1.0", listOf(asset("a.apk"), asset("b.apk"))))
        assertEquals(UpdateState.UpToDate(t0), service().checkNow())
    }

    @Test
    fun `the installed base version ignores the build suffix`() = runTest {
        answer(release("v0.1.0"))
        assertEquals(UpdateState.UpToDate(t0), service(installedVersion = "0.1.0-debug").checkNow())
        answer(release("v0.1.1"))
        assertIs<UpdateState.Available>(service(installedVersion = "0.1.0-debug").checkNow())
    }

    @Test
    fun `UP-05 a newer release without an apk asset fails with NO_APK, also with a zip or two apks`() = runTest {
        answer(release("v0.2.0", emptyList()))
        assertEquals(UpdateState.Failed(UpdateFailure.NO_APK), service().checkNow())
        answer(release("v0.2.0", listOf(ReleaseAsset("source.zip", 10, "https://github.com/x/y/archive/v0.2.0.zip"))))
        assertEquals(UpdateState.Failed(UpdateFailure.NO_APK), service().checkNow())
        answer(release("v0.2.0", listOf(asset("a.apk"), asset("b.apk"))))
        assertEquals(UpdateState.Failed(UpdateFailure.NO_APK), service().checkNow())
    }

    @Test
    fun `UP-04 no final release, or a tag that is no plain version, is NO_RELEASE and still counts as a check`() = runTest {
        answer(null)
        val service = service()
        assertEquals(UpdateState.Failed(UpdateFailure.NO_RELEASE), service.checkNow())
        assertEquals(t0.toEpochMilli(), settings.settings.value.lastUpdateCheckAt)
        answer(release("v0.3.0-beta1"))
        assertEquals(UpdateState.Failed(UpdateFailure.NO_RELEASE), service.checkNow())
        answer(release("nightly"))
        assertEquals(UpdateState.Failed(UpdateFailure.NO_RELEASE), service.checkNow())
    }

    @Test
    fun `UP-05 a failed request is OFFLINE and is not stored as a check`() = runTest {
        for (failure in listOf(RemoteFailure.Unreachable, RemoteFailure.Certificate, RemoteFailure.Throttled(60), RemoteFailure.ServerError(503))) {
            api.result = DavResult.Failed(failure)
            assertEquals(UpdateState.Failed(UpdateFailure.OFFLINE), service().checkNow(), failure.toString())
        }
        assertNull(settings.settings.value.lastUpdateCheckAt)
    }

    // ---- throttle ----

    @Test
    fun `UP-01 at the start the check runs at most once in 24 hours`() = runTest {
        answer(release("v0.1.0"))
        val service = service()
        assertEquals(UpdateState.UpToDate(t0), service.checkOnStart())
        assertEquals(1, api.repos.size)

        clock.advance(Duration.ofHours(23).plusMinutes(59))
        service.checkOnStart()
        assertEquals(1, api.repos.size, "23 h 59 min later: still throttled")

        clock.advance(Duration.ofMinutes(1))
        service.checkOnStart()
        assertEquals(2, api.repos.size, "24 h later: due")

        service.checkOnStart()
        assertEquals(2, api.repos.size, "and throttled again")
    }

    @Test
    fun `UP-01 the stored time of an earlier run throttles a new process, a failed check does not`() = runTest {
        settings.setLastUpdateCheckAt(t0.minus(Duration.ofHours(5)).toEpochMilli())
        service().checkOnStart()
        assertTrue(api.repos.isEmpty())

        settings.setLastUpdateCheckAt(null)
        api.result = DavResult.Failed(RemoteFailure.Unreachable)
        service().checkOnStart()
        service().checkOnStart()
        assertEquals(2, api.repos.size, "after a failed check the next start tries again")
    }

    @Test
    fun `UP-01 the button always checks, whatever the throttle says`() = runTest {
        answer(release("v0.1.0"))
        val service = service()
        service.checkOnStart()
        service.checkNow()
        service.checkNow()
        assertEquals(3, api.repos.size)
    }

    @Test
    fun `a clock that was set back before the last check does not block the check forever`() = runTest {
        settings.setLastUpdateCheckAt(t0.plus(Duration.ofDays(3)).toEpochMilli())
        answer(release("v0.1.0"))
        service().checkOnStart()
        assertEquals(1, api.repos.size)
    }

    @Test
    fun `a second call during a running check returns at once with the state Checking`() = runTest {
        api.gate = CompletableDeferred()
        answer(release("v0.2.0"))
        val service = service()
        val first = async { service.checkNow() }
        runCurrent()
        assertEquals(UpdateState.Checking, service.state.value)
        assertEquals(UpdateState.Checking, service.checkNow())
        assertEquals(1, api.repos.size)
        api.gate!!.complete(Unit)
        assertIs<UpdateState.Available>(first.await())
    }

    // ---- download and install ----

    private suspend fun availableService(): UpdateService {
        answer(release("v0.2.0"))
        return service().also { it.checkNow() }
    }

    @Test
    fun `UP-02 update downloads the apk to updates slash update apk and hands it to the installer`() = runTest {
        val service = availableService()
        val seen = mutableListOf<UpdateState>()
        val watcher = launch(Dispatchers.Unconfined) { service.state.collect { seen += it } }

        val state = service.update()
        watcher.cancelAndJoin()

        assertEquals(UpdateState.Installing("0.2.0"), state)
        assertEquals(listOf(asset().downloadUrl), downloader.urls)
        assertEquals(File(directory, "update.apk"), installer.installed.single())
        assertTrue(installer.fileExistedAtInstall)
        assertTrue(seen.any { it is UpdateState.Downloading }, "progress is reported")
        assertTrue(seen.contains(UpdateState.Installing("0.2.0")))
        assertTrue(File(directory, "update.apk").isFile, "the system may still read the file")
        service.cleanUp()
        assertFalse(File(directory, "update.apk").exists(), "removed at the next start")
    }

    @Test
    fun `UP-03 without the permission to install nothing is downloaded, with it the second call goes on`() = runTest {
        val service = availableService()
        installer.allowed = false
        assertEquals(UpdateState.NeedsInstallPermission("0.2.0"), service.update())
        assertTrue(downloader.urls.isEmpty())
        assertTrue(installer.installed.isEmpty())

        installer.allowed = true
        assertEquals(UpdateState.Installing("0.2.0"), service.update())
        assertEquals(1, installer.installed.size)
    }

    @Test
    fun `UP-02 update without a known release checks first, and stops if there is nothing to install`() = runTest {
        answer(release("v0.1.0"))
        val service = service()
        assertEquals(UpdateState.UpToDate(t0), service.update())
        assertTrue(downloader.urls.isEmpty())

        answer(release("v0.2.0"))
        assertEquals(UpdateState.Installing("0.2.0"), service().update())
    }

    @Test
    fun `UP-05 a failed download ends in Failed, removes the partial file and a new try works`() = runTest {
        val service = availableService()
        downloader.result = DownloadResult.Failed(UpdateFailure.OFFLINE)
        assertEquals(UpdateState.Failed(UpdateFailure.OFFLINE), service.update())
        assertFalse(File(directory, "update.apk").exists())
        assertTrue(installer.installed.isEmpty())

        downloader.result = DownloadResult.Done
        assertEquals(UpdateState.Installing("0.2.0"), service.update())
    }

    @Test
    fun `UP-05 a file of the wrong size is refused`() = runTest {
        val service = availableService()
        downloader.writtenBytes = apkBytes - 1
        assertEquals(UpdateState.Failed(UpdateFailure.DOWNLOAD), service.update())
        assertFalse(File(directory, "update.apk").exists())
        assertTrue(installer.installed.isEmpty())
    }

    @Test
    fun `10-3 an asset over 100 MB is not downloaded`() = runTest {
        answer(release("v0.2.0", listOf(asset(size = UpdateService.MAX_APK_BYTES + 1))))
        val service = service()
        service.checkNow()
        assertEquals(UpdateState.Failed(UpdateFailure.DOWNLOAD), service.update())
        assertTrue(downloader.urls.isEmpty())
    }

    @Test
    fun `UP-05 an installation that fails or is cancelled ends in Failed with the reason and removes the file`() = runTest {
        val service = availableService()
        for (reason in listOf(UpdateFailure.SIGNATURE_MISMATCH, UpdateFailure.WRONG_PACKAGE, UpdateFailure.NOT_NEWER, UpdateFailure.INSTALL_FAILED, UpdateFailure.CANCELLED)) {
            installer.result = InstallResult.Failed(reason)
            assertEquals(UpdateState.Failed(reason), service.update(), reason.name)
            assertFalse(File(directory, "update.apk").exists())
        }
    }

    @Test
    fun `cancelling the download puts the state back to available and removes the file`() = runTest {
        val service = availableService()
        downloader.gate = CompletableDeferred()
        val job = launch { service.update() }
        runCurrent()
        assertIs<UpdateState.Downloading>(service.state.value)
        job.cancelAndJoin()
        advanceUntilIdle()
        assertEquals(UpdateState.Available("0.2.0", apkBytes), service.state.value)
        assertFalse(File(directory, "update.apk").exists())
        downloader.gate = null
        assertEquals(UpdateState.Installing("0.2.0"), service.update(), "the lock is free again")
    }

    @Test
    fun `an unreadable installed version is refused at construction`() {
        val failure = runCatching { service(installedVersion = "debug") }.exceptionOrNull()
        assertIs<IllegalArgumentException>(failure)
    }

    // ---- review ----

    @Test
    fun `UP-02 the available version survives a restart within the throttle, and goes when it is no longer newer`() = runTest {
        answer(release("v0.2.0"))
        service().checkNow()
        assertEquals(UpdateState.Available("0.2.0", apkBytes), service().state.value, "a new process, no request")
        assertEquals(1, api.repos.size)

        assertEquals(UpdateState.Idle(t0), service(installedVersion = "0.2.0").state.value, "the app was updated meanwhile")
        assertNull(store.load(), "and the stale hint is removed")

        answer(release("v0.2.0"))
        service().checkNow()
        answer(release("v0.2.0", listOf(asset("a.apk"), asset("b.apk"))))
        service().checkNow()
        assertNull(store.load(), "NO_APK is not available")
    }

    @Test
    fun `UP-02 update after a restart checks once more before it downloads`() = runTest {
        answer(release("v0.2.0"))
        service().checkNow()
        val restarted = service()
        assertEquals(1, api.repos.size)
        assertEquals(UpdateState.Installing("0.2.0"), restarted.update())
        assertEquals(2, api.repos.size)
    }

    @Test
    fun `an exception of the client never leaves the state at Checking`() = runTest {
        api.failure = IllegalStateException("client broke")
        val service = service()
        assertEquals(UpdateState.Failed(UpdateFailure.OFFLINE), service.checkNow())
        assertEquals(UpdateState.Failed(UpdateFailure.OFFLINE), service.state.value)
        api.failure = null
        answer(release("v0.2.0"))
        assertIs<UpdateState.Available>(service.checkNow(), "and the lock is free again")
    }

    @Test
    fun `an installed pre-release is updated to the final release of the same number`() = runTest {
        answer(release("v0.2.0"))
        assertIs<UpdateState.Available>(service(installedVersion = "0.2.0-beta1").checkNow())
        assertEquals(UpdateState.UpToDate(t0), service(installedVersion = "0.2.0-debug").checkNow())
    }

    @Test
    fun `UP-02 a download address that is not https is refused before the port is called`() = runTest {
        answer(release("v0.2.0", listOf(ReleaseAsset("a.apk", apkBytes, "http://github.com/x/y/a.apk"))))
        val service = service()
        service.checkNow()
        assertEquals(UpdateState.Failed(UpdateFailure.DOWNLOAD), service.update())
        assertTrue(downloader.urls.isEmpty())
    }

    @Test
    fun `UP-05 a downloader or installer that throws ends in Failed, and only the download failure removes the file`() = runTest {
        val service = availableService()
        downloader.failure = IllegalStateException("disk")
        assertEquals(UpdateState.Failed(UpdateFailure.DOWNLOAD), service.update())
        assertFalse(File(directory, "update.apk").exists())

        downloader.failure = null
        installer.failure = IllegalStateException("installer")
        assertEquals(UpdateState.Failed(UpdateFailure.INSTALL_FAILED), service.update())
        assertTrue(File(directory, "update.apk").exists(), "the installer may still read it: cleanUp() removes it at the next start")
        installer.failure = null
        service.cleanUp()
        assertFalse(File(directory, "update.apk").exists())
    }

    @Test
    fun `the file stays when the installation is cancelled, and cleanUp leaves it alone while an update runs`() = runTest {
        val service = availableService()
        installer.gate = CompletableDeferred()
        val job = launch { service.update() }
        runCurrent()
        assertEquals(UpdateState.Installing("0.2.0"), service.state.value)
        service.cleanUp()
        assertTrue(File(directory, "update.apk").exists(), "an update is running")
        job.cancelAndJoin()
        assertTrue(File(directory, "update.apk").exists(), "the installer may still read it")
        assertEquals(UpdateState.Available("0.2.0", apkBytes), service.state.value)
        service.cleanUp()
        assertFalse(File(directory, "update.apk").exists())
    }
}
