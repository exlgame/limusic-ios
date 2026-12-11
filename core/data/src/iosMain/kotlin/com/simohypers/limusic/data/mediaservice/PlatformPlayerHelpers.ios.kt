package com.simohypers.limusic.data.mediaservice

import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationStateActive

actual fun isAppInForeground(): Boolean =
    UIApplication.sharedApplication.applicationState == UIApplicationStateActive

/** iOS has no system equalizer session to hand the audio to; the built-in one is the only one. */
actual fun openEqualizerSession(audioSessionId: Int) = Unit

actual fun closeEqualizerSession(audioSessionId: Int) = Unit
