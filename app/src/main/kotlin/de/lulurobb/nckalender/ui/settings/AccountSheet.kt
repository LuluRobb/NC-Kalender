package de.lulurobb.nckalender.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.model.account.AccountListItem
import de.lulurobb.nckalender.state.AppController
import de.lulurobb.nckalender.state.AppSheet
import de.lulurobb.nckalender.ui.components.DISABLED_ALPHA
import de.lulurobb.nckalender.ui.components.NcAccountAvatar
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcButtonStyle
import de.lulurobb.nckalender.ui.components.NcSeparator
import de.lulurobb.nckalender.ui.components.NcSheetTitle
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The account sheet "Konten" (KO-07, KO-08, DESIGN 6.13a), a bottom sheet of the app controller. [title] is the translated title (the sheet
 * announces it and shows it as its heading). The content follows [models] and the platform of [controller]; the lambdas hold only these
 * state holders, never an Activity or a Context.
 */
fun accountSheet(title: String, models: SettingsModels, controller: AppController): AppSheet =
    AppSheet { AccountSheetContent(title, models, controller) }.titled(title)

/**
 * Opens the account sheet (the profile picture button of the calendar top bar and the account head of the drawer, DESIGN 6.2, 6.6): closes
 * the drawer, shows [accountSheet] and asks the platform for current profile pictures (the platform limits this to once an hour, KO-12).
 */
fun showAccountSheet(title: String, models: SettingsModels, controller: AppController) {
    controller.closeDrawer()
    controller.showSheet(accountSheet(title, models, controller))
    if (controller.state.value.sheet != null) controller.platform.refreshAccountAvatars()
}

/** [showAccountSheet] as a callback of a composable; the title is read from the resources of the current language. */
@Composable
fun rememberShowAccountSheet(models: SettingsModels, controller: AppController): () -> Unit {
    val title = stringResource(R.string.account_sheet_title)
    return remember(models, controller, title) { { showAccountSheet(title, models, controller) } }
}

/**
 * The content of the sheet from top: the title, the card of the active account (tap closes the sheet; with an expired login the line
 * "Anmeldung abgelaufen" and "Erneut anmelden"), a separator, the other accounts (one tap switches), "Konto hinzufügen" and "Konten
 * verwalten" (closes the sheet and opens the page, back from there returns to the calendar). While an operation runs ([AccountsState.busy])
 * every row but the card is dimmed and silent.
 */
@Composable
private fun ColumnScope.AccountSheetContent(title: String, models: SettingsModels, controller: AppController) {
    val state by models.accounts.state.collectAsState()
    val avatars by controller.platform.accountAvatars.collectAsState()
    val enabled = !state.busy
    NcSheetTitle(title)
    state.active?.let { active ->
        ActiveAccountCard(
            item = active,
            avatar = avatars[active.key],
            onClose = controller::closeSheet,
            onRelogin = {
                controller.closeSheet()
                controller.startRelogin()
            },
        )
    }
    if (state.active != null && state.others.isNotEmpty()) NcSeparator(Modifier.padding(vertical = 4.dp))
    state.others.forEach { item ->
        OtherAccountRow(item, avatars[item.key], enabled) { models.accounts.switchTo(item.key) }
    }
    SheetActionRow(
        title = stringResource(R.string.account_add),
        enabled = enabled,
        onClick = models.accounts::addAccount,
        icon = {
            Box(Modifier.size(40.dp).background(NcTheme.colors.accentSoft, NcShapes.circle), contentAlignment = Alignment.Center) {
                NcIcon(NcIcons.PersonAdd, contentDescription = null, tint = NcTheme.colors.accentInk, size = 20.dp)
            }
        },
    )
    SheetActionRow(
        title = stringResource(R.string.account_manage),
        enabled = enabled,
        onClick = controller::openAccountSettings,
        icon = {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                NcIcon(NcIcons.Settings, contentDescription = null, tint = NcTheme.colors.label2)
            }
        },
    )
}

