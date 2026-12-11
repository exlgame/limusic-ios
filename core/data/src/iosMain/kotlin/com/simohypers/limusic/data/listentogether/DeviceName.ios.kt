package com.simohypers.limusic.data.listentogether

import platform.Foundation.NSProcessInfo
import platform.UIKit.UIDevice

/** The name the user gave the device in Settings → General → About, else the model. */
actual fun deviceName(): String =
    UIDevice.currentDevice.name.trim().takeIf { it.isNotEmpty() }
        ?: UIDevice.currentDevice.model

/**
 * Milliseconds since boot, without deep sleep.
 *
 * Listen Together only needs the same monotonic clock on every device in a room. iOS does not
 * expose a deep-sleep-inclusive uptime through a stable Kotlin API, and wall-clock time would
 * jump when the user changes it, so the process uptime is the least surprising choice.
 */
actual fun elapsedRealtime(): Long = (NSProcessInfo.processInfo.systemUptime * 1000.0).toLong()
