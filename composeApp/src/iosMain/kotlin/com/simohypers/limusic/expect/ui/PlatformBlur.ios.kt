package com.simohypers.limusic.expect.ui

/** `Modifier.blur` is drawn by Skia on iOS, so the Immersive lyrics style is available. */
actual fun isLyricsBlurSupported(): Boolean = true
