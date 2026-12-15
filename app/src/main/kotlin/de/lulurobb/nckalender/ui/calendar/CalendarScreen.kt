package de.lulurobb.nckalender.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.account.AccountAvatar
import de.lulurobb.nckalender.ui.components.NcAccountButton
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.ui.common.SyncHintBar
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcBarTextButton
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcSwitcherRow
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The main view of the calendar tab without the navigation bar (9.6, DESIGN 6.2), stateless: the top bar with the
 * title, "Heute", the plus button for a new event and the switcher (AN-01, AN-17, GE-08), the optional sync hint
 * (SY-09) and the content below it. The plus button sits in the top bar (decision of the project owner of
 * 10.12.2026), it no longer floats over the pages. [content] is the paging container with the pages; it is the blur
 * source of the bars (9.4), so the navigation bar that the caller puts at the bottom shows it blurred.
 *
 * @param selectedView index in the switcher (0 work week, 1 week, 2 month), null in the day view
 * @param todayHighlighted "Heute" in the accent colour when today is not visible (GE-11), else pale
 * @param account the active account for the profile picture button at the right end of the bar (KO-07, DESIGN 6.2), null shows none
 * @param onAccount the tap on that button: opens the account sheet
 */
@Composable
fun CalendarScreen(
    title: CalendarTitleText,
    todayHighlighted: Boolean,
    selectedView: Int?,
    syncHint: SyncHint?,
    onMenu: () -> Unit,
    onToday: () -> Unit,
    onSelectView: (Int) -> Unit,
    onSyncHint: () -> Unit,
    onAdd: () -> Unit,
    account: TopBarAccount? = null,
    onAccount: () -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = NcTheme.colors
    val viewNames = listOf(
        stringResource(R.string.view_work_week),
        stringResource(R.string.view_week),
        stringResource(R.string.view_month),
    )
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            NcTopBar(
                title = title.main,
                titleSecondary = title.secondary,
                navigation = NavAction(NcIcons.Menu, stringResource(R.string.cd_menu), onMenu),
                separator = true,
                actions = {
                    NcBarTextButton(
                        stringResource(R.string.action_today),
                        onToday,
                        color = if (todayHighlighted) colors.accent else colors.label3,
                    )
                    NcIconButton(NcIcons.Add, stringResource(R.string.cd_add), onAdd, tint = colors.accentInk)
                    if (account != null) {
                        NcAccountButton(account.initials, account.seed, account.avatar, stringResource(R.string.account_button_cd, account.name), onAccount)
                    }
                },
                below = {
                    NcSwitcherRow(viewNames, selectedView, onSelectView)
                    if (syncHint != null) SyncHintBar(syncHint, onSyncHint)
                },
            )
            Box(Modifier.weight(1f).fillMaxSize().barSource()) { content() }
        }
    }
}

/**
 * The active account as the profile picture button of the top bar needs it (KO-07, KO-12): the [initials] and the colour [seed] of the
 * placeholder, the stored [avatar] picture if there is one and the [name] for the description of the button.
 */
data class TopBarAccount(val initials: String, val seed: String, val avatar: AccountAvatar?, val name: String) {
    /** The account holds names and stays out of logs (SE-02). */
    override fun toString(): String = "TopBarAccount"
}
