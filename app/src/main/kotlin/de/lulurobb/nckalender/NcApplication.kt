package de.lulurobb.nckalender

import android.app.Application
import de.lulurobb.nckalender.platform.NcPlatform

/** Creates the platform facade once per process. The app wires everything by hand, there is no DI library. */
class NcApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        NcPlatform.init(this)
    }
}
