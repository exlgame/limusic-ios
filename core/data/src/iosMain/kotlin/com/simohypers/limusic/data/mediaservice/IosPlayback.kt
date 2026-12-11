@file:OptIn(ExperimentalForeignApi::class)

package com.simohypers.limusic.data.mediaservice

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVPlayer

/**
 * The AVPlayer the audio backend is currently driving.
 *
 * Compose needs the same player to draw its video surface (AVPlayerLayer), and this module owns
 * the player, so it publishes it here instead of composeApp constructing a second one.
 */
object IosPlayback {
    var player: AVPlayer? = null
        internal set
}
