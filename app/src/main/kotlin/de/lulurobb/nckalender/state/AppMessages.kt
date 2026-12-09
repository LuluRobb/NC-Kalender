package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The one snackbar slot of an activity (9.1). The host shows [message] and calls [dismiss] when it timed out;
 * state holders [post] into it. A new message replaces the current one.
 */
class AppMessages {

    private val mutableMessage = MutableStateFlow<UiMessage?>(null)

    val message: StateFlow<UiMessage?> = mutableMessage.asStateFlow()

    fun post(message: UiMessage) {
        mutableMessage.value = message
    }

    /** Removes the current message unconditionally (a tap on its action, a screen change). */
    fun dismiss() {
        mutableMessage.value = null
    }

    /**
     * Removes [shown] when it is still the current message. A timeout that fires after a newer message replaced
     * [shown] must not remove the newer one.
     */
    fun dismiss(shown: UiMessage) {
        mutableMessage.compareAndSet(shown, null)
    }
}
