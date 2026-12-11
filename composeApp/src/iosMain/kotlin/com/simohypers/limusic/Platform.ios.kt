package com.simohypers.limusic

import platform.UIKit.UIDevice

actual fun getPlatform(): Platform = Platform.iOS

actual fun deviceSummary(): String {
    val device = UIDevice.currentDevice
    // `name` is the user's own device name (Settings → General → About), which is what the App log
    // export should show; `model` is only "iPhone" on every phone.
    val name = device.name.takeIf { it.isNotBlank() } ?: device.model
    return "$name (${device.model}), iOS ${device.systemVersion}"
}
