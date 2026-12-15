package de.lulurobb.nckalender.ui.settings

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import de.lulurobb.nckalender.BuildConfig
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppDialog
import de.lulurobb.nckalender.state.AppMessages
import de.lulurobb.nckalender.model.account.AccountState
import de.lulurobb.nckalender.state.AppPlatform
import de.lulurobb.nckalender.state.SettingsPage
import de.lulurobb.nckalender.state.TimeSource
import de.lulurobb.nckalender.ui.setup.rememberPermissionActions
import kotlinx.coroutines.CoroutineScope

/**
 * The state holders of all settings screens (9.1, AP-25a, AP-25b), created together because the screens share the
 * platform and the clock. The dialogs the routes hand to `AppController` call these models and live as long as the
 * controller (they outlive the activity on rotation), so the models must live as long: the app holds them in a view
 * model scope ([rememberSettingsModels]), the gallery builds them on its own scope. The scope must outlive the screens;
 * the log out also runs non-cancellable, so it finishes even when its screen is gone. [messages] is the snackbar slot
 * of the activity (a failing action on a rejected event posts there), [savedState] keeps the wait for the "Unbekannte
 * Apps installieren" setting across the death of the process.
 */
class SettingsModels(
    platform: AppPlatform,
    scope: CoroutineScope,
    licenseSource: LicenseSource,
    appName: String,
    val time: TimeSource = TimeSource(),
    messages: AppMessages = AppMessages(),
    savedState: SavedStateHandle = SavedStateHandle(),
) {
    val settings = SettingsModel(platform, scope)
    val logout = LogoutModel(platform, scope)
    val accounts = AccountsModel(platform, scope, messages)
    val sync = SyncDetailsModel(platform, scope, time, messages)
    val update = UpdateModel(platform, scope, savedState)
    val licenses = LicensesModel(licenseSource, appName)

    /** The log out dialog this model asked the controller for, so a recreated screen does not replace (and cancel) it. */
    internal var logoutDialog: AppDialog? = null

    /** The same for the log out dialog of another account (KO-10). */
    internal var otherLogoutDialog: AppDialog? = null
}

/** Keeps the [SettingsModels] across configuration changes, on the scope of the view model. */
internal class SettingsViewModel(
    platform: AppPlatform,
    licenseSource: LicenseSource,
    appName: String,
    time: TimeSource,
    messages: AppMessages,
    savedState: SavedStateHandle,
) : ViewModel() {
    val models = SettingsModels(platform, viewModelScope, licenseSource, appName, time, messages, savedState)
}

/**
 * The [SettingsModels] of the app: kept in a view model of the current activity (so rotation keeps a running log out and
 * the dialog callbacks valid), one per [controller]; licence texts come from the assets. Without a view model store (a
 * preview) they live on the scope of the composition.
 */
@Composable
fun rememberSettingsModels(controller: AppController, time: TimeSource = TimeSource()): SettingsModels {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appName = stringResource(R.string.app_name)
    return remember(controller, scope) {
        val source = AssetLicenseSource(context.applicationContext.assets)
        val owner = context.findViewModelStoreOwner()
        if (owner == null) {
            SettingsModels(controller.platform, scope, source, appName, time, controller.messages)
        } else {
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
                    SettingsViewModel(controller.platform, source, appName, time, controller.messages, extras.createSavedStateHandle()) as T
            }
            ViewModelProvider(owner, factory)["settings-${System.identityHashCode(controller)}", SettingsViewModel::class.java].models
        }
    }
}

private tailrec fun Context.findViewModelStoreOwner(): ViewModelStoreOwner? = when (this) {
    is ViewModelStoreOwner -> this
    is ContextWrapper -> baseContext.findViewModelStoreOwner()
    else -> null
}

