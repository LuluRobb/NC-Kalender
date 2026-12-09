package de.lulurobb.nckalender.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The widget receivers (WI-01, WI-02), in the manifest with the provider info of each size. Besides the update of the
 * launcher they redraw the widget after midnight (`DATE_CHANGED`), a clock change (`TIME_SET`) and a zone change
 * (`TIMEZONE_CHANGED`) (WI-03): protected system broadcasts, delivered to a receiver of the manifest.
 */
abstract class NcWidgetReceiver : GlanceAppWidgetReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in CLOCK_ACTIONS) {
            // The widget update reads the database: not on the main thread. goAsync keeps the process for it.
            val pending: BroadcastReceiver.PendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                try {
                    glanceAppWidget.updateAll(context.applicationContext)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The next refresh draws it again.
                } finally {
                    pending.finish()
                }
            }
        } else {
            super.onReceive(context, intent)
        }
    }

    internal companion object {
        val CLOCK_ACTIONS: Set<String> = setOf(Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)
    }
}

class MonthWidgetReceiver : NcWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MonthWidget()
}

class WeekWidgetReceiver : NcWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeekWidget()
}