/**
 * The card of the active account (DESIGN 6.13a): at least 72 high, avatar 48, the name (16/600), "user@host" (14, `label-2`), the check
 * circle 24 in the accent at the end (decoration). One node for screen readers, "Aktives Konto: <Name>, <user@host>[, Anmeldung abgelaufen]";
 * a tap calls [onClose]. With an expired login the danger line stands in the text and the tonal button "Erneut anmelden" ([onRelogin]) below it,
 * a control of its own.
 */
@Composable
private fun ActiveAccountCard(item: AccountListItem, avatar: AccountAvatar?, onClose: () -> Unit, onRelogin: () -> Unit) {
    val colors = NcTheme.colors
    val expired = stringResource(R.string.account_auth_expired)
    val description = stringResource(R.string.account_sheet_active_cd, item.shownName(), item.userAtServer()) + if (item.authInvalid) ", $expired" else ""
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .ncFocusRing(NcShapes.field)
                .clickable(role = Role.Button, onClick = onClose)
                .semantics { contentDescription = description }
                .defaultMinSize(minHeight = NcTheme.dimens.listRowTwoLine)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.clearAndSetSemantics {}) {
                NcAccountAvatar(accountInitials(item.displayName, item.loginName), item.avatarSeed(), avatar, size = 48.dp)
            }
            Column(Modifier.weight(1f).clearAndSetSemantics {}) {
                Text(
                    item.shownName(),
                    style = NcTheme.type.body.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(item.userAtServer(), style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.authInvalid) Text(expired, style = NcTheme.type.bodySmall, color = colors.danger)
            }
            Box(Modifier.size(24.dp).background(colors.accent, NcShapes.circle).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                NcIcon(NcIcons.CheckBold, contentDescription = null, tint = Color.White, size = 16.dp)
            }
        }
        if (item.authInvalid) {
            Box(Modifier.padding(start = 16.dp + 48.dp + 16.dp, end = 16.dp, bottom = 8.dp)) {
                NcButton(stringResource(R.string.account_relogin), onRelogin, style = NcButtonStyle.Tonal, small = true)
            }
        }
    }
}

/**
 * A row of another account (DESIGN 6.13a): at least 72 high, avatar 40, name, "user@host" and the danger line "Anmeldung abgelaufen". One
 * button for screen readers ("<Name>, <user@host>[, Anmeldung abgelaufen]", click label "Zu <Name> wechseln"); a tap switches. A row that is
 * not [enabled] is dimmed and takes no taps.
 */
@Composable
private fun OtherAccountRow(item: AccountListItem, avatar: AccountAvatar?, enabled: Boolean, onSwitch: () -> Unit) {
    val colors = NcTheme.colors
    val name = item.shownName()
    val description = accountRowDescription(item, withActive = false)
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .ncFocusRing(NcShapes.field)
            .clickable(enabled = enabled, onClickLabel = stringResource(R.string.account_switch_action, name), role = Role.Button, onClick = onSwitch)
            .semantics { contentDescription = description }
            .defaultMinSize(minHeight = NcTheme.dimens.listRowTwoLine)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            NcAccountAvatar(accountInitials(item.displayName, item.loginName), item.avatarSeed(), avatar, size = 40.dp)
        }
        Column(Modifier.weight(1f).clearAndSetSemantics {}) {
            Text(
                name,
                style = NcTheme.type.body.copy(fontWeight = FontWeight.SemiBold),
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(item.userAtServer(), style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.authInvalid) Text(stringResource(R.string.account_auth_expired), style = NcTheme.type.bodySmall, color = colors.danger)
        }
    }
}

/** An action row of the sheet ("Konto hinzufügen", "Konten verwalten"): at least 72 high, the [icon] in a 40 dp slot, the title (16). Dimmed and silent while not [enabled]. */
@Composable
private fun SheetActionRow(title: String, enabled: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .ncFocusRing(NcShapes.field)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = NcTheme.dimens.listRowTwoLine)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A 48 dp slot like the avatar of the active card, so the texts of all rows start at the same place.
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { icon() }
        Text(title, style = NcTheme.type.body, color = NcTheme.colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
