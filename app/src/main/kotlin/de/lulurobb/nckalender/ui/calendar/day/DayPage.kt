package de.lulurobb.nckalender.ui.calendar.day

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.calendar.formatDe
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.ui.calendar.week.rememberEventTexts
import de.lulurobb.nckalender.ui.calendar.week.rememberOpenEventLabel
import de.lulurobb.nckalender.ui.components.NcIconButton
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.agenda.AgendaBuilder
import de.lulurobb.nckalender.viewlogic.agenda.AgendaItem
import de.lulurobb.nckalender.viewlogic.agenda.AgendaModel
import de.lulurobb.nckalender.viewlogic.agenda.AgendaRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlin.math.max

/**
 * One page of the day view, the agenda list of a day (AN-05, AN-19, DESIGN 5.4), stateless: the head with the back arrow, the
 * day circle and the date, below it the list of the events with the separator, the now marker and, for an empty day, the
 * text. The list is built from [occurrences] by `AgendaBuilder` of `:viewlogic`; it is built again when [now] changes (every
 * minute), so the marker moves and past rows fade. There are no event gestures (AN-19): a tap on a row opens its detail
 * view, the swipe to the neighbouring day comes in through [pageModifier].
 *
 * Position of the list: other days start at the top; today starts so that the now marker stands 72 dp below the top when
 * it would not be visible otherwise (DESIGN 5.4). [scrollToNowSignal] counts the taps on "Heute" while today is shown: each
 * change scrolls to the marker (GE-11).
 *
 * @param occurrences the events of the day, null while they load (the list stays empty, no empty text)
 * @param bottomPadding empty space below the last row: the navigation bar plus the plus button (DESIGN 5.2 item 5)
 */
@Composable
fun DayPage(
    day: LocalDate,
    occurrences: List<Occurrence>?,
    now: Instant,
    zone: ZoneId,
    calendarNames: Map<CalendarId, String>,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpenDetail: (OccurrenceRef) -> Unit,
    modifier: Modifier = Modifier,
    scrollToNowSignal: Int = 0,
    pageModifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    val today = remember(now, zone) { now.atZone(zone).toLocalDate() }
    val agenda = remember(day, occurrences, now, zone) { occurrences?.let { AgendaBuilder.build(day, it, now, zone) } }
    val byRef = remember(occurrences) { occurrences?.associateBy { it.ref }.orEmpty() }
    Column(modifier.fillMaxSize().background(colors.bg).then(pageModifier)) {
        AgendaHead(day, isToday = day == today, onBack = onBack)
        if (agenda != null) {
            AgendaList(agenda, byRef, day, today, calendarNames, zone, bottomPadding, scrollToNowSignal, onOpenDetail)
        }
    }
}

/**
 * The head (DESIGN 5.4): 56 high, the back arrow button from 4 to 52, the day circle of 36 from 56 to 92 (tinted on other
 * days, filled on today), the weekday 16/500 and the date 14 from 100, a 1 px line below.
 */
