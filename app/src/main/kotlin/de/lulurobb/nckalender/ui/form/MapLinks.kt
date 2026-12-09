package de.lulurobb.nckalender.ui.form

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLEncoder

/**
 * The map button of the detail view and the form (TE-03): it opens the maps app with the location as a search through a
 * `geo:0,0?q=<location>` address. Which app opens is Android's choice. The map never opens by itself, only on a tap.
 */
object MapLinks {

    /** The `geo:` address for [location]: `geo:0,0?q=` and the text, percent-encoded (spaces as %20). */
    fun geoUri(location: String): String = "geo:0,0?q=" + URLEncoder.encode(location.trim(), Charsets.UTF_8).replace("+", "%20")

    /** Opens the maps app for [location]. False when no app takes the address (the screen then says so). */
    fun open(context: Context, location: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(geoUri(location)))
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
