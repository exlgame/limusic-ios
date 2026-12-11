package com.simohypers.limusic.expect.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import platform.UIKit.UIScreen

/**
 * Not implemented: CoreImage can generate a QR image, but [QrMatrix] needs the bare module grid
 * (no quiet zone) and sampling that image reliably is its own piece of work. Returning null hides
 * the code instead of drawing something that will not scan.
 */
actual fun encodeQr(text: String): QrMatrix? = null

@Composable
actual fun KeepScreenBright() {
    DisposableEffect(Unit) {
        val screen = UIScreen.mainScreen
        val before = screen.brightness
        screen.brightness = 1.0
        onDispose { screen.brightness = before }
    }
}
