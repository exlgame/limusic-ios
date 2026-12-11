package com.simohypers.limusic.ui.screen.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import platform.UIKit.UIApplication

/**
 * The fullscreen player is already edge-to-edge on iOS; the shell's supported orientations decide
 * whether it can turn. This only keeps the screen awake while it is open.
 */
@Composable
actual fun FullScreenRotationImmersive(
    onLaunch: () -> Unit,
    onDispose: () -> Unit,
) {
    DisposableEffect(Unit) {
        onLaunch()
        UIApplication.sharedApplication.idleTimerDisabled = true
        onDispose {
            UIApplication.sharedApplication.idleTimerDisabled = false
            onDispose()
        }
    }
}