@Composable
private fun AgendaHead(day: LocalDate, isToday: Boolean, onBack: () -> Unit) {
    val colors = NcTheme.colors
    val type = NcTheme.type
    val weekdays = stringArrayResource(R.array.calendar_weekdays_long)
    val months = stringArrayResource(R.array.calendar_months_long)
    val weekday = weekdays[day.dayOfWeek.value - 1]
    val date = stringResource(R.string.calendar_day_head_date).formatDe(day.dayOfMonth, months[day.monthValue - 1])
    val spoken = stringResource(if (isToday) R.string.calendar_cd_day_today else R.string.calendar_cd_day_header)
        .formatDe(weekday, day.dayOfMonth, months[day.monthValue - 1])
    val line = colors.sep
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .drawBehind {
                val thickness = max(1f, 1.dp.toPx())
                drawRect(line, Offset(0f, size.height - thickness), Size(size.width, thickness))
            }
            .padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcIconButton(NcIcons.Back, stringResource(R.string.calendar_cd_day_back), onBack, tint = colors.label)
        Row(Modifier.weight(1f).semantics(mergeDescendants = true) { heading(); contentDescription = spoken }, verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .padding(start = 4.dp, end = 8.dp)
                    .size(36.dp)
                    .background(if (isToday) colors.accentFill else colors.dayCircle, NcShapes.circle)
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    day.dayOfMonth.toString(),
                    style = type.titleSmall.copy(fontWeight = FontWeight.Normal),
                    color = if (isToday) colors.onAccent else colors.dayInk,
                    maxLines = 1,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    weekday,
                    style = type.bodyStrong.copy(lineHeight = 22.sp),
                    color = if (isToday) colors.accentInk else colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(date, style = type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The list with the rows, the separator and the now marker, or the text of an empty day (DESIGN 5.4). */
@Composable
private fun AgendaList(
    agenda: AgendaModel,
    occurrences: Map<OccurrenceRef, Occurrence>,
    day: LocalDate,
    today: LocalDate,
    calendarNames: Map<CalendarId, String>,
    zone: ZoneId,
    bottomPadding: Dp,
    scrollToNowSignal: Int,
    onOpenDetail: (OccurrenceRef) -> Unit,
) {
    val texts = rememberAgendaTexts()
    val eventTexts = rememberEventTexts()
    val listState = rememberLazyListState()
    val keys = remember(agenda) { agendaKeys(agenda.items) }
    val nowIndexNow by rememberUpdatedState(if (agenda.isEmpty) -1 else agenda.nowIndex)
    val bottomPaddingPx = with(LocalDensity.current) { bottomPadding.toPx() }
    val detail by rememberUpdatedState(onOpenDetail)

    // The opening position: other days at the top, today with the marker about 72 dp from the top when it would be hidden.
    // Saved with the page, so coming back from the detail view keeps the scroll position the user left (AN-19, m2).
    var placed by rememberSaveable(day) { mutableStateOf(false) }
    // The marker stands 72 dp below the top of the list: the item goes to the content padding (8 dp), so 64 dp less than the top (m3).
    val markerOffsetPx = with(LocalDensity.current) { -(MARKER_FROM_TOP - 8.dp).toPx().toInt() }
    LaunchedEffect(day, placed) {
        if (placed) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.isNotEmpty() || agenda.items.isEmpty() }.first { it }
        val marker = nowIndexNow
        if (day == today && marker >= 0) {
            val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == marker }
            val visibleEnd = listState.layoutInfo.viewportSize.height - bottomPaddingPx
            if (info == null || info.offset + info.size > visibleEnd) listState.scrollToItem(marker, markerOffsetPx)
        }
        placed = true
    }
    // "Heute" while today is shown: scroll to the marker (GE-11).
    var handled by remember { mutableIntStateOf(scrollToNowSignal) }
    LaunchedEffect(scrollToNowSignal) {
        if (scrollToNowSignal == handled) return@LaunchedEffect
        handled = scrollToNowSignal
        val marker = nowIndexNow
        if (marker >= 0) listState.animateScrollToItem(marker, markerOffsetPx)
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding)) {
        if (agenda.isEmpty) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.calendar_day_empty),
                    style = NcTheme.type.bodySmall,
                    color = NcTheme.colors.label2,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp),
                )
            }
        }
        itemsIndexed(agenda.items, key = { index, _ -> keys[index] }) { _, item ->
            when (item) {
                is AgendaItem.Row -> {
                    val row = item.row
                    val description = remember(row, occurrences, zone, eventTexts, calendarNames) {
                        val time = occurrences[row.ref]?.time
                        if (time == null) {
                            row.title
                        } else {
                            eventTexts.describe(row.title, time, row.location, calendarNames[row.calendarId], row.readOnly, row.hasConflict, row.isPast, zone)
                        }
                    }
                    AgendaRowItem(row, texts, description) { detail(row.ref) }
                }
                AgendaItem.Separator -> Box(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).height(1.dp).background(NcTheme.colors.sep).clearAndSetSemantics {},
                )
                is AgendaItem.NowMarker -> NowMarker(texts.clock(item.time))
            }
        }
    }
}

