package de.lulurobb.nckalender.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceComposable
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.theme.SystemAccent

/*
 * The two home screen widgets with Jetpack Glance (WI-01, WI-02) and their taps (WI-04). The views only draw the models of
 * WidgetModels.kt; the data comes from WidgetData. Glance can draw the month grid well enough (rows and columns with
 * weights, small coloured boxes as dots), so no RemoteViews of our own are needed.
 */

/** The month widget (WI-01): title, weekday header, six weeks with today marked, event dots and "+N". */
class MonthWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetData.month(context)
        val colors = WidgetColors.of(context)
        provideContent {
            WidgetSurface(colors) {
                when (state) {
                    WidgetState.SignedOut -> SignedOutHint(context, colors, R.string.widget_sign_in)
                    WidgetState.OpenApp -> SignedOutHint(context, colors, R.string.widget_open_app)
                    is WidgetState.Ready -> MonthContent(context, state.model, colors)
                }
            }
        }
    }
}

/** The week widget (WI-02): the days of the current week as a list of their events. */
class WeekWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = WidgetData.week(context)
        val colors = WidgetColors.of(context)
        provideContent {
            WidgetSurface(colors) {
                when (state) {
                    WidgetState.SignedOut -> SignedOutHint(context, colors, R.string.widget_sign_in)
                    WidgetState.OpenApp -> SignedOutHint(context, colors, R.string.widget_open_app)
                    is WidgetState.Ready -> WeekContent(context, state.model, colors)
                }
            }
        }
    }
}

/** Light and dark palette of the widgets as the day/night pair of Glance colours. */
internal class WidgetColors(private val light: WidgetPalette, private val dark: WidgetPalette) {
    private fun pair(pick: (WidgetPalette) -> Int) = ColorProvider(day = Color(pick(light)), night = Color(pick(dark)))

    val surface get() = pair { it.surface }
    val label get() = pair { it.label }
    val label2 get() = pair { it.label2 }
    val label3 get() = pair { it.label3 }
    val accentFill get() = pair { it.accentFill }
    val onAccent get() = pair { it.onAccent }

    companion object {
        fun of(context: Context): WidgetColors {
            val tones = SystemAccent.read(context)
            return WidgetColors(WidgetPalette.of(dark = false, tones = tones), WidgetPalette.of(dark = true, tones = tones))
        }
    }
}

private fun tap(context: Context, target: WidgetTarget): Action = actionStartActivity(WidgetIntents.of(context, target))

private fun solid(color: Int): ColorProvider = ColorProvider(Color(color))

@Composable
@GlanceComposable
private fun WidgetSurface(colors: WidgetColors, content: @Composable () -> Unit) {
    Box(
        modifier = GlanceModifier.fillMaxSize().background(colors.surface).cornerRadius(24.dp).padding(8.dp),
        content = { content() },
    )
}

@Composable
@GlanceComposable
private fun SignedOutHint(context: Context, colors: WidgetColors, @androidx.annotation.StringRes text: Int) {
    Box(
        modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(WidgetIntents.openApp(context))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = context.getString(text),
            style = TextStyle(color = colors.label2, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
        )
    }
}

@Composable
@GlanceComposable
private fun MonthContent(context: Context, model: MonthWidgetModel, colors: WidgetColors) {
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Text(
            text = model.title,
            style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
            modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)
                .clickable(tap(context, WidgetTarget.Month(model.titleDate))),
        )
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            model.weekdays.forEach { name ->
                Text(
                    text = name,
                    style = TextStyle(color = colors.label2, fontSize = 11.sp, textAlign = TextAlign.Center),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
        }
        model.weeks.forEach { week ->
            Row(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                week.forEach { cell -> DayCell(context, cell, colors, GlanceModifier.defaultWeight().fillMaxHeight()) }
            }
        }
    }
}

@Composable
@GlanceComposable
private fun DayCell(context: Context, cell: MonthCell, colors: WidgetColors, modifier: GlanceModifier) {
    val numberColor = when {
        cell.isToday -> colors.onAccent
        cell.inMonth -> colors.label
        else -> colors.label3
    }
    Column(
        modifier = modifier.clickable(tap(context, WidgetTarget.Day(cell.date))),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = if (cell.isToday) GlanceModifier.size(22.dp).background(colors.accentFill).cornerRadius(11.dp) else GlanceModifier.size(22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = cell.date.dayOfMonth.toString(), style = TextStyle(color = numberColor, fontSize = 12.sp, textAlign = TextAlign.Center))
        }
        Row(modifier = GlanceModifier.height(10.dp), verticalAlignment = Alignment.CenterVertically) {
            cell.dotColors.forEach { color ->
                Box(modifier = GlanceModifier.size(5.dp).background(solid(color)).cornerRadius(3.dp)) {}
                Spacer(GlanceModifier.width(2.dp))
            }
            if (cell.more > 0) {
                Text(text = "+${cell.more}", style = TextStyle(color = colors.label2, fontSize = 8.sp))
            }
        }
    }
}

/** One row of the week list: a day header or an event of that day. */
private sealed interface WeekRow {
    data class Header(val day: WeekDay) : WeekRow
    data class Entry(val entry: WeekEntry) : WeekRow
}

@Composable
@GlanceComposable
private fun WeekContent(context: Context, model: WeekWidgetModel, colors: WidgetColors) {
    val rows = model.days.flatMap { day -> listOf<WeekRow>(WeekRow.Header(day)) + day.entries.map { WeekRow.Entry(it) } }
    LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
        items(rows) { row ->
            when (row) {
                is WeekRow.Header -> {
                    val day = row.day
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp).clickable(tap(context, WidgetTarget.Day(day.date))),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = if (day.isToday) {
                                GlanceModifier.background(colors.accentFill).cornerRadius(10.dp).padding(horizontal = 8.dp, vertical = 1.dp)
                            } else {
                                GlanceModifier.padding(horizontal = 8.dp, vertical = 1.dp)
                            },
                        ) {
                            Text(
                                text = day.label,
                                style = TextStyle(color = if (day.isToday) colors.onAccent else colors.label2, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1,
                            )
                        }
                    }
                }
                is WeekRow.Entry -> {
                    val entry = row.entry
                    val textColor = if (entry.isPast) colors.label3 else colors.label
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 1.dp).clickable(tap(context, WidgetTarget.Occurrence(entry.ref))),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = GlanceModifier.width(3.dp).height(14.dp).background(solid(entry.color)).cornerRadius(2.dp)) {}
                        Spacer(GlanceModifier.width(6.dp))
                        Text(text = entry.time, style = TextStyle(color = if (entry.isPast) colors.label3 else colors.label2, fontSize = 11.sp), maxLines = 1, modifier = GlanceModifier.width(52.dp))
                        Text(text = entry.title, style = TextStyle(color = textColor, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1, modifier = GlanceModifier.defaultWeight())
                    }
                }
            }
        }
    }
}
