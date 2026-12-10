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
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.calendar.formatDe
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.grid.GridBar
import de.lulurobb.nckalender.viewlogic.grid.GridEvent
import de.lulurobb.nckalender.viewlogic.grid.GridGeometry
import de.lulurobb.nckalender.viewlogic.grid.GridMetrics
import de.lulurobb.nckalender.viewlogic.grid.TimeAxis
import de.lulurobb.nckalender.viewlogic.grid.WeekGridLayout
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

/** Default empty space below the 24 hours: navigation bar 72 + gap 8 (DESIGN 6.2); the plus button is in the top bar. */
val DefaultBottomPadding: Dp = 80.dp

/**
 * One page of the work week or the week (AN-02, AN-03, AN-07, AN-10 to AN-15, TE-14), stateless (DESIGN 6.3): day
 * header, all-day strip, time axis with the grid, the event blocks, the now line. Everything that changes during
 * scrolling lives in [axis] and is read in draw and layout lambdas only (see [TimeAxisState]). All sizes of header,
 * strip and bars come from the [GridGeometry] in float pixels, so what is drawn is what a hit test later finds.
 * The page is always laid out left to right (the grid is a time line, not text).
 *
 * Attachment points for the gesture package (9.7, [timeGridGestures]):
 * - [pageModifier] is applied to the whole page (header, strip and time axis) and receives the geometry provider. A
 *   gesture adapter builds its `pointerInput` there; the provider returns a fresh [GridGeometry] with the current
 *   scroll offset and hour height each time it is called, so call it inside the pointer handlers.
 * - [selectionLayer] draws above everything (selected block, draft, handles, time pill) over the whole page and
 *   gets the same provider.
 * - Scrolling is a `scrollable` on the time axis with the default fling; a pointer handler that sees the gesture
 *   first (initial pass) can consume it. [axis] exposes the scroll offset ([TimeAxisState.scrollTo]) and the hour
 *   height ([TimeAxisState.setHourHeight]) for automatic scrolling and zooming. Screen readers get the scroll range.
 *
 * @param layout the lane and bar layout of the visible days, null while the data loads (an empty grid shows then)
 * @param days the visible days (five or seven)
 * @param shadeWeekend Saturday and Sunday are shaded, only in the week (AN-14)
 * @param ghost the event or bar that is selected: its regular block stays faded where it was (DESIGN 7)
 * @param ghostEvent the selected event at its original position, when its time was changed: it is drawn faded there, and the
 *   block of the layout (which already has the new time) is not drawn; null while the time is unchanged
 * @param ghostBar the same for a selected bar of the all-day strip
 * @param onOpenEvent the screen reader action "Termin öffnen" of a block or bar (A5); a finger opens through the gesture adapter
 * @param calendarNames names of the calendars, read to screen readers with each event
 * @param bottomPadding empty space below the 24 hours: the height of the bar at the bottom plus a gap of 8 dp (AN-07)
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
    ghost: OccurrenceRef? = null,
    ghostEvent: GridEvent? = null,
    ghostBar: GridBar? = null,
    onOpenEvent: (OccurrenceRef) -> Unit = {},
    calendarNames: Map<CalendarId, String> = emptyMap(),
    bottomPadding: Dp = DefaultBottomPadding,
    pageModifier: @Composable (geometry: () -> GridGeometry) -> Modifier = { Modifier },
    selectionLayer: @Composable BoxScope.(geometry: () -> GridGeometry) -> Unit = {},
) {
    val colors = NcTheme.colors
    val grid = layout ?: remember(days) { WeekGridLayout(days, emptyList(), emptyList(), 0) }
    val today = remember(now, zone) { now.atZone(zone).toLocalDate() }
    val density = LocalDensity.current

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(modifier.fillMaxSize().background(colors.bg)) {
            val widthPx = constraints.maxWidth.toFloat()
            val heightPx = constraints.maxHeight.toFloat()
            val metrics = remember(density.density, bottomPadding) {
                GridMetrics.fromDensity(density.density).copy(bottomPadding = with(density) { bottomPadding.toPx() })
            }
            val geometry = remember(grid, metrics, widthPx, heightPx, density.density, axis) {
                PageGeometry(grid, metrics, widthPx, heightPx, density.density, axis)
            }
            val provider: () -> GridGeometry = remember(geometry) { { geometry.current() } }

            // The opening position is frozen once the page has its data: the strip may change the viewport height then (AN-07).
            val hasExplicit by remember(axis) { derivedStateOf { axis.hasExplicitScroll } }
            val currentGeometry by rememberUpdatedState(geometry)
            LaunchedEffect(layout != null, hasExplicit) {
                if (layout != null && !hasExplicit) axis.scrollTo(currentGeometry.scrollPx())
            }

            Column(Modifier.fillMaxSize().then(pageModifier(provider))) {
                DayHeaderRow(grid.days, today, geometry)
                if (grid.barRows > 0) {
                    AllDayStrip(grid.bars, geometry, now, zone, ghost, ghostBar, calendarNames, onOpenEvent)
                }
                TimeGrid(grid, geometry, shadeWeekend, now, zone, ghost, ghostEvent, calendarNames, onOpenEvent, Modifier.weight(1f))
            }
            Box(Modifier.fillMaxSize()) { selectionLayer(provider) }
        }
    }
}

/** Gives the node exactly [widthPx] x [heightPx] pixels (null = keep the incoming size), no dp rounding. */
private fun Modifier.exactSize(widthPx: Float?, heightPx: Float?): Modifier = layout { measurable, constraints ->
    val w = widthPx?.roundToInt()
    val h = heightPx?.roundToInt()
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = w ?: constraints.minWidth,
            maxWidth = w ?: constraints.maxWidth,
            minHeight = h ?: constraints.minHeight,
            maxHeight = h ?: constraints.maxHeight,
        ),
    )
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * The viewport of the time axis: background layer, blocks, now line; the vertical drag scrolls with a fling. Screen readers
 * get the scroll position and range and a scroll action ([verticalScrollAxisRange]).
 */