/** A key for each item: the occurrence for a row, one for the separator and the marker; a repeated row gets a counter, so the list never sees a duplicate. */
internal fun agendaKeys(items: List<AgendaItem>): List<String> {
    val seen = HashSet<String>()
    return items.map { item ->
        val base = when (item) {
            is AgendaItem.Row -> "r" + item.row.ref.objectId.value + "|" + item.row.ref.recurrenceKey
            AgendaItem.Separator -> "separator"
            is AgendaItem.NowMarker -> "now"
        }
        var key = base
        var n = 1
        while (!seen.add(key)) key = base + "#" + n++
        key
    }
}

private const val CONFLICT_ICON = "conflict"

/** The distance of the now marker from the top of the list after the first scroll (DESIGN 5.4). */
private val MARKER_FROM_TOP = 72.dp

/**
 * One row (DESIGN 5.4): neutral, at least 56 high, 16 at the sides, 8 above and below, 12 between the parts: the time column
 * of 56, the colour bar of 4 over the full height, the title (16/24, two lines at most, the warning symbol of 14 before it
 * for a conflict) and the sub line (14, one line). Past rows fade only the title, the bar and the start time (AN-15).
 */
@Composable
private fun AgendaRowItem(row: AgendaRow, texts: AgendaTexts, description: String, onClick: () -> Unit) {
    val openLabel = rememberOpenEventLabel()
    val colors = NcTheme.colors
    val type = NcTheme.type
    val fade = if (row.isPast) 1f - colors.pastFade else 1f
    val column = remember(row.time, texts) { texts.timeColumn(row.time) }
    val sub = remember(row.spanText, row.location, texts) { texts.subLine(row.spanText, row.location) }
    val warningSize = with(LocalDensity.current) { 16.dp.toSp() }
    // The placeholder is the 14 dp icon plus 4 dp air to the title.
    val warningWidth = with(LocalDensity.current) { 18.dp.toSp() }
    val barColor = Color(row.color).copy(alpha = fade)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .heightIn(min = 56.dp)
            // The colour bar covers the full height of the row without its padding, so it is drawn behind, not measured.
            .drawBehind {
                val left = (16.dp + 56.dp + 12.dp).toPx()
                drawRoundRect(barColor, Offset(left, 8.dp.toPx()), Size(4.dp.toPx(), size.height - 16.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(56.dp)) {
            if (column.allDay) {
                Text(column.first.orEmpty(), style = type.label, color = colors.label2, maxLines = 1)
            } else {
                Text(column.first.orEmpty(), style = type.bodySmallMedium, color = colors.label.copy(alpha = fade), maxLines = 1)
                Text(column.second.orEmpty(), style = type.label.copy(fontWeight = FontWeight.Normal), color = colors.label2, maxLines = 1)
            }
        }
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            val title: AnnotatedString = if (row.hasConflict) {
                buildAnnotatedString {
                    appendInlineContent(CONFLICT_ICON, "!")
                    append(row.title)
                }
            } else {
                AnnotatedString(row.title)
            }
            Text(
                title,
                style = type.body,
                color = colors.label.copy(alpha = fade),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                inlineContent = if (row.hasConflict) {
                    mapOf(
                        CONFLICT_ICON to InlineTextContent(Placeholder(warningWidth, warningSize, PlaceholderVerticalAlign.Center)) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                NcIcon(NcIcons.Warning, contentDescription = null, tint = colors.warning.copy(alpha = fade), size = 14.dp)
                            }
                        },
                    )
                } else {
                    emptyMap()
                },
            )
            if (sub != null) Text(sub, style = type.bodySmall, color = colors.label2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The now marker (DESIGN 5.4): 16 high, the time in the time column (12/700 red), the 2 px line with a dot of 8 at its start. */
@Composable
private fun NowMarker(time: String) {
    val colors = NcTheme.colors
    val spoken = stringResource(R.string.calendar_cd_now_marker).formatDe(time)
    val lineColor = colors.now
    Row(
        Modifier
            .fillMaxWidth()
            .height(16.dp)
            .padding(start = 16.dp)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, Modifier.width(56.dp), style = NcTheme.type.label.copy(fontWeight = FontWeight.Bold), color = lineColor, maxLines = 1)
        Box(
            Modifier
                .weight(1f)
                .height(2.dp)
                .drawBehind {
                    drawRect(lineColor)
                    drawCircle(lineColor, radius = 4.dp.toPx(), center = Offset(4.dp.toPx(), size.height / 2f))
                },
        )
    }
}
