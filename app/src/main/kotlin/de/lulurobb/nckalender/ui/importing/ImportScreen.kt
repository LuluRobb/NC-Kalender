package de.lulurobb.nckalender.ui.importing

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.model.CalendarId
import de.lulurobb.nckalender.model.EventTime
import de.lulurobb.nckalender.model.importing.ImportProblem
import de.lulurobb.nckalender.state.AppRoute
import de.lulurobb.nckalender.ui.components.NavAction
import de.lulurobb.nckalender.ui.components.NcButton
import de.lulurobb.nckalender.ui.components.NcCalendarChip
import de.lulurobb.nckalender.ui.components.NcChipRow
import de.lulurobb.nckalender.ui.components.NcGroup
import de.lulurobb.nckalender.ui.components.NcNotice
import de.lulurobb.nckalender.ui.components.NcSpinner
import de.lulurobb.nckalender.ui.components.NcTopBar
import de.lulurobb.nckalender.ui.components.TopBarTitleAlign
import de.lulurobb.nckalender.ui.components.barSource
import de.lulurobb.nckalender.ui.form.DateTexts
import de.lulurobb.nckalender.ui.form.TextSource
import de.lulurobb.nckalender.ui.form.rememberTextSource
import de.lulurobb.nckalender.ui.icons.NcIcons
import de.lulurobb.nckalender.ui.theme.NcTheme
import java.time.LocalDate
import java.time.ZoneId

/** The text of a problem of the file (IM-01, IM-02); every [ImportProblem] has one (the `when` is exhaustive). */
@StringRes
fun importProblemText(problem: ImportProblem): Int = when (problem) {
    ImportProblem.NO_EVENTS -> R.string.import_problem_no_events
    ImportProblem.UNREADABLE -> R.string.import_problem_unreadable
    ImportProblem.TOO_LARGE -> R.string.import_problem_too_large
    ImportProblem.SESSION_GONE -> R.string.import_problem_session_gone
}

/** The date and time line of one event: "Mi., 9. Dez., 09:00 - 10:00" and the variants for several days and for all-day events. */
class ImportTexts(private val source: TextSource, private val dates: DateTexts, private val zone: () -> ZoneId) {

    fun whenText(time: EventTime, today: LocalDate): String = when (time) {
        is EventTime.AllDay ->
            if (time.endInclusive.isAfter(time.start)) {
                source.string(R.string.import_when_all_day_span, dates.pillDate(time.start, today), dates.pillDate(time.endInclusive, today))
            } else {
                source.string(R.string.import_when_all_day, dates.pillDate(time.start, today))
            }
        is EventTime.Timed -> {
            val start = time.start.atZone(zone())
            val end = time.end.atZone(zone())
            if (start.toLocalDate() == end.toLocalDate()) {
                source.string(R.string.import_when_same_day, dates.pillDate(start.toLocalDate(), today), dates.clock(start.toLocalTime()), dates.clock(end.toLocalTime()))
            } else {
                source.string(
                    R.string.import_when_span,
                    dates.pillDate(start.toLocalDate(), today),
                    dates.clock(start.toLocalTime()),
                    dates.pillDate(end.toLocalDate(), today),
                    dates.clock(end.toLocalTime()),
                )
            }
        }
    }
}

/** The actions of the import screen; every one defaults to nothing (the gallery shows the screen without a model). */
class ImportActions(
    val onClose: () -> Unit = {},
    val onImport: () -> Unit = {},
    val onCalendar: (CalendarId) -> Unit = {},
)

/**
 * The import screen "Termine importieren" (IM-02, DESIGN 5.12): a full screen dialog without navigation bar, close cross, the title in the
 * bar and the filled button "Importieren" on the right. Below: the file line, the counts, one group per event (title, time, place, the
 * tag "Schon vorhanden"), hints for skipped older versions and tasks, and the calendar chips. A problem of the file replaces all of it
 * by a notice. Stateless.
 */
@Composable
fun ImportScreen(
    state: ImportUiState,
    texts: ImportTexts,
    today: LocalDate,
    actions: ImportActions,
    modifier: Modifier = Modifier,
) {
    val colors = NcTheme.colors
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(modifier.fillMaxSize().background(colors.bg)) {
        Column(Modifier.fillMaxSize().barSource().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(topInset + NcTheme.dimens.topBar))
            when {
                state.loading -> Loading()
                state.problem != null -> NcNotice(
                    stringResource(importProblemText(state.problem)),
                    Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    warning = true,
                )
                else -> Content(state, texts, today, actions)
            }
            Spacer(Modifier.height(bottomInset + 32.dp))
        }
        NcTopBar(
            title = stringResource(R.string.import_title),
            modifier = Modifier.align(Alignment.TopCenter),
            titleAlign = TopBarTitleAlign.Start,
            navigation = NavAction(NcIcons.Close, stringResource(R.string.cd_close), actions.onClose),
            actions = {
                NcButton(
                    text = stringResource(R.string.import_action),
                    onClick = actions.onImport,
                    enabled = state.canImport,
                    horizontalPadding = 20.dp,
                )
            },
        )
    }
}

