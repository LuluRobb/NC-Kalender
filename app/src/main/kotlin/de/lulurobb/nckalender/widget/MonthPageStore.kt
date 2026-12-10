package de.lulurobb.nckalender.widget

import android.content.Context
import de.lulurobb.nckalender.core.time.today
import de.lulurobb.nckalender.platform.NcPlatform

/**
 * The month shown by each month widget instance (WI-01 paging): the offset in months and the day it was set, per app widget
 * id, in a small preferences file. Valid only on the day it was set ([MonthPaging.offset]), so midnight resets it.
 */
internal object MonthPageStore {
    private const val FILE = "widget_month_page"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The offset to show for [appWidgetId] today. */
    fun offset(context: Context, appWidgetId: Int): Int {
        val p = prefs(context)
        return MonthPaging.offset(p.getInt("offset_$appWidgetId", 0), p.getLong("base_$appWidgetId", -1L), NcPlatform.get(context).time.today())
    }

    /** Applies [delta] (see [MonthPaging.next]) to the offset of [appWidgetId] and returns the new one. */
    fun page(context: Context, appWidgetId: Int, delta: Int): Int {
        val next = MonthPaging.next(offset(context, appWidgetId), delta)
        prefs(context).edit()
            .putInt("offset_$appWidgetId", next)
            .putLong("base_$appWidgetId", NcPlatform.get(context).time.today().toEpochDay())
            .apply()
        return next
    }

    fun forget(context: Context, appWidgetIds: IntArray) {
        val edit = prefs(context).edit()
        appWidgetIds.forEach { edit.remove("offset_$it").remove("base_$it") }
        edit.apply()
    }
}
