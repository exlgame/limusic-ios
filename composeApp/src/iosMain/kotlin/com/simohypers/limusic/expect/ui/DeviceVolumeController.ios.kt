package com.simohypers.limusic.expect.ui

import androidx.compose.runtime.Composable

/** iOS exposes no public API to set the system output volume; the hardware buttons own it. */
@Composable
actual fun rememberDeviceVolumeController(): DeviceVolumeController? = null
