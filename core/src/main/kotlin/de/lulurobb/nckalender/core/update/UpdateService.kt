package de.lulurobb.nckalender.core.update

import de.lulurobb.nckalender.core.settings.SettingsService
import de.lulurobb.nckalender.core.time.TimeSource
import de.lulurobb.nckalender.model.update.UpdateFailure
import de.lulurobb.nckalender.model.update.UpdateState
import de.lulurobb.nckalender.remote.github.GitHubReleasesApi
import de.lulurobb.nckalender.remote.github.LatestRelease
import de.lulurobb.nckalender.remote.github.ReleaseAsset
import de.lulurobb.nckalender.remote.http.DavResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * Update check against the GitHub releases of the project and download and installation of the new APK (UP-01 to UP-05,
 * docs/architektur.md 10.3). Pure logic: the network, the download and the system installer are the ports
 * [GitHubReleasesApi], [ApkDownloader] and [ApkInstaller].
 *
 * **Not configured is a normal state.** Without a repository ([repo] null or blank, `BuildConfig.UPDATE_REPO`) the state is
 * [UpdateState.NotConfigured] and no call to the network is ever made (10.3).
 *
 * **Check (UP-01, UP-04).** [checkOnStart] asks at most once per 24 hours (`lastUpdateCheckAt` of the settings), [checkNow]
 * always asks (button in the settings). Only the final release the API names is looked at; its tag `vX.Y.Z` is compared
 * numerically with the installed base version ([AppVersion]). A tag that is not a plain version (a pre-release suffix, text)
 * counts as "no release". Result: [UpdateState.Available] with the version (and the size of the APK) if the release is newer
 * and has exactly one APK, [UpdateState.UpToDate] if it is not newer, [UpdateFailure.NO_APK] if it is newer but has no (or
 * several) APK asset, [UpdateFailure.NO_RELEASE] if there is no final release, [UpdateFailure.OFFLINE] for every failure of the
 * request itself (the fixed set of [UpdateFailure] has no separate class for a rate limit or a certificate problem). The time
 * of the check is stored only for an answer from GitHub, so a failed check is repeated at the next start.
 *
 * **Install (UP-02, UP-03, UP-05).** [update] first asks the installer for the permission to install packages and answers
 * [UpdateState.NeedsInstallPermission] if it is missing (the UI explains and opens the system setting, then calls [update]
 * again). Then it downloads to `updates/update.apk` in [updateDirectory] (at most 100 MB, the size must match the asset),
 * and hands the file to the installer. The checks of the package name, the version code and the signing certificate of the
 * file (UP-05) need Android and belong to the [ApkInstaller], which reports them as a failed result. Every failure ends in
 * [UpdateState.Failed], the installed version is untouched and the partial file is removed; a new [update] tries again.
 * After [InstallResult.Started] the state stays [UpdateState.Installing] until the system replaces the app.
 *
 * One operation runs at a time: a call during a running operation returns the current state at once.
 *
 * @param repo `owner/repo`, null or blank = not configured.
 * @param installedVersion `BuildConfig.VERSION_NAME`; a suffix such as `-debug` is ignored.
 * @param updateDirectory `cacheDir/updates`, created on demand.
 */
