package de.lulurobb.nckalender.ui.gallery

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.ObjectId
import de.lulurobb.nckalender.model.Occurrence
import de.lulurobb.nckalender.model.OccurrenceRef
import de.lulurobb.nckalender.model.settings.WeekStart
import de.lulurobb.nckalender.ui.theme.NcTheme
import de.lulurobb.nckalender.viewlogic.color.CalendarPalette
import de.lulurobb.nckalender.widget.MonthWidgetBuilder
import de.lulurobb.nckalender.widget.MonthWidgetModel
import de.lulurobb.nckalender.widget.WeekWidgetBuilder
import de.lulurobb.nckalender.widget.WeekWidgetModel
import de.lulurobb.nckalender.widget.WidgetPalette
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Gallery scenarios of the home screen widgets (S2-4, WI-01, WI-02, DESIGN 6.13). **Approximation:** the real widgets are
 * drawn by Glance in the launcher; these scenarios draw the same models (`MonthWidgetBuilder`, `WeekWidgetBuilder`,
 * `WidgetPalette`) with Compose, so layout, colours and texts can be reviewed without a launcher. Fixed time as in the
 * other scenarios: Wednesday 9 December 2026, 10:20 in Europe/Berlin. Light and dark follow the `theme` extra.
 */
internal object WidgetScenarios {

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 9)
    private val now = ZonedDateTime.of(today, LocalTime.of(10, 20), zone).toInstant()

    val all: List<Scenario> = listOf(
        Scenario("widget-month", "Widgets", "Monats-Widget (Näherung in Compose)") { WidgetPage("Monats-Widget (Näherung in Compose)") { MonthPreview() } },
        Scenario("widget-week", "Widgets", "Wochen-Widget (Näherung in Compose)") { WidgetPage("Wochen-Widget (Näherung in Compose)") { WeekPreview() } },
        Scenario("widget-signed-out", "Widgets", "Widget ohne Konto (Näherung in Compose)") { WidgetPage("Widget ohne Konto (Näherung in Compose)") { HintPreview() } },
    )

    private var nextId = 1L

    private fun event(day: LocalDate, from: String, to: String, color: Int, title: String): Occurrence = Occurrence(
        ref = OccurrenceRef(ObjectId(nextId++), ""), calendarId = CalendarId(1), title = title, location = null,
        time = EventTime.Timed(
            ZonedDateTime.of(day, LocalTime.parse(from), zone).toInstant(),
            ZonedDateTime.of(day, LocalTime.parse(to), zone).toInstant(),
            zone.id,
        ),
        color = color, isRecurring = false, readOnly = false, hasConflict = false,
    )

    private fun bar(from: LocalDate, to: LocalDate, color: Int, title: String): Occurrence = Occurrence(
        ref = OccurrenceRef(ObjectId(nextId++), ""), calendarId = CalendarId(1), title = title, location = null,
        time = EventTime.AllDay(from, to), color = color, isRecurring = false, readOnly = false, hasConflict = false,
    )

    private fun data(): List<Occurrence> {
        val c = { i: Int -> CalendarPalette.colorAt(i) }
        return listOf(
            event(today, "09:00", "10:00", c(0), "Teamrunde"),
            event(today, "12:30", "13:30", c(1), "Mittagessen mit Anna"),
            event(today, "16:00", "17:30", c(2), "Zahnarzt"),
            event(today.plusDays(1), "08:15", "09:00", c(0), "Daily"),
            event(today.plusDays(3), "19:00", "22:00", c(3), "Kino"),
            event(today.minusDays(2), "10:00", "11:00", c(1), "Planung"),
            event(today.plusDays(8), "14:00", "15:00", c(2), "Abnahme"),
            bar(today.plusDays(4), today.plusDays(6), c(4), "Urlaub"),
            bar(today, today, c(5), "Geburtstag Max"),
            event(today.plusDays(8), "09:00", "10:00", c(0), "Review"),
            event(today.plusDays(8), "11:00", "12:00", c(1), "Sprint"),
            event(today.plusDays(1), "10:00", "11:00", c(1), "Design"),
            event(today.plusDays(1), "13:00", "14:00", c(2), "Kunde"),
            event(today.plusDays(1), "15:00", "16:00", c(3), "Review"),
        )
    }

    private fun monthModel(): MonthWidgetModel = MonthWidgetBuilder.build(today, WeekStart.MONDAY, data(), zone, Locale.GERMANY)

    private fun weekModel(): WeekWidgetModel = WeekWidgetBuilder.build(today, now, WeekStart.MONDAY, data(), zone, Locale.GERMANY)

    @Composable
    private fun palette(): WidgetPalette = WidgetPalette.of(NcTheme.colors.isDark, null)

    @Composable
    private fun WidgetPage(title: String, content: @Composable () -> Unit) = GalleryPage(title) {
        Box(Modifier.fillMaxWidth().padding(16.dp)) { content() }
    }

    /** A neutral, mid-tone wallpaper behind the card (DESIGN 6.13), so the 92 percent surface is visible in light and dark. */
    @Composable
    private fun Surface(height: Int, content: @Composable () -> Unit) {
        val p = palette()
        val wallpaper = if (NcTheme.colors.isDark) listOf(Color(0xFF55615B), Color(0xFF625A50)) else listOf(Color(0xFFC9D3CC), Color(0xFFE7E1D6))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(wallpaper)).padding(12.dp)) {
            Box(
                Modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(24.dp)).background(Color(p.surface))
                    .padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 12.dp),
            ) { content() }
        }
    }

    @Composable
    private fun Dot(color: Color) = Box(Modifier.size(5.dp).clip(CircleShape).background(color))

    @Composable
    private fun MonthPreview() {
        val p = palette()
        val model = monthModel()
        Surface(height = 300) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(model.title, color = Color(p.label), fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    listOf(R.drawable.nc_ic_left, R.drawable.nc_ic_right).forEach {
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            Image(painterResource(it), null, colorFilter = ColorFilter.tint(Color(p.label)), modifier = Modifier.size(24.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    model.weekdays.forEach { Text(it, color = Color(p.label2), fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
                }
                model.weeks.forEach { week ->
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        week.forEach { cell ->
                            Column(Modifier.weight(1f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.size(22.dp).then(if (cell.isToday) Modifier.clip(CircleShape).background(Color(p.accentFill)) else Modifier),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        cell.date.dayOfMonth.toString(),
                                        fontSize = 12.sp,
                                        color = Color(if (cell.isToday) p.onAccent else if (cell.inMonth) p.label else p.label3),
                                    )
                                }
                                Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    cell.dotColors.forEach { Dot(Color(it)) }
                                    if (cell.more > 0) Dot(Color(p.label3))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun WeekPreview() {
        val p = palette()
        val model = weekModel()
        Surface(height = 160) {
            Row(Modifier.fillMaxSize()) {
                model.days.forEach { day ->
                    Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 1.dp)) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(day.weekday, fontSize = 11.sp, color = Color(p.label2), maxLines = 1)
                            Box(
                                Modifier.size(24.dp).then(if (day.isToday) Modifier.clip(CircleShape).background(Color(p.accentFill)) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(day.dayNumber, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(if (day.isToday) p.onAccent else p.label))
                            }
                        }
                        day.entries.forEach { entry ->
                            Box(
                                Modifier.padding(top = 3.dp).fillMaxWidth().height(16.dp).clip(RoundedCornerShape(4.dp)).background(Color(entry.color)).padding(horizontal = 3.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(entry.title, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(entry.ink), maxLines = 1, overflow = TextOverflow.Clip)
                            }
                        }
                        if (day.more > 0) {
                            Text(
                                "+${day.more}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(p.label2), textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 3.dp).fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun HintPreview() {
        val p = palette()
        Surface(height = 160) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.widget_sign_in), color = Color(p.label2), fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            }
        }
    }
}
