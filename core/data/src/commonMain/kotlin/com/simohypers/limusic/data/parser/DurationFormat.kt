package com.simohypers.limusic.data.parser

/** "3:07" from a track length in seconds, for the search and album row subtitles. */
internal fun formatTrackDuration(seconds: Int): String {
    val minutes = seconds / 60
    val rest = seconds % 60
    return minutes.toString().padStart(2, '0') + ":" + rest.toString().padStart(2, '0')
}
