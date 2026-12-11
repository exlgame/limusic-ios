package com.simohypers.limusic.expect.ui

import androidx.compose.runtime.Composable

/** iOS has no system back gesture to intercept; the shell's swipe-back is the OS's. */
@Composable
internal actual fun PlatformBackHandler(
    enabled: Boolean,
    onBack: () -> Unit,
) = Unit
