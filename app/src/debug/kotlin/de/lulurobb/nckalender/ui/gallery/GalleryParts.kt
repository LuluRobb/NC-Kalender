package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import de.lulurobb.nckalender.viewlogic.color.ColorMath

/** A scrolling page for component demos: status bar and navigation bar insets, 16 at the sides, a title. */
@Composable
internal fun GalleryPage(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(NcTheme.colors.bg)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 16.dp),
    ) {
        Text(title, style = NcTheme.type.titleLarge, color = NcTheme.colors.label, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        content()
    }
}

/**
 * A labelled sample: the label (12, `label-2`) above, the sample below, 16 at the sides. With [fullWidth] only the
 * label has the 16 side margin and the sample gets the full width (for rows that bring their own side padding,
 * like the chip row).
 */
@Composable
internal fun Demo(label: String, modifier: Modifier = Modifier, fullWidth: Boolean = false, content: @Composable () -> Unit) {
    val side = if (fullWidth) Modifier else Modifier.padding(horizontal = 16.dp)
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = NcTheme.type.label, color = NcTheme.colors.label2, modifier = Modifier.padding(horizontal = 16.dp))
        Box(Modifier.fillMaxWidth().then(side)) { content() }
    }
}

/** A row with a text and a control at the end. */
@Composable
internal fun GalleryRow(label: String, control: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = NcTheme.type.body, color = NcTheme.colors.label)
        control()
    }
}

/**
 * A scrolling backdrop that looks like the week grid of the calendar view: hour lines and coloured event blocks in
 * three columns. It is the Haze source ([barSource]), so the bars on top show the blur. [topPadding] and
 * [bottomPadding] keep the first and last hours free of the bars. Starts at 7:00.
 */
@Composable
internal fun DemoBackdrop(
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 0.dp,
    onEventClick: ((Int) -> Unit)? = null,
) {
    val colors = NcTheme.colors
    val hour = 60.dp
    val gutter = 50.dp
    val density = LocalDensity.current
    val scroll = rememberScrollState(with(density) { (hour * 7).roundToPx() })
    Box(modifier.background(colors.bg).barSource().verticalScroll(scroll)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(hour * 24 + topPadding + bottomPadding)) {
            val columnWidth = (maxWidth - gutter) / 3
            Canvas(Modifier.fillMaxSize()) {
                for (h in 0..24) {
                    val y = (topPadding + hour * h).toPx()
                    drawLine(colors.grid, Offset(gutter.toPx(), y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    val half = y + hour.toPx() / 2
                    drawLine(colors.gridHalf, Offset(gutter.toPx(), half), Offset(size.width, half), strokeWidth = 1.dp.toPx())
                }
                for (c in 0..3) {
                    val x = (gutter + columnWidth * c).toPx()
                    drawLine(colors.grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                }
            }
            for (h in 0..23) {
                Text(
                    "%02d:00".format(h),
                    style = NcTheme.type.label.copy(fontWeight = FontWeight.Normal),
                    color = colors.label2,
                    modifier = Modifier.offset(x = 6.dp, y = topPadding + hour * h - 8.dp),
                )
            }
            FakeData.demoEvents.forEachIndexed { index, event ->
                val background = Color(CalendarPalette.colorAt(event.colorIndex))
                val ink = Color(ColorMath.inkFor(CalendarPalette.colorAt(event.colorIndex)))
                Column(
                    Modifier
                        .offset(x = gutter + columnWidth * event.column + 1.dp, y = topPadding + hour * event.startHour)
                        .size(columnWidth - 2.dp, hour * event.hours)
                        .clip(NcShapes.event)
                        .background(background)
                        .then(if (onEventClick != null) Modifier.clickable { onEventClick(index) } else Modifier)
                        .padding(start = 5.dp, end = 4.dp, top = 2.dp),
                ) {
                    Text(event.title, style = NcTheme.type.labelStrong, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(event.detail, style = NcTheme.type.caption, color = ink.copy(alpha = 0.85f), maxLines = 1)
                }
            }
        }
    }
}
