package com.simohypers.limusic.expect

/**
 * iOS runs on AVPlayer. The equalizer, loudness normalization and crossfade are native DSP in
 * `iosApp/Limusic/Audio`, attached to each item through an `MTAudioProcessingTap`; downloads are
 * app-level files played back from disk. Crossfade runs two `AVPlayer` decks and ramps their
 * volumes, as on desktop. Storage numbers and the backup archive are still the Android-only parts.
 */
actual object PlatformCapabilities {
    actual val downloads: Boolean = true
    actual val equalizer: Boolean = true
    actual val crossfade: Boolean = true
    actual val volumeNormalization: Boolean = true
    actual val storageStats: Boolean = false
    actual val backupRestore: Boolean = false
    actual val systemEqualizer: Boolean = false
}
