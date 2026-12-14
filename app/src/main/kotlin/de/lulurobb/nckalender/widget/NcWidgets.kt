package de.lulurobb.nckalender.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceComposable
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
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
import de.lulurobb.nckalender.platform.NcPlatform
import de.lulurobb.nckalender.ui.theme.AccentSourceResolver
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
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val state = WidgetData.month(context, MonthPageStore.offset(context, appWidgetId))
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
        /** The colours for the accent source of the setting "Akzentfarbe" (DA-07), the same resolver as the app. */
        fun of(context: Context): WidgetColors {
            val platform = NcPlatform.get(context)
            val tones = AccentSourceResolver.resolve(
                platform.settingsStore.settings.value.accentSource,
                platform.serverAccentColor.value,
                SystemAccent.read(context),
            )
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
        modifier = GlanceModifier.fillMaxSize().background(colors.surface).cornerRadius(24.dp).padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 12.dp),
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

/** The arrows of the month header (WI-01): pages the month of this widget by [DELTA] and draws it again. */
class MonthPageCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val delta = parameters[DELTA] ?: return
        MonthPageStore.page(context, GlanceAppWidgetManager(context).getAppWidgetId(glanceId), delta)
        MonthWidget().update(context, glanceId)
    }

    companion object {
        val DELTA = ActionParameters.Key<Int>("delta")
    }
}

private fun page(delta: Int): Action = actionRunCallback<MonthPageCallback>(actionParametersOf(MonthPageCallback.DELTA to delta))

@Composable
@GlanceComposable
private fun MonthContent(context: Context, model: MonthWidgetModel, colors: WidgetColors) {
    Column(modifier = GlanceModifier.fillMaxSize()) {
        // Header 44 dp (DESIGN 9.2): title left, the two arrows 40 dp right.
        Row(modifier = GlanceModifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = model.title,
                style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight().clickable(tap(context, WidgetTarget.Month(model.titleDate))),
            )
            ArrowButton(R.drawable.nc_ic_left, context.getString(R.string.widget_prev_month), colors, page(-1))
            ArrowButton(R.drawable.nc_ic_right, context.getString(R.string.widget_next_month), colors, page(1))
        }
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
private fun ArrowButton(icon: Int, description: String, colors: WidgetColors, action: Action) {
    Box(modifier = GlanceModifier.size(40.dp).clickable(action), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = description,
            colorFilter = ColorFilter.tint(colors.label),
            modifier = GlanceModifier.size(24.dp),
        )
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
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = if (cell.isToday) GlanceModifier.size(22.dp).background(colors.accentFill).cornerRadius(11.dp) else GlanceModifier.size(22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = cell.date.dayOfMonth.toString(), style = TextStyle(color = numberColor, fontSize = 12.sp, textAlign = TextAlign.Center))
        }
        // Up to three dots 5 x 5 in the calendar colour, 3 apart; more events: a fourth dot in label-3 (no "+").
        Row(modifier = GlanceModifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            cell.dotColors.forEachIndexed { index, color ->
                if (index > 0) Spacer(GlanceModifier.width(3.dp))
                Dot(solid(color))
            }
            if (cell.more > 0) {
                if (cell.dotColors.isNotEmpty()) Spacer(GlanceModifier.width(3.dp))
                Dot(colors.label3)
            }
        }
    }
}

@Composable
@GlanceComposable
private fun Dot(color: ColorProvider) {
    Box(modifier = GlanceModifier.size(5.dp).background(color).cornerRadius(3.dp)) {}
}

@Composable
@GlanceComposable
private fun WeekContent(context: Context, model: WeekWidgetModel, colors: WidgetColors) {
    // Seven columns (DESIGN 9.2): weekday 11 sp, day number 14 sp (today circled 24 dp), up to three bars 16 dp, then "+N".
    Row(modifier = GlanceModifier.fillMaxSize()) {
        model.days.forEach { day ->
            Column(modifier = GlanceModifier.defaultWeight().fillMaxHeight().padding(horizontal = 1.dp)) {
                Column(
                    modifier = GlanceModifier.fillMaxWidth().clickable(tap(context, WidgetTarget.Day(day.date))),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(text = day.weekday, style = TextStyle(color = colors.label2, fontSize = 11.sp, textAlign = TextAlign.Center), maxLines = 1)
                    Box(
                        modifier = if (day.isToday) GlanceModifier.size(24.dp).background(colors.accentFill).cornerRadius(12.dp) else GlanceModifier.size(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = day.dayNumber,
                            style = TextStyle(
                                color = if (day.isToday) colors.onAccent else colors.label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }
                }
                day.entries.forEach { entry ->
                    Spacer(GlanceModifier.height(3.dp))
                    Box(
                        modifier = GlanceModifier.fillMaxWidth().height(16.dp).background(solid(entry.color)).cornerRadius(4.dp)
                            .padding(horizontal = 3.dp).clickable(tap(context, WidgetTarget.Occurrence(entry.ref))),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(text = entry.title, style = TextStyle(color = solid(entry.ink), fontSize = 10.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    }
                }
                if (day.more > 0) {
                    Spacer(GlanceModifier.height(3.dp))
                    Text(
                        text = "+${day.more}",
                        style = TextStyle(color = colors.label2, fontSize = 10.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                        modifier = GlanceModifier.fillMaxWidth().clickable(tap(context, WidgetTarget.Day(day.date))),
                    )
                }
            }
        }
    }
}
