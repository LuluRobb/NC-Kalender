package de.lulurobb.nckalender.ui.form

import androidx.compose.material3.ripple
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.indication
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.disabled
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.event.Frequency
import de.lulurobb.nckalender.model.event.RecurrenceEnd
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcBarButton
import de.lulurobb.nckalender.ui.components.NcChipRow
import de.lulurobb.nckalender.ui.components.NcChoiceChip
import de.lulurobb.nckalender.ui.components.NcFieldLabel
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcPill
import de.lulurobb.nckalender.ui.components.NcRadio
import de.lulurobb.nckalender.ui.components.NcRowDivider
import de.lulurobb.nckalender.ui.components.NcSectionHeader
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.TopBarTitleAlign
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.components.ncContentWidth
import de.lulurobb.nckalender.ui.components.ncFocusRing
import de.lulurobb.nckalender.ui.icons.NcIcon
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcShapes
import de.lulurobb.nckalender.ui.theme.NcTheme
import java.time.DayOfWeek
import java.time.LocalDate

/** The actions of the recurrence screen; every one defaults to nothing (the gallery shows it without a model). */
class RecurrenceActions(
    val onBack: () -> Unit = {},
    val onFrequency: (Frequency?) -> Unit = {},
    val onIntervalStep: (Int) -> Unit = {},
    val onWeekday: (DayOfWeek) -> Unit = {},
    val onMonthly: (MonthlyOption) -> Unit = {},
    val onEndKind: (EndKind) -> Unit = {},
    val onUntil: (LocalDate) -> Unit = {},
    val onCountStep: (Int) -> Unit = {},
)

/** What the recurrence screen needs besides the state: the date the options derive from and the offered monthly rows. */
class RecurrenceView(
    val state: RecurrenceState,
    val start: LocalDate,
    val monthlyOptions: List<MonthlyOption>,
    val selectedMonthly: MonthlyOption,
    val endKind: EndKind,
)

/**
 * The recurrence screen (WH-01 to WH-04, WH-07, DESIGN 5.10): an edit screen with the back arrow, "Wiederholung" and
 * "Fertig". "Wiederholen" with the choice chips Nie, Täglich, Wöchentlich, Monatlich, Jährlich; "Intervall" with the
 * stepper; for weekly rules seven weekday circles (40); for monthly rules radio rows by date, by the n-th weekday or by
 * the last one; for yearly rules a note; "Ende" with the radio rows Nie, Am [Datum], Nach [-] 10 [+] Terminen; the summary
 * last. A custom rule shows a notice and no chip is selected (WH-07).
 */
