package de.lulurobb.nckalender.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.place.PlaceHit
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcFooterBar
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.components.NcListRow
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSearchField
import de.lulurobb.nckalender.ui.components.NcSeparator
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.components.NcTextButton
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.TopBarTitleAlign
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcElevation
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme

/** The actions of the map screen "Ort wählen"; every one defaults to nothing (the gallery shows the screen without a model). */
class LocationPickerActions(
    val onBack: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onClear: () -> Unit = {},
    val onSubmit: () -> Unit = {},
    val onChooseHit: (PlaceHit) -> Unit = {},
    val onLocate: () -> Unit = {},
    val onApply: () -> Unit = {},
    val onRetryMap: () -> Unit = {},
    val onDismissMessage: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    val onOpenLocationSettings: () -> Unit = {},
    val onOpenAttribution: () -> Unit = {},
)

/**
 * The map screen "Ort wählen" (TE-03): a solid top bar with back and title, the search field (a search starts with the keyboard
 * action only, never while typing), the map in the [map] slot with a fixed pin at its centre, "Mein Standort" at the lower right
 * and the attribution at the lower left (always visible; a tap opens the copyright page of the map data), and below the map a card
 * with the address at the pin and "Übernehmen". The hit list and the notices (offline, map failed, messages) lie over the top of
 * the map. The whole screen keeps clear of the keyboard, so the card stays visible while the search field has the focus. While the
 * device is offline only the offline notice shows (a map that failed meanwhile retries by itself when the connection is back; the
 * button "Erneut versuchen" is part of that notice).
 * [map] gets the area of the map; with [mapAvailable] false (no map on this device) the area shows a notice instead and search
 * and hit list still work. Stateless.
 */
@Composable
fun LocationPickerScreen(
    state: LocationPickerState,
    actions: LocationPickerActions,
    map: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    mapAvailable: Boolean = true,
) {
    val colors = NcTheme.colors
    Column(modifier.fillMaxSize().background(colors.bg).imePadding()) {
        NcTopBar(
            title = stringResource(R.string.map_title),
            titleAlign = TopBarTitleAlign.Start,
            navigation = NavAction(NcIcons.Back, stringResource(R.string.cd_back), actions.onBack),
            blur = false,
        )
        SearchField(state.query, actions)
        NcSeparator()
        Box(Modifier.weight(1f).fillMaxWidth().background(colors.fill2)) {
            if (mapAvailable && !state.mapFailed) {
                map(Modifier.fillMaxSize())
                MapControls(state, actions)
            }
            Overlays(state, actions, mapAvailable)
        }
        AddressCard(state, actions)
    }
}

@Composable
private fun SearchField(query: String, actions: LocationPickerActions) {
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.map_search_placeholder)
    NcSearchField(
        query = query,
        onQueryChange = actions.onQuery,
        onClear = actions.onClear,
        placeholder = label,
        description = label,
        clearDescription = stringResource(R.string.map_search_clear_cd),
        fieldModifier = Modifier,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            focus.clearFocus()
            actions.onSubmit()
        }),
    )
}

/** Pin, "Mein Standort" and attribution on top of the map. */
@Composable
private fun BoxScope.MapControls(state: LocationPickerState, actions: LocationPickerActions) {
    val colors = NcTheme.colors
    // The tip of the pin (24 grid: 12, 21) sits 15 dp below the centre of the 40 dp icon, so the icon moves up by that much and
    // the tip marks the centre of the map. The dot makes the exact point visible.
    Box(Modifier.align(Alignment.Center).size(PIN_DOT.dp).background(colors.accent, CircleShape))
    NcIcon(
        NcIcons.Place,
        contentDescription = stringResource(R.string.map_pin_cd),
        modifier = Modifier.align(Alignment.Center).offset(y = (-PIN_TIP_OFFSET).dp),
        tint = colors.accent,
        size = PIN_SIZE.dp,
    )
    Box(
        Modifier
            .align(Alignment.BottomEnd)
            .padding(12.dp)
            .shadow(NcElevation.el1, CircleShape)
            .background(colors.group, CircleShape),
    ) {
        NcIconButton(
            icon = NcIcons.Locate,
            contentDescription = stringResource(R.string.map_my_location_cd),
            onClick = actions.onLocate,
            tint = colors.label,
            enabled = !state.locating,
        )
    }
    // The touch target is 48 dp high; the visible plate keeps its small size and sits in the middle of it.
    Box(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = 2.dp, end = 72.dp)
            .heightIn(min = TOUCH_TARGET.dp)
            .clip(NcShapes.bar)
            .clickable(onClickLabel = stringResource(R.string.map_attribution_action), role = Role.Button, onClick = actions.onOpenAttribution)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            stringResource(R.string.map_attribution),
            style = NcTheme.type.caption,
            color = colors.label2,
            maxLines = 2,
            modifier = Modifier
                .background(colors.bg.copy(alpha = ATTRIBUTION_ALPHA), NcShapes.bar)
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
}

