package de.lulurobb.nckalender.ui.setup

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

/**
 * The two jobs of the setup screens that need the activity (7.2 steps 5 and 6):
 * - Lifecycle: `ON_START` tells the platform that the app is visible (polling goes on, also at once after the return
 *   from the browser), `ON_STOP` that it is not (polling stops). The calls are repeatable, so two screens that exist for
 *   a moment during a transition do no harm.
 * - Browser: a login address that waits in the model is taken and opened once, as soon as the app is visible. The
 *   result goes back to the model (no browser: a hint on the waiting screen).
 */
@Composable
internal fun SetupSideEffects(model: SetupModel, pendingBrowserUrl: String?) {
    val owner = rememberLifecycleOwner()
    DisposableEffect(owner, model) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> model.onForeground()
                Lifecycle.Event.ON_STOP -> model.onBackground()
                else -> Unit
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    val browser by rememberUpdatedState(rememberLoginBrowser())
    val started = rememberStarted(owner)
    LaunchedEffect(pendingBrowserUrl, started) {
        if (pendingBrowserUrl != null && started) {
            model.takeBrowserUrl()?.let { url -> model.onBrowserResult(browser.open(url)) }
        }
    }
}

/** The lifecycle owner of the activity that hosts the composition; null outside an activity (a preview). */
@Composable
internal fun rememberLifecycleOwner(): LifecycleOwner? {
    val context = LocalContext.current
    return remember(context) { context.findLifecycleOwner() }
}

/** True while [owner] is at least started; true without an owner. */
@Composable
internal fun rememberStarted(owner: LifecycleOwner?): Boolean {
    var started by remember(owner) { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ -> started = owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    return started
}

private tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}
