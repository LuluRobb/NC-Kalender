package de.lulurobb.nckalender.ui.calendar.week

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.calendar.formatDe
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.ColorMath
import de.lulurobb.nckalender.viewlogic.grid.GridEvent
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * The strings of the screen reader descriptions of event blocks and bars, read once per page. [months] are the long
 * month names for the dates of multi-day events.
 */
internal class EventTexts(
    private val timed: String,
    private val allDay: String,
    private val location: String,
    private val readOnly: String,
    private val conflict: String,
    private val past: String,
    private val calendar: String,
    private val days: String,
    private val date: String,
    private val months: List<String>,
) {
    /**
     * "Title, 09:00 bis 10:00 Uhr, Ort, Kalender X, nur lesbar, Konflikt, vergangen". A multi-day event adds its dates
     * ("vom 9. Dezember bis 11. Dezember"). Every part is optional, so nothing is read twice or left out.
     */
    fun describe(
        title: String,
        time: EventTime,
        location: String?,
        calendarName: String?,
        readOnly: Boolean,
        conflict: Boolean,
        past: Boolean,
        zone: ZoneId,
    ): String {
        var text = when (time) {
            is EventTime.Timed -> timed.formatDe(title, WeekTimeText.clock(time.start, zone), WeekTimeText.clock(time.end, zone))
            is EventTime.AllDay -> allDay.formatDe(title)
        }
        val span = EventSpan.of(time, zone)
        if (span.lastDay.isAfter(span.firstDay)) text = days.formatDe(text, dateText(span.firstDay), dateText(span.lastDay))
        if (!location.isNullOrBlank()) text = this.location.formatDe(text, location)
        if (!calendarName.isNullOrBlank()) text = calendar.formatDe(text, calendarName)
        if (readOnly) text = this.readOnly.formatDe(text)
        if (conflict) text = this.conflict.formatDe(text)
        if (past) text = this.past.formatDe(text)
        return text
    }

    private fun dateText(day: LocalDate): String = date.formatDe(day.dayOfMonth, months[day.monthValue - 1])
}

/** The label of the screen reader action that opens an event (A5): "Termin öffnen". */
@Composable
internal fun rememberOpenEventLabel(): String = stringResource(R.string.calendar_cd_open_event)

@Composable
internal fun rememberEventTexts(): EventTexts {
    val timed = stringResource(R.string.calendar_cd_event_timed)
    val allDay = stringResource(R.string.calendar_cd_event_all_day)
    val location = stringResource(R.string.calendar_cd_event_location)
    val readOnly = stringResource(R.string.calendar_cd_event_read_only)
    val conflict = stringResource(R.string.calendar_cd_event_conflict)
    val past = stringResource(R.string.calendar_cd_event_past)
    val calendar = stringResource(R.string.calendar_cd_event_calendar)
    val days = stringResource(R.string.calendar_cd_event_days)
    val date = stringResource(R.string.calendar_cd_date)
    val months = stringArrayResource(R.array.calendar_months_long).toList()
    return remember(timed, allDay, location, readOnly, conflict, past, calendar, days, date, months) {
        EventTexts(timed, allDay, location, readOnly, conflict, past, calendar, days, date, months)
    }
}

/**
 * The event blocks of the time axis (AN-10, AN-15, TE-14), one layout node per block at the position of
 * [PageGeometry.contentGeometry] and the whole layer shifted by the scroll offset with a graphics layer. Scrolling
 * therefore changes only that layer property: nothing recomposes and no block is measured again. A change of the
 * hour height runs the measure pass of this one layout (blocks are placed and sized there), not a recomposition.
 * Only the blocks inside [PageGeometry.minuteWindow] (the viewport plus half a viewport each side, in whole hours) are
 * composed, so 180 events of a week do not all lay out their text at the first draw. Every block draws itself in one
 * pass ([EventBlock]); the keys are the occurrence refs, so a block keeps its node when the window moves.
 *
 * @param calendarNames names of the calendars for the screen reader descriptions
 */
