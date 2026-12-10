package de.lulurobb.nckalender.ui.detail

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import de.lulurobb.nckalender.R
import de.lulurobb.nckalender.ui.form.DateTexts
import de.lulurobb.nckalender.ui.form.MapLinks
import de.lulurobb.nckalender.ui.form.RecurrenceTexts
import de.lulurobb.nckalender.ui.form.ReminderTexts
import de.lulurobb.nckalender.ui.form.rememberTextSource
import java.time.ZoneId

/** The texts of the detail screen for the current configuration; [zone] is the device zone (fixed times in the gallery). */
@Composable
fun rememberDetailScreenTexts(zone: () -> ZoneId = { ZoneId.systemDefault() }): DetailScreenTexts {
    val source = rememberTextSource()
    return remember(source, zone) {
        val dates = DateTexts(source)
        DetailScreenTexts(DetailTexts(source, dates), ReminderTexts(source, dates, zone), RecurrenceTexts(source, dates))
    }
}

/**
 * Collects the [DetailModel] and draws the [DetailScreen] (9.1: Route between Model and Screen). The effects of the
 * model become overlays and navigation of the app through [host]: the scope question and the delete confirmation
 * are dialogs of the app controller, so back closes them first (AN-18); the map button opens the maps app only on a tap
 * (TE-03).
 */
@Composable
fun DetailRoute(
    model: DetailModel,
    host: EventHost,
    modifier: Modifier = Modifier,
    zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    val state by model.state.collectAsState()
    val texts = rememberDetailScreenTexts(zone)
    val currentHost by rememberUpdatedState(host)
    val context = LocalContext.current
    val shareTitle = stringResource(R.string.share_title)
    val source = rememberTextSource()
    val currentTexts by rememberUpdatedState(texts)

    LaunchedEffect(model) {
        model.effects.collect { effect ->
            when (effect) {
                is DetailEffect.AskScope ->
                    currentHost.showDialog(seriesScopeDialog(effect.purpose, effect.allowed) { model.onScopeChosen(effect.purpose, it) })
                is DetailEffect.ConfirmDelete ->
                    currentHost.showDialog(deleteEventDialog(effect.title) { model.delete(effect.scope) })
                is DetailEffect.OpenForm -> currentHost.openForm(effect.ref, effect.scope)
                is DetailEffect.OpenDuplicate -> currentHost.openDuplicate(effect.fields)
                is DetailEffect.ShareFile -> {
                    val written = EventShare.shareFile(context, effect.title, effect.ics, shareTitle)
                    if (!written) Toast.makeText(context, R.string.share_failed, Toast.LENGTH_SHORT).show()
                }
                DetailEffect.ShareText -> {
                    val view = model.state.value.view
                    if (view != null) {
                        val text = ShareText.build(view, currentTexts.detail, source)
                        if (!EventShare.shareText(context, view.title, text, shareTitle)) Toast.makeText(context, R.string.share_failed, Toast.LENGTH_SHORT).show()
                    }
                }
                DetailEffect.Close -> currentHost.back()
            }
        }
    }

    DetailScreen(
        state = state,
        texts = texts,
        onBack = { currentHost.back() },
        onEdit = model::onEdit,
        onDelete = model::onDelete,
        onOpenMap = { location ->
            if (!MapLinks.open(context, location)) Toast.makeText(context, R.string.detail_map_missing, Toast.LENGTH_SHORT).show()
        },
        onResolveConflict = { currentHost.resolveConflict(model.ref) },
        onDuplicate = model::onDuplicate,
        onAnswer = model::answer,
        onShare = {
            currentHost.showSheet(
                shareSheet(
                    title = shareTitle,
                    onFile = {
                        currentHost.closeSheet()
                        model.shareAsFile()
                    },
                    onText = {
                        currentHost.closeSheet()
                        model.shareAsText()
                    },
                ),
            )
        },
        onOpenSyncDetails = { currentHost.openSyncDetails() },
        modifier = modifier,
    )
}
