package de.lulurobb.nckalender.core.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Port for the network state of the device (SY-05, SY-09). `:platform` implements it with the connectivity manager. */
interface ConnectivityMonitor {
    /** True while the device has a usable network. */
    val online: StateFlow<Boolean>
}

/** Always online. For tests and the UI-only phase only; the final wiring must not use it. */
object NoOpConnectivityMonitor : ConnectivityMonitor {
    override val online: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()
}