@Composable
private fun TimeGrid(
    grid: WeekGridLayout,
    geometry: PageGeometry,
    shadeWeekend: Boolean,
    now: Instant,
    zone: ZoneId,
    ghost: OccurrenceRef?,
    ghostEvent: GridEvent?,
    calendarNames: Map<CalendarId, String>,
    onOpenEvent: (OccurrenceRef) -> Unit,
    modifier: Modifier,
) {
    val axis = geometry.axis
    fun maxScroll(): Float = TimeAxis.maxScroll(geometry.hourHeightPx(), geometry.viewportPx, geometry.metrics.bottomPadding)
    val scrollable = rememberScrollableState { delta ->
        val old = geometry.scrollPx()
        val new = (old - delta).coerceIn(0f, maxScroll())
        axis.scrollTo(new)
        old - new
    }
    // The gesture adapter asks this scroll state whether a fling is running when a touch starts (A1).
    DisposableEffect(scrollable, axis) {
        axis.scrollable = scrollable
        onDispose { if (axis.scrollable === scrollable) axis.scrollable = null }
    }
    val description = stringResource(R.string.calendar_cd_time_axis)
    Box(
        modifier
            .fillMaxWidth()
            .clipToBounds()
            .semantics {
                contentDescription = description
                verticalScrollAxisRange = ScrollAxisRange(value = { geometry.scrollPx() }, maxValue = { maxScroll() })
                scrollBy { _, y ->
                    axis.scrollTo((geometry.scrollPx() + y).coerceIn(0f, maxScroll()))
                    true
                }
            }
            .scrollable(scrollable, Orientation.Vertical),
    ) {
        GridBackground(geometry, shadeWeekend, now, zone, Modifier.fillMaxSize())
        EventsLayer(grid.events, geometry, now, zone, ghost = ghost, ghostOriginal = ghostEvent, calendarNames = calendarNames, onOpen = onOpenEvent)
        NowLine(geometry, now, zone, Modifier.fillMaxSize())
    }
}

/**
 * Day header (DESIGN 6.3): weekday 12/600, day number 18 in a circle of 36; today in the accent. 56 high, 1 px line below.
 * The cells stand at the column positions of the geometry. The screen reader reads the long weekday and the date.
 */