@Composable
internal fun EventsLayer(
    events: List<GridEvent>,
    geometry: PageGeometry,
    now: Instant,
    zone: ZoneId,
    modifier: Modifier = Modifier,
    ghost: OccurrenceRef? = null,
    ghostOriginal: GridEvent? = null,
    calendarNames: Map<CalendarId, String> = emptyMap(),
    onOpen: (OccurrenceRef) -> Unit = {},
) {
    val colors = NcTheme.colors
    val type = NcTheme.type
    val textMeasurer = rememberTextMeasurer(cacheSize = 8)
    val openLabel = rememberOpenEventLabel()
    val open by rememberUpdatedState(onOpen)
    val warning = painterResource(NcIcons.Warning)
    val texts = rememberEventTexts()
    val titleStyle = remember(type) { type.labelStrong.copy(lineHeight = 15.sp) }
    val timeStyle = remember(type) { type.caption }
    val bg = colors.bg
    val fade = colors.pastFade
    val densityPx = LocalDensity.current.density
    val window by remember(geometry) { derivedStateOf { geometry.minuteWindow() } }
    // The selected event whose time changed is not drawn where the layout put it (that is under the lifted block); the faded
    // placeholder stays where it was until the change is saved (DESIGN 7).
    val shown = remember(events, window, ghost, ghostOriginal) {
        val inWindow = events.filter {
            it.placement.visualEndMinute > window.first && it.placement.startMinute < window.second &&
                !(ghostOriginal != null && it.ref == ghost)
        }.map { ShownEvent(it, false) }
        val original = ghostOriginal?.takeIf { it.placement.visualEndMinute > window.first && it.placement.startMinute < window.second }
        if (original == null) inWindow else inWindow + ShownEvent(original, true)
    }

    Layout(
        content = {
            for (item in shown) {
                val event = item.event
                key(event.ref, item.placeholder) {
                    val past = EventSpan.isPast(event.occurrence.time, now, zone)
                    EventBlock(
                        event = event,
                        past = past,
                        faded = item.placeholder || event.ref == ghost,
                        openLabel = openLabel,
                        onOpen = { open(event.ref) },
                        zone = zone,
                        textMeasurer = textMeasurer,
                        titleStyle = titleStyle,
                        timeStyle = timeStyle,
                        warningIcon = warning,
                        texts = texts,
                        calendarName = calendarNames[event.occurrence.calendarId],
                        background = bg,
                        fade = fade,
                    )
                }
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .graphicsLayer { translationY = -geometry.scrollPx() },
    ) { measurables, constraints ->
        val g = geometry.contentGeometry()
        val placed = measurables.mapIndexed { index, measurable ->
            val box = BlockBox.eventBoxInAxis(g.eventRect(shown[index].event), g.gridTop, densityPx, g.metrics.minBlockHeight)
            val width = box.width.roundToInt().coerceAtLeast(0)
            val height = box.height.roundToInt().coerceAtLeast(0)
            Triple(measurable.measure(Constraints.fixed(width, height)), box.left.roundToInt(), box.top.roundToInt())
        }
        layout(constraints.maxWidth, g.contentHeight.roundToInt()) {
            for ((placeable, x, y) in placed) placeable.place(x, y)
        }
    }
}

/** An event of the layer; [placeholder] is the faded copy at the original position of a selected event that was moved. */
private class ShownEvent(val event: GridEvent, val placeholder: Boolean)

/**
 * What decides the text layout of a block. The block height is not part of it: a zoom changes the height of every block,
 * but the text only changes when a threshold of [EventBlockLook] is crossed.
 */
private data class TextKey(
    val innerWidth: Int,
    val lines: Int,
    val sizeSp: Float,
    val tight: Boolean,
    val showTime: Boolean,
    val indentPx: Int,
    val fontScale: Float,
    val density: Float,
)

/** The laid-out title and time of one block, reused while the [TextKey] stays the same. */
private class BlockText {
    private var key: TextKey? = null
    var title: List<TextLayoutResult> = emptyList()
        private set
    var time: List<TextLayoutResult> = emptyList()
        private set

    fun layouts(key: TextKey, measure: () -> Pair<List<TextLayoutResult>, List<TextLayoutResult>>): BlockText {
        if (this.key != key) {
            val (t, tm) = measure()
            title = t
            time = tm
            this.key = key
        }
        return this
    }
}

/**
 * One event block (DESIGN 5.3): full colour, radius 6, inner line of 1 px in the ink colour at 30 %, 1 px ring in the
 * page colour, title 12/600 and the time line 11, hatching for read-only events, faded colours for past events
 * (35 % of the page colour mixed in, AN-15), a warning symbol before the title for a conflict. Everything is drawn
 * in one `drawWithCache` pass. The text is laid out once per [TextKey] and kept in the block, so a zoom that only changes
 * the height lays out nothing. The screen reader gets one node with a description.
 */
@Composable
private fun EventBlock(
    event: GridEvent,
    past: Boolean,
    faded: Boolean,
    zone: ZoneId,
    textMeasurer: TextMeasurer,
    titleStyle: TextStyle,
    timeStyle: TextStyle,
    warningIcon: Painter,
    texts: EventTexts,
    calendarName: String?,
    background: Color,
    fade: Float,
    openLabel: String,
    onOpen: () -> Unit,
) {
    val occurrence = event.occurrence
    val look = remember(occurrence.color, past, background, fade) {
        BlockColors.of(occurrence.color, past, background.toArgb(), fade.toDouble())
    }
    val description = remember(occurrence, past, zone, texts, calendarName) {
        texts.describe(
            occurrence.title, occurrence.time, occurrence.location, calendarName, occurrence.readOnly, occurrence.hasConflict, past, zone,
        )
    }
    val timeText = remember(occurrence, zone) {
        val time = occurrence.time as? EventTime.Timed
        val range = if (time != null) WeekTimeText.range(time.start, time.end, zone) else ""
        if (occurrence.location.isNullOrBlank()) range else "$range · ${occurrence.location}"
    }
    val blockText = remember(occurrence, zone) { BlockText() }
    val title = occurrence.title
    val conflict = occurrence.hasConflict
    val readOnly = occurrence.readOnly
    val ringColor = background

    Box(
        Modifier
            .then(if (faded) Modifier.graphicsLayer { alpha = GHOST_ALPHA } else Modifier)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                // The way to the detail view without a touch gesture (A5): the action of the screen reader.
                onClick(label = openLabel) {
                    onOpen()
                    true
                }
            }
            .drawWithCache {
                val d = density
                val w = size.width
                val h = size.height
                val one = 1.dp.toPx()
                val radius = NcShapes.event.topStart.toPx(size, this)
                val blockLook = EventBlockLook.of(w / d, h / d, w / d + 3f)
                val padStart = blockLook.padStartDp * d
                val padTop = blockLook.padTopDp * d
                val padEnd = blockLook.padEndDp * d
                val innerWidth = (w - padStart - padEnd).toInt().coerceAtLeast(0)
                val iconSize = ICON_SIZE.toPx()
                // The first line starts after the conflict symbol: icon plus 3 dp.
                val indent = if (conflict) (ICON_SIZE + 3.dp).toPx().toInt() else 0
                val key = TextKey(
                    innerWidth = innerWidth,
                    lines = blockLook.titleLines,
                    sizeSp = blockLook.titleSizeSp,
                    tight = blockLook.tight,
                    showTime = blockLook.showTime && timeText.isNotEmpty(),
                    indentPx = indent,
                    fontScale = fontScale,
                    density = d,
                )
                val laid = blockText.layouts(key) {
                    val style = titleStyle.copy(
                        fontSize = blockLook.titleSizeSp.sp,
                        letterSpacing = if (blockLook.tight) (-0.01).em else titleStyle.letterSpacing,
                    )
                    val titleLines = measureLines(textMeasurer, title, style, blockLook.titleLines, (innerWidth - indent).toFloat(), innerWidth.toFloat())
                    val timeLines = if (key.showTime) {
                        measureLines(textMeasurer, timeText, timeStyle.copy(lineHeight = 14.sp), TIME_LINES, innerWidth.toFloat(), innerWidth.toFloat())
                    } else {
                        emptyList()
                    }
                    titleLines to timeLines
                }
                val titleLines = laid.title
                val timeLines = laid.time
                val titleHeight = titleLines.sumOf { it.size.height }
                val timeTop = padTop + titleHeight + one
                val timeHeight = timeLines.sumOf { it.size.height }
                val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(radius))) }
                val hatch = if (readOnly) {
                    Path().apply {
                        for (c in BlockBox.hatchSums(w, h, unit = d)) {
                            moveTo(c, 0f)
                            lineTo(c - h, h)
                        }
                    }
                } else {
                    null
                }
                onDrawBehind {
                    drawRoundRect(ringColor, Offset(-one, -one), Size(w + 2 * one, h + 2 * one), CornerRadius(radius + one))
                    drawRoundRect(look.fill, size = size, cornerRadius = CornerRadius(radius))
                    if (hatch != null) clipPath(shape) { drawPath(hatch, look.hatch, style = Stroke(one)) }
                    drawRoundRect(
                        look.line,
                        Offset(one / 2f, one / 2f),
                        Size(w - one, h - one),
                        CornerRadius(radius - one / 2f),
                        style = Stroke(one),
                    )
                    clipRect(0f, 0f, w, h) {
                        if (conflict) {
                            translate(padStart, padTop + (15.dp.toPx() - iconSize) / 2f) {
                                with(warningIcon) { draw(Size(iconSize, iconSize), colorFilter = ColorFilter.tint(look.text)) }
                            }
                        }
                        var y = padTop
                        for ((i, line) in titleLines.withIndex()) {
                            drawText(line, color = look.text, topLeft = Offset(padStart + if (i == 0) indent else 0, y))
                            y += line.size.height
                        }
                        if (timeLines.isNotEmpty() && timeTop + timeHeight <= h) {
                            var ty = timeTop
                            for (line in timeLines) {
                                drawText(line, color = look.text.copy(alpha = 0.85f), topLeft = Offset(padStart, ty))
                                ty += line.size.height
                            }
                        }
                    }
                }
            },
    )
}

