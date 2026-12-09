package de.lulurobb.nckalender.ui.calendar.week

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.grid.GridBar
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.TimeAxis
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * One page of the work week or the week (AN-02, AN-03, AN-07, AN-10 to AN-15, TE-14), stateless and without gestures
 * (DESIGN 5.3): day header, all-day strip, time axis with the grid, the event blocks, the now line. Everything that
 * changes during scrolling lives in [axis] and is read in draw and layout lambdas only (see [TimeAxisState]).
 *
 * Attachment points for the gesture package (9.7):
 * - [pageModifier] is applied to the whole page (header, strip and time axis) and receives the geometry provider. A
 *   gesture adapter builds its `pointerInput` there; the provider returns a fresh [GridGeometry] with the current
 *   scroll offset and hour height each time it is called, so call it inside the pointer handlers.
 * - [selectionLayer] draws above everything (selected block, draft, handles, time pill) over the whole page and
 *   gets the same provider.
 * - Scrolling is a `scrollable` on the time axis with the default fling; a pointer handler that sees the gesture
 *   first (initial pass) can consume it. [axis] exposes the scroll offset ([TimeAxisState.scrollTo]) and the hour
 *   height ([TimeAxisState.setHourHeight]) for automatic scrolling and zooming.
 *
 * @param layout the lane and bar layout of the visible days, null while the data loads (an empty grid shows then)
 * @param days the visible days (five or seven)
 * @param shadeWeekend Saturday and Sunday are shaded, only in the week (AN-14)
 */
@Composable
fun WeekPage(
    layout: WeekGridLayout?,
    days: List<LocalDate>,
    now: Instant,
    zone: ZoneId,
    axis: TimeAxisState,
    modifier: Modifier = Modifier,
    shadeWeekend: Boolean = days.size == 7,
    pageModifier: @Composable (geometry: () -> GridGeometry) -> Modifier = { Modifier },
    selectionLayer: @Composable BoxScope.(geometry: () -> GridGeometry) -> Unit = {},
) {
    val colors = NcTheme.colors
    val grid = layout ?: remember(days) { WeekGridLayout(days, emptyList(), emptyList(), 0) }
    val today = remember(now, zone) { now.atZone(zone).toLocalDate() }
    val density = LocalDensity.current

    BoxWithConstraints(modifier.fillMaxSize().background(colors.bg)) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val metrics = remember(density.density) { GridMetrics.fromDensity(density.density) }
        val geometry = remember(grid, metrics, widthPx, heightPx, density.density, axis) {
            PageGeometry(grid, metrics, widthPx, heightPx, density.density, axis)
        }
        val provider: () -> GridGeometry = remember(geometry) { { geometry.current() } }
        val gutter = with(density) { metrics.gutterWidth.toDp() }
        val header = with(density) { metrics.headerHeight.toDp() }
        val strip = with(density) { geometry.strip.allDayHeight.toDp() }

        Column(Modifier.fillMaxSize().then(pageModifier(provider))) {
            DayHeaderRow(grid.days, today, gutter, header)
            if (grid.barRows > 0) {
                AllDayStrip(grid.bars, geometry, now, zone, strip)
            }
            TimeGrid(grid, geometry, shadeWeekend, now, zone, Modifier.weight(1f))
        }
        Box(Modifier.fillMaxSize()) { selectionLayer(provider) }
    }
}

/** The viewport of the time axis: background layer, blocks, now line; the vertical drag scrolls with a fling. */
@Composable
private fun TimeGrid(
    grid: WeekGridLayout,
    geometry: PageGeometry,
    shadeWeekend: Boolean,
    now: Instant,
    zone: ZoneId,
    modifier: Modifier,
) {
    val axis = geometry.axis
    val scrollable = rememberScrollableState { delta ->
        val old = geometry.scrollPx()
        val max = TimeAxis.maxScroll(geometry.hourHeightPx(), geometry.viewportPx, geometry.metrics.bottomPadding)
        val new = (old - delta).coerceIn(0f, max)
        axis.scrollTo(new)
        old - new
    }
    val description = stringResource(R.string.calendar_cd_time_axis)
    Box(
        modifier
            .fillMaxWidth()
            .clipToBounds()
            .semantics { contentDescription = description }
            .scrollable(scrollable, Orientation.Vertical),
    ) {
        GridBackground(geometry, shadeWeekend, now, zone, Modifier.fillMaxSize())
        EventsLayer(grid.events, geometry, now, zone)
        NowLine(geometry, now, zone, Modifier.fillMaxSize())
    }
}

