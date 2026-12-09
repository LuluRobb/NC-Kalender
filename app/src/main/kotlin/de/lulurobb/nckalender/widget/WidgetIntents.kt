package de.lulurobb.nckalender.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import de.lulurobb.nckalender.MainActivity

/** Builds the intents of the widget taps (WI-04) for `MainActivity`; the contract is [WidgetTarget]. */
internal object WidgetIntents {

    /**
     * The intent of [target]. The data address only makes every target a different `PendingIntent` (extras do not count
     * when intents are compared); `MainActivity` reads action and extras only.
     */
    fun of(context: Context, target: WidgetTarget): Intent {
        val intent = Intent(target.action)
            .setComponent(ComponentName(context, MainActivity::class.java))
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .setData(Uri.parse("nckalender-widget:" + address(target)))
        target.extras.forEach { (key, value) ->
            when (value) {
                is Long -> intent.putExtra(key, value)
                is String -> intent.putExtra(key, value)
            }
        }
        return intent
    }

    /** Just opens the app (the hint "In NC Kalender anmelden"). */
    fun openApp(context: Context): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(context, MainActivity::class.java))
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private fun address(target: WidgetTarget): String = when (target) {
        is WidgetTarget.Occurrence -> "occurrence/${target.ref.objectId.value}/${Uri.encode(target.ref.recurrenceKey)}"
        is WidgetTarget.Day -> "day/${target.date}"
        is WidgetTarget.Month -> "month/${target.date}"
    }
}
