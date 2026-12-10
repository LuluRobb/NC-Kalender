package de.lulurobb.nckalender.platform.system

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import java.net.URI
import java.net.URISyntaxException

/**
 * Opens the Nextcloud login page of Login Flow v2 in a Custom Tab (KO-02, 7.2 step 5), with the plain browser as
 * fallback when no Custom Tabs provider is installed. Only `https` addresses without user info are opened (SE-01).
 * The URL is passed on and never logged or stored here.
 */
class CustomTabsLauncher {

    /** How the page was opened. */
    enum class Outcome { CUSTOM_TAB, BROWSER, NOT_OPENED }

    /**
     * Opens [url]. A non-activity [context] gets `FLAG_ACTIVITY_NEW_TASK`. Returns [Outcome.NOT_OPENED] for an address
     * that is not allowed or when no app can show it.
     */
    fun open(context: Context, url: String): Outcome {
        if (!isOpenable(url)) return Outcome.NOT_OPENED
        val uri = Uri.parse(url)
        val newTask = context !is Activity
        try {
            val tab = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
                .build()
            if (newTask) tab.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            tab.launchUrl(context, uri)
            return Outcome.CUSTOM_TAB
        } catch (_: ActivityNotFoundException) {
            // No Custom Tabs provider and no browser that handles the tab intent: try the plain view intent.
        }
        val view = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        if (newTask) view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(view)
            Outcome.BROWSER
        } catch (_: ActivityNotFoundException) {
            Outcome.NOT_OPENED
        }
    }

    companion object {
        private const val MAX_PORT = 65535

        /** True for an `https` address with a host, a valid port (if any) and without user info (SE-01). */
        fun isOpenable(url: String): Boolean = try {
            val uri = URI(url)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null &&
                uri.port in -1..MAX_PORT
        } catch (_: URISyntaxException) {
            false
        }
    }
}