@Composable
fun RecurrenceScreen(
    view: RecurrenceView,
    texts: EventTexts,
    actions: RecurrenceActions,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(modifier.fillMaxSize().background(colors.bg)) {
        Column(Modifier.fillMaxSize().barSource().verticalScroll(rememberScrollState()).ncContentWidth()) {
            Spacer(Modifier.height(topInset + NcTheme.dimens.topBar))
            RecurrenceContent(view, texts, actions)
            Spacer(Modifier.height(bottomInset + 32.dp))
        }
        NcTopBar(
            title = stringResource(R.string.rec_title),
            modifier = Modifier.align(Alignment.TopCenter),
            titleAlign = TopBarTitleAlign.Start,
            navigation = NavAction(NcIcons.Back, stringResource(R.string.cd_back), actions.onBack),
            actions = { NcBarButton(stringResource(R.string.rec_done), actions.onBack) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecurrenceContent(view: RecurrenceView, texts: EventTexts, actions: RecurrenceActions) {
    val state = view.state
    val frequency = state.frequency

    if (state.isCustom) {
        NcNotice(stringResource(R.string.rec_custom_text), Modifier.padding(top = 8.dp))
    }
    NcFieldLabel(stringResource(R.string.rec_section_repeat))
    // One scrollable row, so "Jährlich" never wraps into a second line on its own.
    NcChipRow(Modifier.selectableGroup()) {
        listOf<Pair<Frequency?, Int>>(
            null to R.string.rec_never,
            Frequency.DAILY to R.string.rec_daily,
            Frequency.WEEKLY to R.string.rec_weekly,
            Frequency.MONTHLY to R.string.rec_monthly,
            Frequency.YEARLY to R.string.rec_yearly,
        ).forEach { (option, label) ->
            NcChoiceChip(
                text = stringResource(label),
                selected = frequency == option && !(option == null && state.isCustom),
                onClick = { actions.onFrequency(option) },
            )
        }
    }
    if (frequency == null) {
        SummaryBox(texts.recurrence.summary(state, view.start))
        return
    }

    NcSectionHeader(stringResource(R.string.rec_section_interval))
    NcGroup {
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = NcTheme.dimens.listRow).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(pluralStringResource(everyPlural(frequency), state.interval), style = NcTheme.type.body, color = NcTheme.colors.label)
            Stepper(
                value = state.interval,
                canDecrease = state.interval > RecurrenceModel.MIN_INTERVAL,
                canIncrease = state.interval < RecurrenceModel.MAX_INTERVAL,
                onStep = actions.onIntervalStep,
            )
            Text(
                pluralStringResource(unitPlural(frequency), state.interval),
                style = NcTheme.type.body,
                color = NcTheme.colors.label,
                modifier = Modifier.weight(1f),
            )
        }
    }

    when (frequency) {
        Frequency.WEEKLY -> WeekdayCircles(state.weekdays, texts, actions.onWeekday)
        Frequency.MONTHLY -> MonthlyRows(view, texts, actions.onMonthly)
        Frequency.YEARLY -> NcNotice(
            stringResource(R.string.rec_yearly_note, view.start.dayOfMonth, texts.dates.monthLong(view.start.monthValue)),
            Modifier.padding(top = 8.dp),
        )
        Frequency.DAILY -> Unit
    }

    NcSectionHeader(stringResource(R.string.rec_section_end))
    EndRows(view, texts, actions)
    SummaryBox(texts.recurrence.summary(state, view.start))
}

/** The word before the stepper: "Jeden" / "Jede" / "Jedes" for an interval of 1, else "Alle" (review decision). */
private fun everyPlural(frequency: Frequency): Int = when (frequency) {
    Frequency.DAILY -> R.plurals.rec_every_day
    Frequency.WEEKLY -> R.plurals.rec_every_week
    Frequency.MONTHLY -> R.plurals.rec_every_month
    Frequency.YEARLY -> R.plurals.rec_every_year
}

private fun unitPlural(frequency: Frequency): Int = when (frequency) {
    Frequency.DAILY -> R.plurals.rec_unit_day
    Frequency.WEEKLY -> R.plurals.rec_unit_week
    Frequency.MONTHLY -> R.plurals.rec_unit_month
    Frequency.YEARLY -> R.plurals.rec_unit_year
}

/**
 * The seven weekday circles of a weekly rule (WH-02): up to 40 dp, selected `accent-fill`; Monday first. The seven cells share
 * the width, so the row fits 320 dp (the circles shrink a little); every cell is 48 high.
 */
@Composable
private fun WeekdayCircles(selected: Set<DayOfWeek>, texts: EventTexts, onToggle: (DayOfWeek) -> Unit) {
    val colors = NcTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
        DayOfWeek.entries.forEach { day ->
            val on = day in selected
            val name = texts.dates.weekdayLong(day)
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    // A round ripple on the circle instead of a rectangle over the whole 48 dp cell.
                    .toggleable(
                        value = on,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(bounded = false, radius = 20.dp),
                        role = Role.Checkbox,
                        onValueChange = { onToggle(day) },
                    )
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .padding(horizontal = 2.dp)
                        .widthIn(max = 40.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(NcShapes.circle)
                        .background(if (on) colors.accentFill else colors.fill2)
                        .ncFocusRing(NcShapes.circle),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        texts.dates.weekdayCircle(day),
                        style = NcTheme.type.button,
                        color = if (on) colors.onAccent else colors.label,
                    )
                }
            }
        }
    }
}

/** The radio rows of a monthly rule (WH-03): by date, by the n-th weekday (up to the 4th), by the last weekday. */
@Composable
private fun MonthlyRows(view: RecurrenceView, texts: EventTexts, onSelect: (MonthlyOption) -> Unit) {
    NcGroup(Modifier.padding(top = 8.dp)) {
        view.monthlyOptions.forEachIndexed { index, option ->
            if (index > 0) NcRowDivider(startInset = 16.dp)
            val weekday = texts.dates.weekdayLong(view.start.dayOfWeek)
            val title = when (option) {
                MonthlyOption.DATE -> stringResource(R.string.rec_monthly_date, view.start.dayOfMonth)
                MonthlyOption.NTH -> {
                    // The rule's own n-th (a 5th weekday stays "fünften"), else the n-th of the start date.
                    val nth = RecurrenceModel.nthOf(view.state.monthly)?.takeIf { it != RecurrenceModel.LAST } ?: RecurrenceModel.nthOfMonth(view.start)
                    stringResource(R.string.rec_monthly_nth, texts.recurrence.ordinal(nth), weekday)
                }
                MonthlyOption.LAST -> stringResource(R.string.rec_monthly_nth, texts.recurrence.ordinal(RecurrenceModel.LAST), weekday)
            }
            RadioOptionRow(selected = view.selectedMonthly == option, title = title, onSelect = { onSelect(option) })
        }
    }
}

/**
 * The end of the rule (WH-04): "Nie", "Am [Datum]", "Nach [-] 10 [+] Terminen". Like the dummy the date and the count
 * are always shown: while their row is not chosen they show the value the row would start with (the default end
 * date, 10 events); touching the pill or the stepper chooses the row first.
 */