/**
 * The settings tab (ES-01, 9.1: Route between the models and the stateless screens): the root, or the sub page [page].
 * It is the content of the main view on the settings tab; the navigation bar belongs to the caller, [bottomBarHeight] is
 * its height, so the content scrolls above it. Back from a page goes through `AppController.onBack` (AN-18: settings
 * page, then tab).
 *
 * - Konten verwalten: the menu "Konto entfernen" of a row counts the changes that would be lost, then the controller shows the dialog
 *   "Konto entfernen?" (KO-06, KO-10); "Erneut anmelden" starts the re-login (KO-04). A tap on another account switches to it (KO-07, the
 *   overlay while the app restarts is `AccountSwitchingHost` at the root of the app), "Konto hinzufügen" starts the setup of one more account (KO-08).
 * - Berechtigungen and the root summary: the activity reads the permissions at every `onResume` (`AppScreens.onResumed`,
 *   ER-07, 8.6), which covers the return from the system settings; the page itself only re-reads after its own
 *   action (`rememberPermissionActions` onChanged). The hint on Erinnerungen opens the permissions page.
 * - Updates: coming back from "Unbekannte Apps installieren" continues the update (UP-03).
 * - Synchronisation: "Server-Version übernehmen" asks first, as it drops the local version.
 */
@Composable
fun SettingsTabRoute(
    page: SettingsPage?,
    models: SettingsModels,
    controller: AppController,
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    systemSettings: SystemSettings = rememberSystemSettings(),
    about: AboutInfo = rememberAboutInfo(models),
) {
    val onBack = { controller.onBack(); Unit }
    CompositionLocalProvider(LocalSettingsTime provides models.time) {
        SettingsPageContent(page, models, controller, bottomBarHeight, onBack, modifier, systemSettings, about)
    }
}

@Composable
private fun SettingsPageContent(
    page: SettingsPage?,
    models: SettingsModels,
    controller: AppController,
    bottomBarHeight: Dp,
    onBack: () -> Unit,
    modifier: Modifier,
    systemSettings: SystemSettings,
    about: AboutInfo,
) {
    when (page) {
        null -> {
            val state by models.settings.state.collectAsState()
            SettingsRootScreen(state, bottomBarHeight, onOpenPage = controller::openSettingsPage, modifier = modifier)
        }
        SettingsPage.ACCOUNT -> AccountRoute(models, controller, onBack, bottomBarHeight, modifier)
        SettingsPage.APPEARANCE -> {
            val state by models.settings.state.collectAsState()
            AppearanceScreen(
                state.settings.themeMode, models.settings::setThemeMode, onBack, bottomBarHeight, modifier,
                onOpenLanguage = systemSettings::openLanguageSettings,
                accentSource = state.settings.accentSource,
                onAccentSource = models.settings::setAccentSource,
            )
        }
        SettingsPage.CALENDAR -> {
            val state by models.settings.state.collectAsState()
            CalendarSettingsScreen(
                weekStart = state.settings.weekStart,
                showWeekNumbers = state.settings.showWeekNumbers,
                durationMinutes = state.settings.defaultDurationMinutes,
                onWeekStart = models.settings::setWeekStart,
                onShowWeekNumbers = models.settings::setShowWeekNumbers,
                onDuration = models.settings::setDefaultDuration,
                onBack = onBack,
                bottomBarHeight = bottomBarHeight,
                modifier = modifier,
            )
        }
        SettingsPage.REMINDERS -> {
            val state by models.settings.state.collectAsState()
            RemindersScreen(
                timed = state.settings.defaultTimedReminder,
                allDay = state.settings.defaultAllDayReminder,
                permissionMissing = permissionSummary(state.permissions) != PermissionSummary.ALL_ALLOWED,
                onTimed = models.settings::setDefaultTimedReminder,
                onAllDay = models.settings::setDefaultAllDayReminder,
                onOpenPermissions = { controller.openSettingsPage(SettingsPage.PERMISSIONS) },
                onBack = onBack,
                bottomBarHeight = bottomBarHeight,
                modifier = modifier,
            )
        }
        SettingsPage.PERMISSIONS -> {
            val state by models.settings.state.collectAsState()
            // The runtime dialog first, the system settings only when the system will not ask any more (ER-07, 8.6).
            val permissionActions = rememberPermissionActions(onChanged = models.settings::refreshPermissions)
            PermissionsSettingsScreen(
                notificationsAllowed = state.permissions.notificationsAllowed,
                exactAlarmsAllowed = state.permissions.exactAlarmsAllowed,
                onOpenNotifications = permissionActions::openNotifications,
                onOpenExactAlarms = permissionActions::openExactAlarms,
                onBack = onBack,
                bottomBarHeight = bottomBarHeight,
                modifier = modifier,
            )
        }
        SettingsPage.SYNC -> SyncDetailsRoute(models, controller, onBack, bottomBarHeight, modifier)
        SettingsPage.UPDATES -> {
            val state by models.update.state.collectAsState()
            OnResume(models.update::onResumed)
            UpdatesScreen(
                state = state,
                onCheck = models.update::check,
                onInstall = models.update::install,
                onOpenInstallPermission = { models.update.openInstallPermission(systemSettings::openInstallSources) },
                onBack = onBack,
                bottomBarHeight = bottomBarHeight,
                modifier = modifier,
            )
        }
        SettingsPage.ABOUT -> AboutScreen(about, onOpenLicenses = controller::openLicenses, onBack = onBack, bottomBarHeight = bottomBarHeight, modifier = modifier)
    }
}

