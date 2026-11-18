package com.metavitae.rumble

import android.app.Activity
import com.google.ar.core.ArCoreApk

/** Is Google AR on this phone and ready? (it may answer "still checking" at first) */
object ArRingStatus {
    fun status(a: Activity): ArCoreApk.Availability = runCatching { ArCoreApk.getInstance().checkAvailability(a) }.getOrDefault(ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE)
}