@Composable
private fun EndRows(view: RecurrenceView, texts: EventTexts, actions: RecurrenceActions) {
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    val end = view.state.end
    val untilDate = (end as? RecurrenceEnd.Until)?.date ?: RecurrenceModel.defaultUntil(view.start, view.state.frequency)
    val count = (end as? RecurrenceEnd.Count)?.n ?: RecurrenceModel.DEFAULT_COUNT
    NcGroup {
        RadioOptionRow(view.endKind == EndKind.NEVER, stringResource(R.string.rec_end_never), { actions.onEndKind(EndKind.NEVER) })
        NcRowDivider(startInset = 16.dp)
        RadioOptionRow(view.endKind == EndKind.UNTIL, stringResource(R.string.rec_end_on), { actions.onEndKind(EndKind.UNTIL) }) {
            NcPill(texts.dates.numericDate(untilDate), {
                if (end !is RecurrenceEnd.Until) actions.onEndKind(EndKind.UNTIL)
                pickingDate = true
            })
        }
        NcRowDivider(startInset = 16.dp)
        RadioOptionRow(view.endKind == EndKind.COUNT, stringResource(R.string.rec_end_after), { actions.onEndKind(EndKind.COUNT) }) {
            Stepper(
                value = count,
                canDecrease = count > RecurrenceModel.MIN_COUNT,
                canIncrease = count < RecurrenceModel.MAX_COUNT,
                onStep = { step ->
                    if (end is RecurrenceEnd.Count) actions.onCountStep(step) else actions.onEndKind(EndKind.COUNT)
                },
            )
            Text(pluralStringResource(R.plurals.rec_end_count_unit, count), style = NcTheme.type.body, color = NcTheme.colors.label)
        }
    }
    if (pickingDate && end is RecurrenceEnd.Until) {
        NcDatePickerDialog(end.date, { pickingDate = false }, actions.onUntil, minimum = view.start)
    }
}

/**
 * A radio row of this screen (dummy `ropt`): the radio and the [title] are one `selectable` (the radio button for screen
 * readers), the [controls] to the right (a date pill, a stepper) are separate targets.
 */
@Composable
private fun RadioOptionRow(
    selected: Boolean,
    title: String,
    onSelect: () -> Unit,
    controls: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = NcTheme.dimens.listRow).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .defaultMinSize(minHeight = NcTheme.dimens.touchTarget)
                .clip(NcShapes.chip)
                .ncFocusRing(NcShapes.chip)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NcRadio(selected)
            Text(title, style = NcTheme.type.body, color = NcTheme.colors.label)
        }
        controls()
    }
}

/** The stepper "- 2 +" of the interval and the count: a `fill-2` capsule with two 48 wide buttons and the value (DESIGN 5.10). */
@Composable
private fun Stepper(value: Int, canDecrease: Boolean, canIncrease: Boolean, onStep: (Int) -> Unit) {
    val colors = NcTheme.colors
    val less = stringResource(R.string.rec_stepper_less)
    val more = stringResource(R.string.rec_stepper_more)
    Row(
        Modifier.clip(NcShapes.capsule).background(colors.fill2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton(NcIcons.Remove, less, canDecrease) { onStep(-1) }
        Text(
            stringResource(R.string.rec_stepper_value, value),
            style = NcTheme.type.bodyStrong,
            color = colors.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.defaultMinSize(minWidth = 28.dp).semantics { contentDescription = value.toString() },
        )
        StepButton(NcIcons.Add, more, canIncrease) { onStep(1) }
    }
}

/**
 * A stepper button: a press steps once, holding it repeats after 400 ms every 100 ms (the count goes to 999). Screen readers get the
 * click action through the semantics.
 */
@Composable
private fun StepButton(@DrawableRes icon: Int, description: String, enabled: Boolean, onStep: () -> Unit) {
    val current by rememberUpdatedState(onStep)
    // The gesture below is hand made, so it reports the press to the interaction source itself for the ripple.
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(width = 48.dp, height = 48.dp)
            .clip(NcShapes.circle)
            .indication(interaction, ripple(bounded = false, radius = 20.dp))
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                coroutineScope {
                    val scope = this
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val press = PressInteraction.Press(down.position)
                        interaction.tryEmit(press)
                        var released = false
                        try {
                            current()
                            val repeating = scope.launch {
                                delay(REPEAT_DELAY_MILLIS)
                                while (true) {
                                    current()
                                    delay(REPEAT_INTERVAL_MILLIS)
                                }
                            }
                            try {
                                released = waitForUpOrCancellation() != null
                            } finally {
                                repeating.cancel()
                            }
                        } finally {
                            interaction.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                        }
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = description
                if (enabled) {
                    onClick(label = description) {
                        current()
                        true
                    }
                } else {
                    disabled()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        NcIcon(icon, contentDescription = null, tint = if (enabled) NcTheme.colors.label else NcTheme.colors.label3, size = 20.dp)
    }
}

private const val REPEAT_DELAY_MILLIS = 400L
private const val REPEAT_INTERVAL_MILLIS = 100L

/** The summary of the rule (DESIGN 5.10): a group with the sentence. */
@Composable
private fun SummaryBox(text: String) {
    NcGroup(Modifier.padding(top = 16.dp)) {
        Text(text, style = NcTheme.type.body, color = NcTheme.colors.label, modifier = Modifier.fillMaxWidth().padding(16.dp))
    }
}