/** Day header (DESIGN 5.3): weekday 12/600, day number 18 in a circle of 36; today in the accent. 56 high, 1 px line below. */
@Composable
private fun DayHeaderRow(days: List<LocalDate>, today: LocalDate, gutter: Dp, height: Dp) {
    val colors = NcTheme.colors
    val weekdays = stringArrayResource(R.array.calendar_weekdays_short)
    val months = stringArrayResource(R.array.calendar_months_long)
    val describe = stringResource(R.string.calendar_cd_day_header)
    val describeToday = stringResource(R.string.calendar_cd_day_today)
    val line = colors.sep
    val oneDp = with(LocalDensity.current) { 1.dp.toPx() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind { drawRect(line, Offset(0f, size.height - oneDp), Size(size.width, oneDp)) },
    ) {
        Spacer(Modifier.width(gutter))
        for (day in days) {
            val isToday = day == today
            val weekday = weekdays[day.dayOfWeek.value - 1]
            val text = (if (isToday) describeToday else describe).format(weekday, day.dayOfMonth, months[day.monthValue - 1])
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .semantics(mergeDescendants = true) { contentDescription = text },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    weekday,
                    style = NcTheme.type.labelStrong,
                    color = if (isToday) colors.accent else colors.label2,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    Modifier
                        .size(36.dp)
                        .background(if (isToday) colors.accentFill else Color.Transparent, NcShapes.circle),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        day.dayOfMonth.toString(),
                        style = NcTheme.type.titleSmall.copy(fontWeight = FontWeight.Normal),
                        color = if (isToday) colors.onAccent else colors.label,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The all-day strip (AN-12): bars of 18 dp, 4 dp apart, all rows visible, multi-day bars continuous across the days. */
@Composable
private fun AllDayStrip(bars: List<GridBar>, geometry: PageGeometry, now: Instant, zone: ZoneId, height: Dp) {
    val colors = NcTheme.colors
    val density = LocalDensity.current
    val texts = rememberEventTexts()
    val line = colors.sep
    val oneDp = with(density) { 1.dp.toPx() }
    val strip = geometry.strip
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind { drawRect(line, Offset(0f, size.height - oneDp), Size(size.width, oneDp)) },
    ) {
        for (bar in bars) {
            key(bar.ref) {
                val box = BlockBox.barBox(strip.barRect(bar), density.density)
                val past = EventSpan.isPast(bar.occurrence.time, now, zone)
                AllDayBar(
                    bar = bar,
                    past = past,
                    description = remember(bar, past, zone, texts) {
                        val occ = bar.occurrence
                        texts.describe(occ.title, occ.time, occ.location, occ.readOnly, occ.hasConflict, past, zone)
                    },
                    modifier = Modifier
                        .offset { IntOffset(box.left.roundToInt(), (box.top - strip.metrics.headerHeight).roundToInt()) }
                        .size(with(density) { box.width.toDp() }, with(density) { box.height.toDp() }),
                )
            }
        }
    }
}

@Composable
private fun AllDayBar(bar: GridBar, past: Boolean, description: String, modifier: Modifier) {
    val colors = NcTheme.colors
    val occurrence = bar.occurrence
    val look = remember(occurrence.color, past, colors.bg, colors.pastFade) {
        BlockColors.of(occurrence.color, past, colors.bg.toArgb(), colors.pastFade.toDouble())
    }
    val placement = bar.placement
    val round = 4.dp
    val shape = RoundedCornerShape(
        topStart = if (placement.continuesBefore) 0.dp else round,
        bottomStart = if (placement.continuesBefore) 0.dp else round,
        topEnd = if (placement.continuesAfter) 0.dp else round,
        bottomEnd = if (placement.continuesAfter) 0.dp else round,
    )
    Row(
        modifier
            .semantics(mergeDescendants = true) { contentDescription = description }
            .background(look.fill, shape)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (occurrence.hasConflict) {
            NcIcon(NcIcons.Warning, contentDescription = null, tint = look.text, size = 11.dp)
            Spacer(Modifier.width(3.dp))
        }
        Text(
            occurrence.title,
            style = NcTheme.type.labelStrong,
            color = look.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
