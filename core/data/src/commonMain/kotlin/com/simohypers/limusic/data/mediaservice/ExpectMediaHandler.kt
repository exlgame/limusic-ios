package com.simohypers.limusic.data.mediaservice

import com.simohypers.limusic.domain.manager.DataStoreManager
import com.simohypers.limusic.domain.mediaservice.handler.MediaPlayerHandler
import com.simohypers.limusic.domain.repository.LocalPlaylistRepository
import com.simohypers.limusic.domain.repository.SongRepository
import com.simohypers.limusic.domain.repository.StreamRepository
import kotlinx.coroutines.CoroutineScope

/**
 * The playback handler is platform-independent now: it talks to [com.simohypers.limusic.domain.mediaservice.player.MediaPlayerInterface],
 * which each platform provides through Koin (Media3 on Android, AVPlayer on iOS).
 */
fun createMediaServiceHandler(
    dataStoreManager: DataStoreManager,
    songRepository: SongRepository,
    streamRepository: StreamRepository,
    localPlaylistRepository: LocalPlaylistRepository,
    coroutineScope: CoroutineScope,
): MediaPlayerHandler =
    MediaServiceHandlerImpl(
        dataStoreManager,
        songRepository,
        streamRepository,
        localPlaylistRepository,
        coroutineScope,
    )