class UpdateService(
    repo: String?,
    installedVersion: String,
    private val releases: GitHubReleasesApi,
    private val downloader: ApkDownloader,
    private val installer: ApkInstaller,
    private val settings: SettingsService,
    private val time: TimeSource,
    private val updateDirectory: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val repository: String? = repo?.trim()?.takeIf { it.isNotEmpty() }
    private val installed: AppVersion =
        requireNotNull(AppVersion.parseInstalled(installedVersion)) { "The installed version is not a number like 1.2.3" }

    private val busy = Mutex()
    private val mutableState = MutableStateFlow(initialState())

    /** The state of the check and of the installation, as the settings screen shows it (UP-01 to UP-05). */
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()

    /** The release the state [UpdateState.Available] (or a later state) is about; kept for [update]. */
    @Volatile
    private var pending: LatestRelease? = null

    private fun initialState(): UpdateState =
        if (repository == null) UpdateState.NotConfigured else UpdateState.Idle(settings.settings.value.lastUpdateCheckAt?.let(Instant::ofEpochMilli))

    // ---- check ----

    /**
     * The check at app start (UP-01): asks GitHub only if the last answer is 24 hours old or older (or if the clock was set
     * back before it). Otherwise it returns the current state without a request.
     */
    suspend fun checkOnStart(): UpdateState {
        if (repository == null) return mutableState.value
        val last = settings.settings.value.lastUpdateCheckAt
        val now = time.now().toEpochMilli()
        if (last != null && last <= now && now - last < CHECK_INTERVAL.toMillis()) return mutableState.value
        return checkNow()
    }

    /** The check on demand (UP-01): always asks GitHub, if a repository is configured. */
    suspend fun checkNow(): UpdateState {
        if (repository == null) return mutableState.value
        if (!busy.tryLock()) return mutableState.value
        try {
            return runCheck(repository)
        } finally {
            busy.unlock()
        }
    }

    private suspend fun runCheck(repo: String): UpdateState {
        val before = mutableState.value
        mutableState.value = UpdateState.Checking
        val result = try {
            releases.latest(repo)
        } catch (e: CancellationException) {
            mutableState.value = before
            throw e
        }
        val release = when (result) {
            is DavResult.Failed -> return setState(UpdateState.Failed(UpdateFailure.OFFLINE))
            is DavResult.Ok -> result.value
        }
        val checkedAt = time.now()
        settings.setLastUpdateCheckAt(checkedAt.toEpochMilli())
        pending = null
        val version = release?.let { AppVersion.parseTag(it.tagName) }
        if (release == null || version == null) return setState(UpdateState.Failed(UpdateFailure.NO_RELEASE))
        if (version <= installed) return setState(UpdateState.UpToDate(checkedAt))
        val asset = release.apkAsset ?: return setState(UpdateState.Failed(UpdateFailure.NO_APK))
        pending = release
        return setState(UpdateState.Available(version.toString(), asset.sizeBytes))
    }

    // ---- download and install ----

    /**
     * "Aktualisieren" (UP-02): needs the permission to install packages (UP-03), downloads the APK and starts the
     * installation. Without a known release it checks first. Returns the state it ends in (see the class description).
     */
    suspend fun update(): UpdateState {
        val repo = repository ?: return mutableState.value
        if (!busy.tryLock()) return mutableState.value
        try {
            if (pending == null) {
                val checked = runCheck(repo)
                if (checked !is UpdateState.Available) return checked
            }
            val release = pending ?: return mutableState.value
            val asset = release.apkAsset ?: return setState(UpdateState.Failed(UpdateFailure.NO_APK))
            val version = AppVersion.parseTag(release.tagName)?.toString() ?: return setState(UpdateState.Failed(UpdateFailure.NO_RELEASE))
            if (!installer.canRequestInstalls()) return setState(UpdateState.NeedsInstallPermission(version))
            return downloadAndInstall(asset, version)
        } finally {
            busy.unlock()
        }
    }

    private suspend fun downloadAndInstall(asset: ReleaseAsset, version: String): UpdateState {
        if (asset.sizeBytes > MAX_APK_BYTES) return setState(UpdateState.Failed(UpdateFailure.DOWNLOAD))
        val target = File(updateDirectory, APK_NAME)
        var started = false
        try {
            val prepared = withContext(ioDispatcher) { updateDirectory.mkdirs() || updateDirectory.isDirectory }
            if (!prepared) return setState(UpdateState.Failed(UpdateFailure.DOWNLOAD))
            withContext(ioDispatcher) { target.delete() }
            mutableState.value = UpdateState.Downloading(version, 0f)
            val downloaded = downloader.download(asset.downloadUrl, asset.sizeBytes, target) { fraction ->
                mutableState.value = UpdateState.Downloading(version, fraction.coerceIn(0f, 1f))
            }
            if (downloaded is DownloadResult.Failed) return setState(UpdateState.Failed(downloaded.reason))
            val size = withContext(ioDispatcher) { target.length() }
            if (size != asset.sizeBytes) return setState(UpdateState.Failed(UpdateFailure.DOWNLOAD))
            mutableState.value = UpdateState.Installing(version)
            return when (val outcome = installer.install(target)) {
                InstallResult.Started -> {
                    started = true
                    mutableState.value
                }
                is InstallResult.Failed -> setState(UpdateState.Failed(outcome.reason))
            }
        } catch (e: CancellationException) {
            mutableState.value = UpdateState.Available(version, asset.sizeBytes)
            throw e
        } finally {
            // After a started installation the system may still read the file; it is removed at the next start by cleanUp().
            if (!started) withContext(NonCancellable + ioDispatcher) { target.delete() }
        }
    }

    /** Deletes what an earlier download left in [updateDirectory]. Call it at app start, after a successful update the file is of no use. */
    suspend fun cleanUp() {
        withContext(ioDispatcher) { File(updateDirectory, APK_NAME).delete() }
    }

    private fun setState(value: UpdateState): UpdateState {
        mutableState.value = value
        return value
    }

    companion object {
        /** UP-01: at most one check per day at the start. */
        val CHECK_INTERVAL: Duration = Duration.ofHours(24)

        /** 10.3: the APK is at most 100 MB. */
        const val MAX_APK_BYTES: Long = 100L * 1024 * 1024

        /** The file name of the download inside the update directory (10.3). */
        const val APK_NAME: String = "update.apk"
    }
}
