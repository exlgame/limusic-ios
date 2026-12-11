package com.simohypers.limusic.expect.ui

import androidx.compose.runtime.Composable

/** iOS has no system equalizer control panel; the app's built-in equalizer is the only one. */
@Composable
actual fun openEqResult(audioSessionId: Int): OpenEqLauncher =
    object : OpenEqLauncher {
        override fun launch() = Unit
    }
