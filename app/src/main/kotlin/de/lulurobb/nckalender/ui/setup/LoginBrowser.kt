package de.lulurobb.nckalender.ui.setup

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Opens the login page of Login Flow v2 (KO-02, 7.2 step 5). `:app` does not know the Custom Tab launcher of
 * `:platform`; the wiring provides it through [LocalLoginBrowser], and [IntentLoginBrowser] (a plain `ACTION_VIEW`, the
 * fallback of 7.2) is used until then.
 */
fun interface LoginBrowser {
    /** Opens [url]; false when nothing could show it (no browser) or the address is not an https address (SE-01). */
    fun open(url: String): Boolean
}

/** The browser of the setup screens; the wiring package provides the Custom Tab launcher here. */
val LocalLoginBrowser = compositionLocalOf<LoginBrowser?> { null }

/** The browser to use: the provided one, else [IntentLoginBrowser]. */
@Composable
fun rememberLoginBrowser(): LoginBrowser {
    val provided = LocalLoginBrowser.current
    val context = LocalContext.current
    return provided ?: remember(context) { IntentLoginBrowser(context) }
}

/** True for an https address, the only kind that is ever opened (SE-01). */
fun isOpenableLoginUrl(url: String): Boolean = url.startsWith("https://", ignoreCase = true) && url.length > "https://".length

/** Opens the login page with a plain `ACTION_VIEW` in the default browser. */
class IntentLoginBrowser(private val context: Context) : LoginBrowser {
    override fun open(url: String): Boolean {
        if (!isOpenableLoginUrl(url)) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