@Composable
private fun rememberAboutInfo(models: SettingsModels): AboutInfo = remember(models) {
    aboutInfo(models.settings.state.value.versionName, BuildConfig.BUILD_TIME, BuildConfig.COMMIT)
}

@Composable
private fun AccountRoute(models: SettingsModels, controller: AppController, onBack: () -> Unit, bottomBarHeight: Dp, modifier: Modifier) {
    val settings by models.settings.state.collectAsState()
    val logout by models.logout.state.collectAsState()
    val accounts by models.accounts.state.collectAsState()
    val avatars by controller.platform.accountAvatars.collectAsState()
    // The list shows the pictures of all accounts: ask for current ones (the platform limits this to once an hour, KO-12).
    LaunchedEffect(Unit) { controller.platform.refreshAccountAvatars() }
    // The dialogs belong to the controller (it is the one place for dialogs and back, AN-18); the models only ask for them.
    // After a rotation the dialog is still open: it is not shown a second time.
    LaunchedEffect(logout) { showLogoutDialogIfDue(models, controller) }
    LaunchedEffect(accounts.logout) { showOtherLogoutDialogIfDue(models, controller) }
    // Leaving the page while the changes are still being counted ends the flow, so no dialog appears later.
    DisposableEffect(models) {
        onDispose {
            if (models.logout.state.value == LogoutState.Counting) models.logout.cancel()
            models.accounts.cancelLogout()
        }
    }
    // The account is gone while the log out runs; the controller then switches to the setup.
    val account = settings.account ?: return
    val active = accounts.active
    val removing = when {
        logout == LogoutState.LoggingOut -> active?.key
        else -> (accounts.logout as? OtherLogoutState.LoggingOut)?.key
    }
    AccountScreen(
        accounts = accounts.all,
        activeRejected = account.state == AccountState.AUTH_INVALID || active?.authInvalid == true,
        failed = logout == LogoutState.Failed,
        removing = removing,
        // After a failure only "Erneut versuchen" is offered, which goes straight to the confirmation (7.11).
        rowsEnabled = logout == LogoutState.Idle && !accounts.busy,
        avatars = avatars,
        onRetryLogout = models.logout::confirm,
        onRelogin = controller::startRelogin,
        onSwitch = models.accounts::switchTo,
        // The active account goes through the log out flow with a restart, every other account through the account list (KO-06, KO-10).
        onRemove = { key -> if (key == active?.key) models.logout.request() else models.accounts.requestLogout(key) },
        onAdd = models.accounts::addAccount,
        onBack = onBack,
        bottomBarHeight = bottomBarHeight,
        modifier = modifier,
    )
}

/**
 * The account the dialog "Konto entfernen?" names: the account with [key], or the active one for null (the log out of the active account).
 * Without a list entry the active account comes from the platform view; the values are plain, so the dialog holds no state holder.
 */
