package de.lulurobb.nckalender.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.ui.calendar.formatDe
import de.lulurobb.nckalender.ui.common.AppLocale
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The search tab with its model (SU-01, SU-02): the field at the top, below it the hits grouped by day, or a hint, or the
 * no-hit text. A tap on a hit opens its detail view ([onOpenDetail]); the list scrolls to the first upcoming hit when the
 * result of a new text arrives, and keeps its position when the data changes under the same text or the detail view was open.
 */
@Composable
fun SearchRoute(
    model: SearchModel,
    zone: ZoneId,
    now: Instant,
    bottomBarHeight: Dp,
    onOpenDetail: (OccurrenceRef) -> Unit,
    modifier: Modifier = Modifier,
) {
    val query by model.query.collectAsState()
    val state by model.results.collectAsState()
    SearchScreen(
        query = query,
        state = state,
        zone = zone,
        now = now,
        bottomBarHeight = bottomBarHeight,
        onQueryChange = model::onQueryChange,
        onClear = model::clear,
        onOpenDetail = onOpenDetail,
        modifier = modifier,
        initialIndex = model.scrollIndex,
        initialOffset = model.scrollOffset,
        placedTerm = model.placedTerm,
        onPlaced = { model.placedTerm = it },
        onScrolled = { index, offset ->
            model.scrollIndex = index
            model.scrollOffset = offset
        },
    )
}

/** The stateless search tab (DESIGN 5.13). */
@Composable
fun SearchScreen(
    query: String,
    state: SearchState?,
    zone: ZoneId,
    now: Instant,
    bottomBarHeight: Dp,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onOpenDetail: (OccurrenceRef) -> Unit,
    modifier: Modifier = Modifier,
    initialIndex: Int = 0,
    initialOffset: Int = 0,
    placedTerm: String? = null,
    onPlaced: (String?) -> Unit = {},
    onScrolled: (Int, Int) -> Unit = { _, _ -> },
) {
    val colors = NcTheme.colors
    Column(modifier.fillMaxSize().background(colors.bg).statusBarsPadding()) {
        SearchField(query, onQueryChange, onClear)
        val short = query.trim().length < 2
        when {
            short -> Message(stringResource(R.string.search_hint))
            state == null || state.term.length < 2 -> Unit
            state.result.hits.isEmpty() -> Message(stringResource(R.string.search_none).formatDe(state.term))
            else -> HitList(
                state, zone, now, bottomBarHeight, onOpenDetail,
                initialIndex, initialOffset, placedTerm, onPlaced, onScrolled,
            )
        }
    }
}

