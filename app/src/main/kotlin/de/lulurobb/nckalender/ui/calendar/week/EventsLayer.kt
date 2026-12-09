package de.lulurobb.nckalender.ui.calendar.week

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.ColorMath
import de.lulurobb.nckalender.viewlogic.grid.GridEvent
import de.lulurobb.nckalender.viewlogic.period.EventSpan
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/** The strings of the screen reader descriptions of event blocks and bars, read once per page. */
internal class EventTexts(
    private val timed: String,
    private val allDay: String,
    private val location: String,
    private val readOnly: String,
    private val conflict: String,
    private val past: String,
) {
    fun describe(title: String, time: EventTime, location: String?, readOnly: Boolean, conflict: Boolean, past: Boolean, zone: ZoneId): String {
        var text = when (time) {
            is EventTime.Timed -> timed.format(title, WeekTimeText.clock(time.start, zone), WeekTimeText.clock(time.end, zone))
            is EventTime.AllDay -> allDay.format(title)
        }
        if (!location.isNullOrBlank()) text = this.location.format(text, location)
        if (readOnly) text = this.readOnly.format(text)
        if (conflict) text = this.conflict.format(text)
        if (past) text = this.past.format(text)
        return text
    }
}

@Composable
internal fun rememberEventTexts(): EventTexts {
    val timed = stringResource(R.string.calendar_cd_event_timed)
    val allDay = stringResource(R.string.calendar_cd_event_all_day)
    val location = stringResource(R.string.calendar_cd_event_location)
    val readOnly = stringResource(R.string.calendar_cd_event_read_only)
    val conflict = stringResource(R.string.calendar_cd_event_conflict)
    val past = stringResource(R.string.calendar_cd_event_past)
    return remember(timed, allDay, location, readOnly, conflict, past) { EventTexts(timed, allDay, location, readOnly, conflict, past) }
}

/**
 * The event blocks of the time axis (AN-10, AN-15, TE-14), one layout node per block at the position of
 * [PageGeometry.contentGeometry] and the whole layer shifted by the scroll offset with a graphics layer. Scrolling
 * therefore changes only that layer property: nothing recomposes and no block is measured again. A change of the
 * hour height runs the measure pass of this one layout (blocks are placed and sized there), not a recomposition.
 * Every block draws itself in one pass ([EventBlock]); the keys are the occurrence refs, so a block keeps its
 * node when the list changes.
 */
@Composable
internal fun EventsLayer(
    events: List<GridEvent>,
    geometry: PageGeometry,
    now: Instant,
    zone: ZoneId,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    val type = NcTheme.type
    val textMeasurer = rememberTextMeasurer(cacheSize = 96)
    val warning = painterResource(NcIcons.Warning)
    val texts = rememberEventTexts()
    val titleStyle = remember(type) { type.labelStrong.copy(lineHeight = 15.sp) }
    val timeStyle = remember(type) { type.caption }
    val bg = colors.bg
    val fade = colors.pastFade
    val densityPx = LocalDensity.current.density

    Layout(
        content = {
            for (event in events) {
                key(event.ref) {
                    val past = EventSpan.isPast(event.occurrence.time, now, zone)
                    EventBlock(
                        event = event,
                        past = past,
                        zone = zone,
                        textMeasurer = textMeasurer,
                        titleStyle = titleStyle,
                        timeStyle = timeStyle,
                        warningIcon = warning,
                        texts = texts,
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
            val box = BlockBox.eventBox(g.eventRect(events[index]), densityPx, g.metrics.minBlockHeight)
            val width = box.width.roundToInt().coerceAtLeast(0)
            val height = box.height.roundToInt().coerceAtLeast(0)
            Triple(measurable.measure(Constraints.fixed(width, height)), box.left.roundToInt(), box.top.roundToInt())
        }
        layout(constraints.maxWidth, g.contentHeight.roundToInt()) {
            for ((placeable, x, y) in placed) placeable.place(x, y)
        }
    }
}

/**
 * One event block (DESIGN 5.3): full colour, radius 6, inner line of 1 px in the ink colour at 30 %, 1 px ring in the
 * page colour, title 12/600 and the time line 11, hatching for read-only events, faded colours for past events
 * (35 % of the page colour mixed in, AN-15), a warning symbol before the title for a conflict. Everything is drawn
 * in one `drawWithCache` pass; the cache is rebuilt only when the block size changes, so the text is laid out once
 * per size. The screen reader gets one node with a description.
 */
@Composable
private fun EventBlock(
    event: GridEvent,
    past: Boolean,
    zone: ZoneId,
    textMeasurer: TextMeasurer,
    titleStyle: TextStyle,
    timeStyle: TextStyle,
    warningIcon: Painter,
    texts: EventTexts,
    background: Color,
    fade: Float,
) {
    val occurrence = event.occurrence
    val look = remember(occurrence.color, past, background, fade) {
        BlockColors.of(occurrence.color, past, background.toArgb(), fade.toDouble())
    }
    val description = remember(occurrence, past, zone, texts) {
        texts.describe(occurrence.title, occurrence.time, occurrence.location, occurrence.readOnly, occurrence.hasConflict, past, zone)
    }
    val timeText = remember(occurrence, zone) {
        val time = occurrence.time as? EventTime.Timed
        val range = if (time != null) WeekTimeText.range(time.start, time.end, zone) else ""
        if (occurrence.location.isNullOrBlank()) range else "$range \u00B7 ${occurrence.location}"
    }
    val title = occurrence.title
    val conflict = occurrence.hasConflict
    val readOnly = occurrence.readOnly
    val ringColor = background

    Box(
        Modifier
            .semantics(mergeDescendants = true) { contentDescription = description }
            .drawWithCache {
                val d = density
                val w = size.width
                val h = size.height
                val one = 1.dp.toPx()
                val radius = 6.dp.toPx()
                val laneWidthDp = w / d + 3f
                val blockLook = EventBlockLook.of(w / d, h / d, laneWidthDp)
                val padStart = blockLook.padStartDp * d
                val padTop = blockLook.padTopDp * d
                val padEnd = blockLook.padEndDp * d
                val innerWidth = (w - padStart - padEnd).toInt().coerceAtLeast(0)
                val iconSize = 11.dp.toPx()
                val indent = if (conflict) 14.sp else 0.sp
                val style = titleStyle.copy(
                    fontSize = blockLook.titleSizeSp.sp,
                    letterSpacing = if (blockLook.tight) (-0.01).em else titleStyle.letterSpacing,
                    textIndent = TextIndent(firstLine = indent),
                )
                val titleLayout = textMeasurer.measure(
                    text = title,
                    style = style,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = blockLook.titleLines > 1,
                    maxLines = blockLook.titleLines,
                    constraints = Constraints(maxWidth = innerWidth),
                )
                val timeLayout = if (blockLook.showTime && timeText.isNotEmpty()) {
                    textMeasurer.measure(
                        text = timeText,
                        style = timeStyle.copy(lineHeight = 14.sp),
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                        maxLines = 1,
                        constraints = Constraints(maxWidth = innerWidth),
                    )
                } else {
                    null
                }
                val timeTop = padTop + titleLayout.size.height + one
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
                        drawText(titleLayout, color = look.text, topLeft = Offset(padStart, padTop))
                        if (timeLayout != null && timeTop + timeLayout.size.height <= h) {
                            drawText(timeLayout, color = look.text.copy(alpha = 0.85f), topLeft = Offset(padStart, timeTop))
                        }
                    }
                }
            },
    )
}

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