internal fun logoutAccountOf(platform: AppPlatform, key: Int?): LogoutAccount? {
    val items = platform.accounts.value
    val item = if (key != null) items.firstOrNull { it.key == key } else items.firstOrNull { it.active }
    if (item != null) {
        return LogoutAccount(
            initials = accountInitials(item.displayName, item.loginName),
            seed = item.avatarSeed(),
            avatar = platform.accountAvatars.value[item.key],
            name = item.shownName(),
            userAtServer = item.userAtServer(),
        )
    }
    if (key != null) return null
    val view = platform.account.value ?: return null
    return LogoutAccount(accountInitials(view.displayName, view.loginName), view.shownName(), null, view.shownName(), view.userAtServer())
}

/**
 * Shows the log out dialog while the model waits for the confirmation. The dialog of another flow that is open is
 * replaced (the controller cancels it first), so the state never stays at `Confirming` without a dialog; the dialog
 * of this model that is already open stays (a rotation does not cancel it).
 */
internal fun showLogoutDialogIfDue(models: SettingsModels, controller: AppController) {
    val confirming = models.logout.state.value as? LogoutState.Confirming ?: return
    val open = controller.state.value.dialog
    if (open != null && open === models.logoutDialog) return
    val dialog = logoutDialog(
        logoutAccountOf(controller.platform, null),
        confirming.pendingChanges,
        onConfirm = models.logout::confirm,
        onCancel = models.logout::cancel,
    )
    models.logoutDialog = dialog
    controller.showDialog(dialog)
}

/**
 * Shows the log out dialog of another account (KO-10) while its model waits for the confirmation; the same dialog and the same rules as
 * [showLogoutDialogIfDue], with the model of the account list as the one that counts, confirms and cancels.
 */
internal fun showOtherLogoutDialogIfDue(models: SettingsModels, controller: AppController) {
    val confirming = models.accounts.state.value.logout as? OtherLogoutState.Confirming ?: return
    val open = controller.state.value.dialog
    if (open != null && open === models.otherLogoutDialog) return
    val dialog = logoutDialog(
        logoutAccountOf(controller.platform, confirming.key),
        confirming.pendingChanges,
        onConfirm = models.accounts::confirmLogout,
        onCancel = models.accounts::cancelLogout,
    )
    models.otherLogoutDialog = dialog
    controller.showDialog(dialog)
}

@Composable
private fun SyncDetailsRoute(models: SettingsModels, controller: AppController, onBack: () -> Unit, bottomBarHeight: Dp, modifier: Modifier) {
    val state by models.sync.state.collectAsState()
    val untitled = stringResource(R.string.sync_rejected_untitled)
    // Entering the page reads a failed list again.
    LaunchedEffect(models) { models.sync.reloadRejected() }
    SyncDetailsScreen(
        state = state,
        onInterval = models.sync::setInterval,
        onSyncNow = models.sync::syncNow,
        onAcknowledge = models.sync::acknowledge,
        onRetry = models.sync::retry,
        onReload = models.sync::reloadRejected,
        onTakeServerVersion = { row ->
            val objectId = row.objectId
            controller.showDialog(
                takeServerVersionDialog(row.title.ifBlank { untitled }, row.knownToServer) { models.sync.takeServerVersion(objectId) },
            )
        },
        onBack = onBack,
        bottomBarHeight = bottomBarHeight,
        modifier = modifier,
    )
}

/** The licenses list (`AppRoute.Licenses`, 10.5): a screen above the main view, back pops it. */
@Composable
fun LicensesRoute(models: SettingsModels, controller: AppController, modifier: Modifier = Modifier) {
    val state by produceState<LicenseListState>(LicenseListState.Loading, models) { value = models.licenses.list() }
    LicensesScreen(state, onOpen = controller::openLicense, onBack = controller::popScreen, modifier = modifier)
}

/** The license text of one entry (`AppRoute.LicenseDetail`, 10.5). */
@Composable
fun LicenseDetailRoute(id: String, models: SettingsModels, controller: AppController, modifier: Modifier = Modifier) {
    val state by produceState<LicenseDetailState>(LicenseDetailState.Loading, models, id) { value = models.licenses.detail(id) }
    LicenseDetailScreen(state, onBack = controller::popScreen, modifier = modifier)
}
