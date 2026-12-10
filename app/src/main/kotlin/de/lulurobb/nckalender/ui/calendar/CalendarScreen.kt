package de.lulurobb.nckalender.ui.calendar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.state.SyncHint
import de.lulurobb.nckalender.ui.common.SyncHintBar
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcBarTextButton
import de.lulurobb.nckalender.ui.components.NcFab
import de.lulurobb.nckalender.ui.components.NcSwitcherRow
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme

/**
 * The main view of the calendar tab without the navigation bar (9.6, DESIGN 5.2), stateless: the top bar with the
 * title, "Heute" and the switcher (AN-01, AN-17), the optional sync hint (SY-09), the content below it and the plus
 * button. [content] is the paging container with the pages; it is the blur source of the bars (9.4), so the
 * navigation bar that the caller puts at the bottom shows it blurred. [bottomBarHeight] is the height of that
 * navigation bar including the system inset: the plus button stands 16 dp above it (DESIGN 5.2 item 6).
 *
 * @param selectedView index in the switcher (0 work week, 1 week, 2 month), null in the day view
 * @param todayHighlighted "Heute" in the accent colour when today is not visible (GE-11), else pale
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
    bottomBarHeight: Dp,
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
                },
                below = {
                    NcSwitcherRow(viewNames, selectedView, onSelectView)
                    if (syncHint != null) SyncHintBar(syncHint, onSyncHint)
                },
            )
            Box(Modifier.weight(1f).fillMaxSize().barSource()) { content() }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottomBarHeight + 16.dp)) {
            NcFab(NcIcons.Add, stringResource(R.string.cd_add), onAdd)
        }
    }
}