@Composable
private fun DayHeaderRow(days: List<LocalDate>, today: LocalDate, geometry: PageGeometry) {
    val colors = NcTheme.colors
    val weekdays = stringArrayResource(R.array.calendar_weekdays_short)
    val weekdaysLong = stringArrayResource(R.array.calendar_weekdays_long)
    val months = stringArrayResource(R.array.calendar_months_long)
    val describe = stringResource(R.string.calendar_cd_day_header)
    val describeToday = stringResource(R.string.calendar_cd_day_today)
    val line = colors.sep
    val thickness = max(1f, round(geometry.density))
    val strip = geometry.strip
    val headerPx = strip.metrics.headerHeight.roundToInt()
    Layout(
        content = {
            for (day in days) {
                val isToday = day == today
                val weekday = weekdays[day.dayOfWeek.value - 1]
                val spoken = (if (isToday) describeToday else describe)
                    .formatDe(weekdaysLong[day.dayOfWeek.value - 1], day.dayOfMonth, months[day.monthValue - 1])
                Column(
                    Modifier.clearAndSetSemantics { contentDescription = spoken },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(weekday, style = NcTheme.type.labelStrong, color = if (isToday) colors.accent else colors.label2, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Box(
                        Modifier.size(36.dp).background(if (isToday) colors.accentFill else Color.Transparent, NcShapes.circle),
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
        },
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind { drawRect(line, Offset(0f, size.height - thickness), Size(size.width, thickness)) },
    ) { measurables, constraints ->
        val placed = measurables.mapIndexed { index, measurable ->
            val left = strip.columnLeft(index).roundToInt()
            val right = strip.columnLeft(index + 1).roundToInt()
            Triple(measurable.measure(Constraints.fixed((right - left).coerceAtLeast(0), headerPx)), left, 0)
        }
        layout(constraints.maxWidth, headerPx) {
            for ((placeable, x, y) in placed) placeable.place(x, y)
        }
    }
}

/**
 * The all-day strip (AN-12): bars of 18 dp, all rows visible, multi-day bars continuous across the days. The rows, their
 * spacing and the height come from the geometry ([GridGeometry.barRect], [GridGeometry.allDayHeight]); nothing is added here.
 */
@Composable
private fun AllDayStrip(
    bars: List<GridBar>,
    geometry: PageGeometry,
    now: Instant,
    zone: ZoneId,
    ghost: OccurrenceRef?,
    ghostBar: GridBar?,
    calendarNames: Map<CalendarId, String>,
    onOpenEvent: (OccurrenceRef) -> Unit,
) {
    val colors = NcTheme.colors
    val density = LocalDensity.current
    val texts = rememberEventTexts()
    val openLabel = rememberOpenEventLabel()
    val line = colors.sep
    val thickness = max(1f, round(geometry.density))
    val strip = geometry.strip
    Box(
        Modifier
            .fillMaxWidth()
            .exactSize(null, strip.allDayHeight)
            .drawBehind { drawRect(line, Offset(0f, size.height - thickness), Size(size.width, thickness)) },
    ) {
        // The selected bar whose days were changed is drawn faded at its original days; the layout bar (new days) is under the
        // lifted bar of the selection layer and not drawn.
        val shownBars = bars.filter { !(ghostBar != null && it.ref == ghost) } + listOfNotNull(ghostBar)
        for (bar in shownBars) {
            key(bar.ref, bar === ghostBar) {
                val box = BlockBox.barBox(strip.barRect(bar), density.density)
                val past = EventSpan.isPast(bar.occurrence.time, now, zone)
                val name = calendarNames[bar.occurrence.calendarId]
                AllDayBar(
                    bar = bar,
                    past = past,
                    faded = bar === ghostBar || bar.ref == ghost,
                    openLabel = openLabel,
                    onOpen = { onOpenEvent(bar.ref) },
                    description = remember(bar, past, zone, texts, name) {
                        val occ = bar.occurrence
                        texts.describe(occ.title, occ.time, occ.location, name, occ.readOnly, occ.hasConflict, past, zone)
                    },
                    modifier = Modifier
                        .offset { IntOffset(box.left.roundToInt(), (box.top - strip.metrics.headerHeight).roundToInt()) }
                        .exactSize(box.width, box.height),
                )
            }
        }
    }
}

@Composable
private fun AllDayBar(bar: GridBar, past: Boolean, faded: Boolean, openLabel: String, onOpen: () -> Unit, description: String, modifier: Modifier) {
    val colors = NcTheme.colors
    val occurrence = bar.occurrence
    val look = remember(occurrence.color, past, colors.bg, colors.pastFade) {
        BlockColors.of(occurrence.color, past, colors.bg.toArgb(), colors.pastFade.toDouble())
    }
    val placement = bar.placement
    // The corner size comes from the bar shape token; the edges where the event continues are square.
    val flat = CornerSize(0.dp)
    val shape = NcShapes.bar.copy(
        topStart = if (placement.continuesBefore) flat else NcShapes.bar.topStart,
        bottomStart = if (placement.continuesBefore) flat else NcShapes.bar.bottomStart,
        topEnd = if (placement.continuesAfter) flat else NcShapes.bar.topEnd,
        bottomEnd = if (placement.continuesAfter) flat else NcShapes.bar.bottomEnd,
    )
    Row(
        modifier
            .then(if (faded) Modifier.graphicsLayer { alpha = GHOST_ALPHA } else Modifier)
            .clearAndSetSemantics {
                contentDescription = description
                onClick(label = openLabel) {
                    onOpen()
                    true
                }
            }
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