@Composable
private fun Loading() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NcSpinner()
        Text(stringResource(R.string.import_loading), style = NcTheme.type.body, color = NcTheme.colors.label2)
    }
}

@Composable
private fun Content(state: ImportUiState, texts: ImportTexts, today: LocalDate, actions: ImportActions) {
    val colors = NcTheme.colors
    val file = state.fileName?.let { stringResource(R.string.import_file, it) } ?: stringResource(R.string.import_file_unnamed)
    Text(
        file,
        style = NcTheme.type.bodySmall,
        color = colors.label2,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp),
    )
    Text(
        summaryText(state),
        style = NcTheme.type.bodySmall,
        color = colors.label2,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
    )
    state.items.forEach { item ->
        NcGroup(Modifier.padding(top = 8.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title.ifBlank { stringResource(R.string.import_untitled) }, style = NcTheme.type.bodyStrong, color = colors.label)
                Text(texts.whenText(item.time, today), style = NcTheme.type.bodySmall, color = colors.label)
                if (!item.location.isNullOrBlank()) Text(item.location, style = NcTheme.type.bodySmall, color = colors.label2)
                if (item.existing) {
                    val tag = item.existingCalendar?.let { stringResource(R.string.import_tag_existing_in, it) }
                        ?: stringResource(R.string.import_tag_existing)
                    Text(tag, style = NcTheme.type.bodySmall, color = colors.accentInk, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
    if (state.olderSkipped > 0) {
        NcNotice(pluralStringResource(R.plurals.import_count_older, state.olderSkipped, state.olderSkipped), warning = true)
    }
    if (state.skippedTasks > 0) {
        NcNotice(pluralStringResource(R.plurals.import_count_tasks, state.skippedTasks, state.skippedTasks))
    }
    Text(
        stringResource(R.string.import_calendar),
        style = NcTheme.type.bodySmallMedium,
        color = colors.label2,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
    )
    if (!state.hasCalendars) {
        NcNotice(stringResource(R.string.import_no_calendar), warning = true)
    } else {
        NcChipRow {
            state.calendars.forEach { calendar ->
                NcCalendarChip(
                    text = calendar.name,
                    calendarColor = Color(calendar.color),
                    selected = calendar.id == state.calendarId,
                    onClick = { actions.onCalendar(calendar.id) },
                    enabled = !state.committing,
                )
            }
        }
    }
    val notice = when (state.notice) {
        ImportNotice.NOTHING_IMPORTED -> R.string.import_notice_nothing
        ImportNotice.FAILED -> R.string.import_notice_failed
        null -> null
    }
    if (notice != null) {
        NcNotice(stringResource(notice), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, warning = true)
    }
}

/** "2 Termine in der Datei: 1 neu, 1 wird aktualisiert" as one line below the file name. */
@Composable
private fun summaryText(state: ImportUiState): String {
    val parts = buildList {
        add(pluralStringResource(R.plurals.import_events_in_file, state.items.size, state.items.size))
        if (state.newCount > 0) add(pluralStringResource(R.plurals.import_count_new, state.newCount, state.newCount))
        if (state.updatedCount > 0) add(pluralStringResource(R.plurals.import_count_updated, state.updatedCount, state.updatedCount))
    }
    return parts.joinToString(", ")
}

/**
 * Collects the [ImportModel] and draws the [ImportScreen] (9.1: Route between Model and Screen). A finished import closes the screen
 * through [screens] (only while this screen is still the top one); the close cross and back leave without importing (the session is
 * dropped when the screen leaves the stack), but both do nothing while the import runs.
 */
@Composable
fun ImportRoute(
    route: AppRoute.Import,
    screens: ImportScreens,
    modifier: Modifier = Modifier,
    today: () -> LocalDate = { LocalDate.now() },
    zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val model = remember(route.source, screens) { screens.modelFor(route.source) }
    val state by model.state.collectAsState()
    val currentScreens by rememberUpdatedState(screens)
    val source = rememberTextSource()
    val texts = remember(source, zone) { ImportTexts(source, DateTexts(source), zone) }
    LaunchedEffect(model) {
        model.effects.collect { effect ->
            when (effect) {
                ImportEffect.Done -> currentScreens.closeIfOnTop(route.source)
            }
        }
    }
    val currentState by rememberUpdatedState(state)
    // Registered after the one of the app root, so it wins: no back while the import writes.
    BackHandler(enabled = state.committing) {}
    val actions = remember(model) {
        ImportActions(
            onClose = { if (!currentState.committing) currentScreens.close() },
            onImport = model::commit,
            onCalendar = model::selectCalendar,
        )
    }
    ImportScreen(state, texts, today(), actions, modifier)
}
