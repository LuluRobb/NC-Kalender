package de.lulurobb.nckalender

import android.app.Application

/**
 * Application class. The app wires everything by hand, there is no DI library. Empty for now: the
 * platform facade (NcPlatform in :platform) is created here again when :app depends on :platform
 * again (wiring package AP-21).
 */
class NcApplication : Application()