/** The field (DESIGN 5.13): 52 high, radius 26, `group`, magnifier at the left, clear button at the right when there is text. */
@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, onClear: () -> Unit) {
    val colors = NcTheme.colors
    val focus = LocalFocusManager.current
    val label = stringResource(R.string.search_field_cd)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)
            .heightIn(min = 52.dp)
            .background(colors.group, androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
            .padding(start = 16.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcIcon(NcIcons.Search, contentDescription = null, tint = colors.label2, size = 24.dp)
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            textStyle = NcTheme.type.body.copy(color = colors.label),
            cursorBrush = SolidColor(colors.accent),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { inner ->
                Box(Modifier.padding(vertical = 14.dp)) {
                    if (query.isEmpty()) {
                        Text(stringResource(R.string.search_placeholder), style = NcTheme.type.body, color = colors.label3, maxLines = 1)
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            NcIconButton(NcIcons.Close, stringResource(R.string.search_clear_cd), onClear)
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = NcTheme.type.bodySmall,
        color = NcTheme.colors.label2,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp),
    )
}

@Composable
private fun HitList(
    state: SearchState,
    zone: ZoneId,
    now: Instant,
    bottomBarHeight: Dp,
    onOpenDetail: (OccurrenceRef) -> Unit,
    initialIndex: Int,
    initialOffset: Int,
    placedTerm: String?,
    onPlaced: (String?) -> Unit,
    onScrolled: (Int, Int) -> Unit,
) {
    val list = remember(state.result, zone) { buildSearchItems(state.result, zone) }
    val listState = rememberLazyListState(initialIndex, initialOffset)
    // A new text scrolls to the first upcoming hit once; changes of the data under the same text keep the position.
    LaunchedEffect(state.term) {
        if (placedTerm != state.term) {
            listState.scrollToItem(list.scrollIndex)
            onPlaced(state.term)
        }
    }
    DisposableEffect(listState) {
        onDispose { onScrolled(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }
    }
    val weekdays = stringArrayResource(R.array.calendar_weekdays_long)
    val months = stringArrayResource(R.array.calendar_months_long)
    val headerFormat = stringResource(R.string.search_day_header)
    val allDay = stringResource(R.string.calendar_agenda_all_day)
    val rangeFormat = stringResource(R.string.search_time_range)
    val outsideHint = stringResource(R.string.search_outside_window)
    val withLocation = stringResource(R.string.calendar_agenda_sub_with_location)
    val clock = remember(AppLocale.clockPattern()) { AppLocale.clockFormatter() }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = bottomBarHeight + 16.dp)) {
        itemsIndexed(list.items, key = { index, _ -> list.keys[index] }) { _, item ->
            when (item) {
                is SearchItem.Header -> DayHeader(item.day, weekdays, months, headerFormat)
                is SearchItem.Hit -> HitRow(
                    item.occurrence, zone, now, allDay, rangeFormat, withLocation, clock,
                    outsideHint.takeIf { item.occurrence.ref in state.result.outsideWindow }, onOpenDetail,
                )
            }
        }
        if (state.result.truncated) {
            item(key = "truncated") { Message(stringResource(R.string.search_truncated)) }
        }
    }
}

/** The day heading (DESIGN 5.13): 14/500, `label-2`. */
@Composable
private fun DayHeader(day: LocalDate, weekdays: Array<String>, months: Array<String>, format: String) {
    val text = format.formatDe(weekdays[day.dayOfWeek.value - 1], day.dayOfMonth, months[day.monthValue - 1], day.year)
    Text(
        text,
        style = NcTheme.type.bodySmall.copy(fontWeight = FontWeight.Medium),
        color = NcTheme.colors.label2,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

/** A hit (DESIGN 5.13): at least 72 high, the colour bar 4 x 40 at the left, the title 16, the time and the location 14. Past hits fade (AN-15). */
@Composable
private fun HitRow(
    hit: Occurrence,
    zone: ZoneId,
    now: Instant,
    allDay: String,
    rangeFormat: String,
    withLocation: String,
    clock: DateTimeFormatter,
    outsideHint: String?,
    onOpenDetail: (OccurrenceRef) -> Unit,
) {
    val colors = NcTheme.colors
    val time = when (val t = hit.time) {
        is EventTime.AllDay -> allDay
        is EventTime.Timed -> rangeFormat.formatDe(clock.format(t.start.atZone(zone)), clock.format(t.end.atZone(zone)))
    }
    val base = if (hit.location != null) withLocation.formatDe(time, hit.location) else time
    val sub = if (outsideHint != null) withLocation.formatDe(base, outsideHint) else base
    val past = when (val t = hit.time) {
        is EventTime.Timed -> t.end <= now
        is EventTime.AllDay -> t.endInclusive.isBefore(now.atZone(zone).toLocalDate())
    }
    val fade = if (past) 1f - colors.pastFade else 1f
    val bar = Color(hit.color).copy(alpha = fade)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(role = Role.Button) { onOpenDetail(hit.ref) }
            .semantics(mergeDescendants = true) { contentDescription = hit.title + ", " + sub }
            .drawBehind {
                drawRoundRect(bar, Offset(16.dp.toPx(), (size.height - 40.dp.toPx()) / 2f), Size(4.dp.toPx(), 40.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
            .padding(start = 32.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.widthIn(min = 0.dp).weight(1f)) {
            Text(hit.title, style = NcTheme.type.body, color = colors.label.copy(alpha = fade), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, style = NcTheme.type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