/** The notices and the hit list at the top of the map area. */
@Composable
private fun BoxScope.Overlays(state: LocationPickerState, actions: LocationPickerActions, mapAvailable: Boolean) {
    val colors = NcTheme.colors
    Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
        if (state.showHits && state.hits.isNotEmpty()) HitList(state.hits, actions.onChooseHit)
        val messageText = state.message?.let { noticeText(it) }
        // Offline is the one notice for "nothing loads"; the failed-map notice is for a device that is online.
        val showMapFailed = state.mapFailed && !state.offline
        val show = state.searching || state.offline || showMapFailed || !mapAvailable || messageText != null
        if (show) {
            Column(Modifier.fillMaxWidth().background(colors.bg).ncContentWidth()) {
                if (state.searching) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        NcSpinner(size = 16.dp)
                        Text(
                            stringResource(R.string.map_searching),
                            style = NcTheme.type.label,
                            color = colors.label2,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                if (!mapAvailable) NcNotice(stringResource(R.string.map_unavailable), warning = true)
                if (showMapFailed) {
                    NcNotice(stringResource(R.string.map_failed), warning = true) {
                        NcTextButton(stringResource(R.string.map_retry), actions.onRetryMap)
                    }
                }
                if (state.offline) {
                    NcNotice(
                        // With the map hidden after a failure there is no "already loaded" area to talk about.
                        stringResource(if (state.mapFailed) R.string.map_offline_no_map else R.string.map_offline),
                        action = if (state.mapFailed) ({ NcTextButton(stringResource(R.string.map_retry), actions.onRetryMap) }) else null,
                    )
                }
                if (messageText != null) {
                    NcNotice(messageText) { MessageActions(state.message, actions) }
                }
                NcSeparator()
            }
        }
    }
}

@Composable
private fun MessageActions(message: PickerMessage?, actions: LocationPickerActions) {
    val settings = when (message) {
        PickerMessage.LOCATION_DENIED_FOREVER -> actions.onOpenAppSettings
        PickerMessage.LOCATION_OFF -> actions.onOpenLocationSettings
        else -> null
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (settings != null) NcTextButton(stringResource(R.string.map_location_settings), settings)
        NcIconButton(NcIcons.Close, stringResource(R.string.cd_close), actions.onDismissMessage)
    }
}

/** The text of a message shown as a notice; the address messages show in the card instead (null here). */
@Composable
private fun noticeText(message: PickerMessage): String? = when (message) {
    PickerMessage.SEARCH_SHORT -> stringResource(R.string.map_search_short)
    PickerMessage.NO_HITS -> stringResource(R.string.map_no_hits)
    PickerMessage.SEARCH_FAILED -> stringResource(R.string.map_search_failed)
    PickerMessage.LOCATION_DENIED, PickerMessage.LOCATION_DENIED_FOREVER -> stringResource(R.string.map_location_denied)
    PickerMessage.LOCATION_OFF -> stringResource(R.string.map_location_off)
    PickerMessage.LOCATION_UNAVAILABLE -> stringResource(R.string.map_location_unavailable)
    PickerMessage.LOCATION_APPROXIMATE -> stringResource(R.string.map_location_approximate)
    PickerMessage.NO_ADDRESS, PickerMessage.ADDRESS_FAILED -> null
}

/** The hits of the search: at most five rows with the short address and the long name of the service. */
@Composable
private fun HitList(hits: List<PlaceHit>, onChoose: (PlaceHit) -> Unit) {
    val colors = NcTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .heightIn(max = HIT_LIST_MAX_HEIGHT.dp)
            .verticalScroll(rememberScrollState())
            .ncContentWidth(),
    ) {
        val shown = hits.take(MAX_HITS)
        shown.forEachIndexed { index, hit ->
            NcListRow(title = hit.label, subtitle = hit.detail.takeIf { it.isNotBlank() }, icon = NcIcons.Place, onClick = { onChoose(hit) })
            if (index < shown.lastIndex) NcRowDivider()
        }
        NcSeparator()
    }
}

/** The card below the map: the address at the pin (or why there is none) and "Übernehmen". */
@Composable
private fun AddressCard(state: LocationPickerState, actions: LocationPickerActions) {
    val colors = NcTheme.colors
    NcFooterBar {
        Column(Modifier.ncContentWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    state.resolving -> {
                        NcSpinner(size = 20.dp)
                        Text(stringResource(R.string.map_resolving), style = NcTheme.type.body, color = colors.label2)
                    }
                    state.candidate != null -> {
                        NcIcon(NcIcons.Place, contentDescription = null, tint = colors.accent)
                        Text(state.candidate, style = NcTheme.type.body, color = colors.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    else -> Text(hintText(state), style = NcTheme.type.bodySmall, color = colors.label2)
                }
            }
            NcButton(
                text = stringResource(R.string.map_apply),
                onClick = actions.onApply,
                modifier = Modifier.fillMaxWidth(),
                wide = true,
                enabled = state.canApply,
            )
        }
    }
}

@Composable
private fun hintText(state: LocationPickerState): String = when {
    state.message == PickerMessage.NO_ADDRESS -> stringResource(R.string.map_no_address)
    state.message == PickerMessage.ADDRESS_FAILED -> stringResource(R.string.map_address_failed)
    state.zoomTooLow -> stringResource(R.string.map_zoom_in)
    else -> stringResource(R.string.map_pick_hint)
}

private const val PIN_SIZE = 40
private const val PIN_TIP_OFFSET = 15
private const val PIN_DOT = 4
private const val ATTRIBUTION_ALPHA = 0.8f
private const val TOUCH_TARGET = 48
private const val HIT_LIST_MAX_HEIGHT = 360
private const val MAX_HITS = 5