/** The time line is one line, cut with an ellipsis when it is too wide, like the dummy (`.es`, DESIGN 5.3). */
private const val TIME_LINES = 1

/**
 * The lines of [text] as separate layouts, broken word-wise by [WordWrap]: no word is broken inside, a word that does not
 * fit is cut with an ellipsis on its line (E2). The first line may be narrower ([firstWidth], the conflict symbol).
 */
internal fun measureLines(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    maxLines: Int,
    firstWidth: Float,
    width: Float,
): List<TextLayoutResult> {
    fun widthOf(s: String): Float = measurer.measure(text = s, style = style, softWrap = false, maxLines = 1, skipCache = true).size.width.toFloat()
    return WordWrap.lines(text, maxLines, firstWidth, width, ::widthOf).map { line ->
        measurer.measure(text = line, style = style, softWrap = false, maxLines = 1, overflow = TextOverflow.Clip, skipCache = true)
    }
}

/** Size of the conflict symbol in front of the title. */
private val ICON_SIZE = 11.dp

/** The block of the selected event stays visible but faded where it was (DESIGN 7, `.ph`). */
internal const val GHOST_ALPHA = 0.35f

/** The colours of a block or bar: fill and text, faded for past events (AN-15), plus the ink based lines. */
internal class BlockColors(
    val fill: Color,
    val text: Color,
    /** Inner line, ink at 30 %. */
    val line: Color,
    /** Hatching of read-only events, ink at 18 %. */
    val hatch: Color,
) {
    companion object {
        /** [color] is the calendar colour (ARGB), [surface] the page colour a past event fades towards. */
        fun of(color: Int, past: Boolean, surface: Int, fade: Double): BlockColors {
            val ink = ColorMath.inkFor(color)
            val fill = if (past) ColorMath.fadePast(color, surface, fade) else color
            val text = if (past) ColorMath.fadePast(ink, surface, fade) else ink
            val inkColor = Color(ink)
            return BlockColors(Color(fill), Color(text), inkColor.copy(alpha = 0.30f), inkColor.copy(alpha = 0.18f))
        }
    }
}
