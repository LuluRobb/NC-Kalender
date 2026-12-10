package de.lulurobb.nckalender.state

import de.lulurobb.nckalender.ui.common.UiMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One posted message with a sequence number. Two posts of equal messages are two different slots, so the host
 * restarts its timer and an action can be claimed exactly once ([AppMessages.consume]).
 */
data class MessageSlot(val sequence: Long, val message: UiMessage)

/**
 * The one snackbar slot of an activity (9.1). The host shows [slot] and calls [dismiss] when it timed out; state
 * holders [post] into it. A new message replaces the current one, also an equal one (it restarts the timer).
 * [message] is the same as `slot.message` for readers that do not need the sequence.
 */
class AppMessages {

    private val mutableSlot = MutableStateFlow<MessageSlot?>(null)
    private val mutableMessage = MutableStateFlow<UiMessage?>(null)
    private var sequence = 0L

    /** The current message with its sequence number, null = nothing is shown. */
    val slot: StateFlow<MessageSlot?> = mutableSlot.asStateFlow()

    /** The current message. An equal message posted again does not emit here, use [slot] to react to every post. */
    val message: StateFlow<UiMessage?> = mutableMessage.asStateFlow()

    fun post(message: UiMessage) {
        synchronized(this) {
            sequence++
            mutableSlot.value = MessageSlot(sequence, message)
            mutableMessage.value = message
        }
    }

    /** Removes the current message unconditionally (a screen change). */
    fun dismiss() {
        synchronized(this) {
            mutableSlot.value = null
            mutableMessage.value = null
        }
    }

    /**
     * Removes [shown] when it is still the current slot. A timeout that fires after a newer message replaced
     * [shown] must not remove the newer one.
     */
    fun dismiss(shown: MessageSlot) {
        consume(shown)
    }

    /**
     * Removes the current slot when its message equals [shown] (for callers that only know the message).
     */
    fun dismiss(shown: UiMessage) {
        synchronized(this) {
            val current = mutableSlot.value
            if (current != null && current.message == shown) consume(current)
        }
    }

    /**
     * Claims [slot]: true when it was still the current slot, which is removed atomically; false when it already
     * left (timeout, a newer message, an earlier tap). A message action runs only after a successful claim, so a
     * double tap or a tap on a snackbar that is leaving acts once.
     */
    fun consume(slot: MessageSlot): Boolean = synchronized(this) {
        if (mutableSlot.value == slot) {
            mutableSlot.value = null
            mutableMessage.value = null
            true
        } else {
            false
        }
    }
}
