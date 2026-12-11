package com.simohypers.limusic.expect.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/** No Google Cast on iOS: Apple routes this through AirPlay, which the app does not implement yet. */
@Composable
actual fun PlatformCastButton(
    modifier: Modifier,
    tint: Color,
) = Unit

actual fun isPlatformCastAvailable(): Boolean = false

@Composable
actual fun rememberCastReceivers(discover: Boolean): CastReceivers =
    remember {
        CastReceivers(
            receivers = emptyList(),
            connect = {},
            disconnect = {},
        )
    }
