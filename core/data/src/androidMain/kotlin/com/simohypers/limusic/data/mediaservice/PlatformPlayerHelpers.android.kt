package com.simohypers.limusic.data.mediaservice

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import org.koin.mp.KoinPlatform.getKoin

actual fun isAppInForeground(): Boolean {
    val appProcessInfo = RunningAppProcessInfo()
    ActivityManager.getMyMemoryState(appProcessInfo)
    return appProcessInfo.importance == RunningAppProcessInfo.IMPORTANCE_FOREGROUND
}

private fun context(): Context = getKoin().get()

actual fun openEqualizerSession(audioSessionId: Int) {
    context().sendBroadcast(
        Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
            putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
            putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context().packageName)
            putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        },
    )
}

actual fun closeEqualizerSession(audioSessionId: Int) {
    context().sendBroadcast(
        Intent(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION).apply {
            putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
            // Mandatory per AudioEffect's javadoc, and missing from the pre-2.0.0 code this was
            // restored from. AOSP's MusicFX returns early on a null package and closes sessions
            // by package, so without it every CLOSE was ignored — and switching from the system
            // equalizer back to the built-in one left both running until the track ended.
            putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context().packageName)
        },
    )
}
