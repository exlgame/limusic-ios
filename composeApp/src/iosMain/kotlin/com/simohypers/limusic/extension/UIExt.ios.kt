@file:OptIn(ExperimentalForeignApi::class)

package com.simohypers.limusic.extension

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import com.simohypers.limusic.domain.data.model.ui.ScreenSizeInfo
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UIApplication
import platform.UIKit.UIScreen

@Composable
actual fun getScreenSizeInfo(): ScreenSizeInfo {
    val density = LocalDensity.current
    val (wPx, hPx) =
        UIScreen.mainScreen.bounds.useContents {
            val scale = UIScreen.mainScreen.scale
            (size.width * scale).toInt() to (size.height * scale).toInt()
        }
    return remember(wPx, hPx, density) {
        ScreenSizeInfo(
            hDP = with(density) { hPx.toDp().value.toInt() },
            wDP = with(density) { wPx.toDp().value.toInt() },
            hPX = hPx,
            wPX = wPx,
        )
    }
}

@Composable
actual fun KeepScreenOn() {
    DisposableEffect(Unit) {
        UIApplication.sharedApplication.idleTimerDisabled = true
        onDispose { UIApplication.sharedApplication.idleTimerDisabled = false }
    }
}

/** No Picture-in-Picture surface has been built for iOS yet. */
@Composable
actual fun rememberIsInPipMode(): Boolean = false
