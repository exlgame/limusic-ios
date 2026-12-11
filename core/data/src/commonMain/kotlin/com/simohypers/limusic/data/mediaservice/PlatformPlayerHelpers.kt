package com.simohypers.limusic.data.mediaservice

/**
 * The bits of the playback handler that still need the platform.
 *
 * Everything else — the queue, the history, the scrobbles, the sleep timer — lives in
 * [MediaServiceHandlerImpl] in commonMain; these three calls are all that differ between Android
 * and iOS.
 */

/** True while the app is on screen; a background player must not raise toasts. */
expect fun isAppInForeground(): Boolean

/**
 * Hand the player's audio session to the system equalizer (Android's AudioEffect broadcasts).
 * A platform without such a bridge ignores this.
 */
expect fun openEqualizerSession(audioSessionId: Int)

/** Tell the system equalizer the session is over — the counterpart of [openEqualizerSession]. */
expect fun closeEqualizerSession(audioSessionId: Int)
