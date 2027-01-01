package com.simohypers.limusic.data.mediaservice

import com.simohypers.limusic.common.CROSSFADE_STEP_MS
import com.simohypers.limusic.common.MERGING_DATA_TYPE
import com.simohypers.limusic.common.crossfadeBoundedMs
import com.simohypers.limusic.common.crossfadeEligible
import com.simohypers.limusic.common.crossfadeFadeDueMs
import com.simohypers.limusic.common.crossfadeSkipsAlbumTransition
import com.simohypers.limusic.common.crossfadeStepCount
import com.simohypers.limusic.common.linearCrossfadeGains
import com.simohypers.limusic.common.loudnessGain
import com.simohypers.limusic.common.nextCrossfadeIndex
import com.simohypers.limusic.common.withoutRangeParam
import com.simohypers.limusic.data.download.IosDownloads
import com.simohypers.limusic.domain.data.entities.NewFormatEntity
import com.simohypers.limusic.domain.data.player.GenericCastState
import com.simohypers.limusic.domain.data.player.GenericMediaItem
import com.simohypers.limusic.domain.data.player.GenericPlaybackParameters
import com.simohypers.limusic.domain.data.player.LiveStreamRegistry
import com.simohypers.limusic.domain.data.player.PlayerConstants
import com.simohypers.limusic.domain.data.player.PlayerError
import com.simohypers.limusic.domain.extension.now
import com.simohypers.limusic.domain.manager.DataStoreManager
import com.simohypers.limusic.domain.manager.DataStoreManager.Values.TRUE
import com.simohypers.limusic.domain.mediaservice.player.MediaPlayerInterface
import com.simohypers.limusic.domain.mediaservice.player.MediaPlayerListener
import com.simohypers.limusic.domain.repository.StreamRepository
import com.simohypers.limusic.logger.Logger
import com.simohypers.limusic.logger.logSummary
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionMixWithOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeErrorKey
import platform.AVFoundation.AVPlayerItemFailedToPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemPlaybackStalledNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerTimeControlStatusPaused
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.CMTimeRangeValue
import platform.AVFoundation.addPeriodicTimeObserverForInterval
import platform.AVFoundation.automaticallyWaitsToMinimizeStalling
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.error
import platform.AVFoundation.loadedTimeRanges
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.preventsDisplaySleepDuringVideoPlayback
import platform.AVFoundation.rate
import platform.AVFoundation.removeTimeObserver
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.resourceLoader
import platform.AVFoundation.seekToTime
import platform.AVFoundation.status
import platform.AVFoundation.timeControlStatus
import platform.AVFoundation.volume
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.CoreMedia.CMTimeRangeGetEnd
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIApplication
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.Foundation.NSValue
import platform.darwin.NSObjectProtocol
import platform.darwin.dispatch_get_main_queue
import kotlin.math.roundToLong

/**
 * How many queue entries [AvPlayerMediaPlayer.preResolveNext] warms. Two, so a skip lands on a
 * track that is already resolved as well as the one that would have played next.
 */
private const val PRE_RESOLVE_AHEAD = 2

/**
 * A playing item whose clock stops without a command is a stall. AVPlayer reports it as
 * `WaitingToPlayAtSpecifiedRate` and is supposed to resume by itself; in practice a connection
 * that dies mid-track can leave it waiting forever (the reported "song stops halfway" symptom).
 * The periodic time observer cannot detect it, because AVPlayer stops calling it once the clock
 * stops. A watchdog on its own clock calls [AvPlayerMediaPlayer.tick] every 500 ms, and a track
 * that has not moved for [STALL_AFTER_MS] is reloaded at the same position with a fresh URL.
 */
private const val WATCHDOG_INTERVAL_MS = 500L
private const val STALL_AFTER_MS = 4_000L

/**
 * How long an item that has never produced a sample may sit at 0 ms before it counts as stalled.
 *
 * A freshly created `AVPlayerItem` takes a variable time to answer: the URL round trip, the first
 * moov atom, the first samples. On a phone that can take several seconds, and AVPlayer usually
 * posts a playback-stalled notification meanwhile. Flagging that as a dead stream reloaded the
 * track five seconds in, then blamed the extractor for the stream that had never failed.
 */
private const val STARTUP_STALL_AFTER_MS = 12_000L

/** Uninterrupted sound for this long clears the retry budget from an earlier recovery. */
private const val HEALTHY_AFTER_MS = 10_000L

/** Reloads after a stall before giving up, so a dead network cannot reload forever. */
private const val MAX_STALL_RECOVERIES = 3

/**
 * How far into an item counts as "it actually played". AVPlayer reports a few milliseconds of
 * clock as soon as it enters `playing`, so testing `position > 0` switched the watchdog from the
 * startup window to the shorter stall window while the item was still filling its first buffer:
 * a slow long track that had just become READY was reloaded 4 ms later and blamed on its stream.
 */
private const val PLAYED_AFTER_MS = 1_000L

/**
 * How close to the end counts as "finished", not "stalled": inside that window AVPlayer may sit
 * in `waiting` for a moment before delivering the end notification, and a reload there would
 * replay the last second instead of moving on.
 */
private const val STALL_MIN_REMAINING_MS = 2_000L

/**
 * How far the item's declared duration may exceed the catalog length before the catalog wins.
 *
 * AVFoundation reads some googlevideo AAC files as twice their real length: on 0.1.1 a 3:44 song
 * reported 7:28, kept `playing` with no sound past 3:44, and the seek bar put "half" at the end
 * of the audio. The track's own length (YouTube's `lengthSeconds`, stored with the format row) is
 * the authoritative one; the item's value is only kept when the two roughly agree.
 */
private const val DURATION_SLACK_MS = 3_000L

/**
 * A playable URL and the length the catalog gives for it (0 when unknown).
 *
 * The length travels with the URL because it is known at resolution time — the format row stores
 * YouTube's `lengthSeconds` — and [AvPlayerMediaPlayer.tick] needs it to sanity-check the item.
 */
private data class ResolvedStream(
    val url: String,
    val durationMs: Long,
    /** Declared file size, when known; lets the HLS builder and range loader bound their requests. */
    val contentLength: Long = 0L,
    val mimeType: String? = null,
    /** Byte-range HLS manifest for a long progressive fMP4; null keeps the plain or range path. */
    val hlsPlaylist: String? = null,
    /** YouTube's loudness for the format row, feeding volume stabilization when it is on. */
    val loudnessDb: Float? = null,
)

/** A built asset and the loaders answering for its custom scheme, ready to attach to a player. */
private class BuiltAsset(
    val item: AVPlayerItem,
    val streamLoader: IosStreamResourceLoader?,
    val playlistLoader: IosHlsPlaylistLoader?,
)

/** Per-player state: the active deck, the preloaded incoming deck and the fading-out one. */
private class Deck {
    val player =
        AVPlayer().apply {
            automaticallyWaitsToMinimizeStalling = true
            preventsDisplaySleepDuringVideoPlayback = false
        }

    var timeObserver: Any? = null
    var item: AVPlayerItem? = null
    var streamLoader: IosStreamResourceLoader? = null
    var playlistLoader: IosHlsPlaylistLoader? = null
    var stream: ResolvedStream? = null

    var endObserver: NSObjectProtocol? = null
    var failureObserver: NSObjectProtocol? = null
    var stallObserver: NSObjectProtocol? = null

    var expectedDurationMs = 0L
    var endHandled = false
    var durationMismatchLogged = false
    var reportedFailure = false
    var recoveryAttempts = 0
    var stallReported = false
    var lastTimeControlStatus: Long = -1L
    var progressPositionMs = 0L
    var progressMark: TimeMark = TimeSource.Monotonic.markNow()
    var healthyMark: TimeMark? = null
    var itemHasPlayed = false
    var itemReady = false
    var lastDuration = 0L
    var lastBufferedPosition = 0L
}

/**
 * Long progressive streams start through an HLS byte-range playlist built from their fMP4 index so
 * AVFoundation fetches only the init segment and the fragments it needs. If that cannot be built
 * they fall back to [IosStreamResourceLoader], which streams the same URL in bounded 4 MiB ranges.
 * Short songs never hit googlevideo's open-ended throttle and stay on the plain URL.
 */
private const val CHUNKED_STREAM_MIN_BYTES = 8L * 1024L * 1024L

/**
 * AVPlayer backend for [MediaPlayerInterface].
 *
 * The queue, the shuffle order and the repeat policy are owned by the common playback handler;
 * this class mirrors them and plays one item at a time. It deliberately starts from a single
 * AVPlayer rather than AVQueuePlayer: the handler replaces the whole queue often, and one item
 * makes a replacement an explicit, observable event.
 */
@OptIn(ExperimentalForeignApi::class)
internal class AvPlayerMediaPlayer(
    private val streamRepository: StreamRepository,
    private val dataStoreManager: DataStoreManager,
) : MediaPlayerInterface {
    private val listeners = mutableListOf<MediaPlayerListener>()

    // The handler calls into the player from the main thread and AVPlayer wants its item swapped
    // there too; stream resolution is the only thing that leaves it.
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var resolveJob: Job? = null
    private var preResolveJob: Job? = null

    private var items = emptyList<GenericMediaItem>()
    private var index = -1

    /**
     * The deck currently driving playback. A crossfade swaps this to the preloaded incoming deck
     * at the start of the fade, so every position, duration and listener callback already belongs
     * to the new track while the old one fades out on [fadingOut].
     */
    private var active: Deck = Deck()
    private var fadingOut: Deck? = null
    private var preloaded: Deck? = null
    private var preloadJob: Job? = null
    private var preloadIndex = -1
    private var preloadMediaId: String? = null
    private var crossfadeJob: Job? = null
    private var isCrossfading = false
    private var fadeProgress = 0f

    private var crossfadeEnabled = false
    private var crossfadeDurationMs = 5_000L
    private var skipCrossfadeInAlbum = false
    private var normalizeVolume = false

    private var hlsSession = 0L
    private var watchdogJob: Job? = null

    private var currentState = PlayerConstants.STATE_IDLE
    private var lastIsPlaying = false
    private var lastLoading = false

    private var stopped = false

    /** Where the track should start once its URL is resolved; also holds a seek made meanwhile. */
    private var pendingPositionMs = 0L

    /**
     * The furthest second actually heard. AVPlayer can reset `currentTime` to 0 when an item fails;
     * a retry should resume where the sound stopped, not at the start of the song.
     */
    private var lastKnownPositionMs = 0L

    private var _playWhenReady = false
    private var _volume = 1f
    private var _playbackParameters = GenericPlaybackParameters.DEFAULT

    init {
        // Playback, not ambient: otherwise the silent switch mutes the app, like Media3 does not.
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionCategoryOptionMixWithOthers, null)
        AVAudioSession.sharedInstance().setActive(true, error = null)
        attachTimeObserver(active)
        // AVPlayer's time observer stops firing when the time stops moving: exactly the state
        // the stall detector is looking for. Keep a timer that does not depend on playback.
        watchdogJob =
            scope.launch {
                while (isActive) {
                    delay(WATCHDOG_INTERVAL_MS)
                    tick()
                }
            }
        IosPlayback.player = active.player
        scope.launch {
            dataStoreManager.crossfadeEnabled.collect { enabled ->
                val value = enabled == TRUE
                if (crossfadeEnabled == value) return@collect
                crossfadeEnabled = value
                Logger.d("AvPlayer", "Crossfade enabled: $value")
                onCrossfadeSettingsChanged()
            }
        }
        scope.launch {
            dataStoreManager.crossfadeDuration.collect { duration ->
                crossfadeDurationMs = duration.toLong().coerceIn(1_000L, 10_000L)
                Logger.d("AvPlayer", "Crossfade duration: $crossfadeDurationMs ms")
            }
        }
        scope.launch {
            dataStoreManager.crossfadeSkipAlbum.collect { enabled ->
                val value = enabled == TRUE
                if (skipCrossfadeInAlbum == value) return@collect
                skipCrossfadeInAlbum = value
                Logger.d("AvPlayer", "Skip crossfade inside album: $value")
                onCrossfadeSettingsChanged()
            }
        }
        scope.launch {
            dataStoreManager.normalizeVolume.collect { enabled ->
                val value = enabled == TRUE
                if (normalizeVolume == value) return@collect
                normalizeVolume = value
                Logger.d("AvPlayer", "Normalize volume: $value")
                applyEffectsToAllDecks()
            }
        }
    }

    // ---------------------------------------------------------------- playback control

    override fun play() {
        _playWhenReady = true
        stopped = false
        active.recoveryAttempts = 0
        active.stallReported = false
        active.endHandled = false
        active.progressPositionMs = currentPosition
        active.progressMark = TimeSource.Monotonic.markNow()
        active.healthyMark = null
        Logger.i("AvPlayer", "play at ${currentPosition}ms")
        active.player.play()
        applyRate()
        tick()
    }

    override fun pause() {
        cancelFade()
        _playWhenReady = false
        Logger.i("AvPlayer", "pause at ${currentPosition}ms")
        active.player.pause()
        tick()
    }

    override fun stop() {
        cancelFade(allowPreload = false)
        cancelPreload()
        _playWhenReady = false
        stopped = true
        pendingPositionMs = 0L
        resolveJob?.cancel()
        clearActiveItem()
        active.player.pause()
        active.player.seekToTime(CMTimeMakeWithSeconds(0.0, 600))
        setState(PlayerConstants.STATE_IDLE)
        notifyIsPlaying(false)
        notifyLoading(false)
    }

    override fun seekTo(positionMs: Long) {
        // A fade in progress belongs to the incoming track, which is already active: cut the old
        // one before moving the playhead so the ramp cannot write over the seek.
        cancelFade()
        // A seek is deliberate progress, not a stall: restart the watchdog window from here.
        // Never land past the catalog end, even if the caller used the item's inflated length.
        val deck = active
        val target = if (deck.expectedDurationMs > 0L) positionMs.coerceIn(0L, deck.expectedDurationMs) else positionMs
        deck.progressPositionMs = target
        deck.progressMark = TimeSource.Monotonic.markNow()
        deck.stallReported = false
        deck.endHandled = false
        deck.healthyMark = null
        if (deck.item == null) {
            // Still resolving: remember it, playResolved starts there.
            pendingPositionMs = target
            lastKnownPositionMs = target
            notifySeeked(target)
            return
        }
        deck.player.seekToTime(
            CMTimeMakeWithSeconds(target / 1000.0, 600),
            toleranceBefore = CMTimeMakeWithSeconds(0.0, 600),
            toleranceAfter = CMTimeMakeWithSeconds(0.0, 600),
        )
        pendingPositionMs = positionMs
        lastKnownPositionMs = positionMs
        notifySeeked(positionMs)
    }

    override fun seekTo(
        mediaItemIndex: Int,
        positionMs: Long,
    ) {
        if (mediaItemIndex !in items.indices) return
        load(mediaItemIndex, positionMs, _playWhenReady, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_SEEK)
    }

    override fun seekBack() = seekTo((currentPosition - SEEK_STEP_MS).coerceAtLeast(0L))

    override fun seekForward() = seekTo(currentPosition + SEEK_STEP_MS)

    override fun seekToNext() {
        if (hasNextMediaItem()) {
            load(index + 1, 0L, _playWhenReady, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        }
    }

    override fun seekToPrevious() {
        if (currentPosition > PREV_REWIND_MS) {
            seekTo(0L)
        } else {
            seekToPreviousMediaItem()
        }
    }

    override fun seekToPreviousMediaItem() {
        if (hasPreviousMediaItem()) {
            load(index - 1, 0L, _playWhenReady, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        }
    }

    override fun prepare() = Unit

    // ---------------------------------------------------------------- queue

    override fun setMediaItem(mediaItem: GenericMediaItem) {
        items = listOf(mediaItem)
        index = -1
        notifyTimeline()
        load(0, 0L, _playWhenReady, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
    }

    override fun addMediaItem(mediaItem: GenericMediaItem) {
        items = items + mediaItem
        notifyTimeline()
        schedulePreloadNext()
    }

    override fun addMediaItem(
        index: Int,
        mediaItem: GenericMediaItem,
    ) {
        val at = index.coerceIn(0, items.size)
        items = items.toMutableList().apply { add(at, mediaItem) }
        if (at <= this.index) this.index++
        notifyTimeline()
        schedulePreloadNext()
    }

    override fun removeMediaItem(index: Int) {
        if (index !in items.indices) return
        val wasCurrent = index == this.index
        items = items.toMutableList().apply { removeAt(index) }
        when {
            wasCurrent -> {
                if (items.isEmpty()) clearMediaItems()
                else load(this.index.coerceAtMost(items.lastIndex), 0L, _playWhenReady, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            }
            index < this.index -> this.index--
        }
        notifyTimeline()
        schedulePreloadNext()
    }

    override fun moveMediaItem(
        fromIndex: Int,
        toIndex: Int,
    ) {
        if (fromIndex !in items.indices || toIndex !in items.indices) return
        val list = items.toMutableList()
        val moved = list.removeAt(fromIndex)
        list.add(toIndex, moved)
        items = list
        index =
            when {
                fromIndex == index -> toIndex
                fromIndex < index && toIndex >= index -> index - 1
                fromIndex > index && toIndex <= index -> index + 1
                else -> index
            }
        notifyTimeline()
        schedulePreloadNext()
    }

    override fun clearMediaItems() {
        cancelFade(allowPreload = false)
        cancelPreload()
        resolveJob?.cancel()
        preResolveJob?.cancel()
        pendingPositionMs = 0L
        items = emptyList()
        index = -1
        clearActiveItem()
        setState(PlayerConstants.STATE_IDLE)
        notifyTimeline()
    }

    override fun setQueue(
        items: List<GenericMediaItem>,
        currentIndex: Int,
        startPositionMs: Long,
        reload: Boolean,
        playWhenReady: Boolean?,
    ) {
        val target = currentIndex.coerceIn(0, items.lastIndex.coerceAtLeast(0))
        val same = !reload && items.getOrNull(target)?.mediaId == currentMediaItem?.mediaId
        this.items = items
        index = target
        playWhenReady?.let { _playWhenReady = it }
        if (items.isEmpty()) {
            clearMediaItems()
            return
        }
        if (same) {
            // The playing item stays; only the order around it changed.
            if (playWhenReady != null) {
                if (playWhenReady) play() else pause()
            }
            notifyTimeline()
            schedulePreloadNext()
        } else {
            load(target, startPositionMs, _playWhenReady, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        }
    }

    override fun replaceMediaItem(
        index: Int,
        mediaItem: GenericMediaItem,
    ) {
        if (index !in items.indices) return
        items = items.toMutableList().apply { this[index] = mediaItem }
        if (index == this.index) {
            load(index, currentPosition, _playWhenReady, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        }
        notifyTimeline()
        schedulePreloadNext()
    }

    override fun getMediaItemAt(index: Int): GenericMediaItem? = items.getOrNull(index)

    override fun getCurrentMediaTimeLine(): List<GenericMediaItem> = items

    /** The handler owns shuffle order; the player's own timeline is never shuffled. */
    override fun getUnshuffledIndex(shuffledIndex: Int): Int = shuffledIndex

    // ---------------------------------------------------------------- state

    override val isPlaying: Boolean
        get() = active.player.timeControlStatus == AVPlayerTimeControlStatusPlaying

    override val currentPosition: Long
        get() {
            val deck = active
            val seconds = CMTimeGetSeconds(deck.player.currentTime())
            val position = if (seconds.isFinite() && seconds >= 0.0) (seconds * 1000).roundToLong() else 0L
            // Past the real end the clock of a mis-declared item keeps running; never report a
            // position the track cannot have.
            return if (deck.expectedDurationMs > 0L) position.coerceAtMost(deck.expectedDurationMs) else position
        }

    override val duration: Long
        get() = active.lastDuration

    override val bufferedPosition: Long
        get() = active.lastBufferedPosition

    override val bufferedPercentage: Int
        get() {
            val deck = active
            return if (deck.lastDuration <= 0L) 0 else (deck.lastBufferedPosition * 100 / deck.lastDuration).toInt().coerceIn(0, 100)
        }

    override val currentMediaItem: GenericMediaItem?
        get() = items.getOrNull(index)

    override val currentMediaItemIndex: Int
        get() = index

    override val mediaItemCount: Int
        get() = items.size

    override val contentPosition: Long
        get() = currentPosition

    override val playbackState: Int
        get() = currentState

    override fun hasNextMediaItem(): Boolean =
        index + 1 < items.size || (repeatMode == PlayerConstants.REPEAT_MODE_ALL && items.size > 1)

    override fun hasPreviousMediaItem(): Boolean =
        index > 0 || (repeatMode == PlayerConstants.REPEAT_MODE_ALL && items.size > 1)

    override var shuffleModeEnabled: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            listeners.toList().forEach { it.onShuffleModeEnabledChanged(value, items) }
        }

    override var repeatMode: Int = PlayerConstants.REPEAT_MODE_OFF
        set(value) {
            if (field == value) return
            field = value
            listeners.toList().forEach { it.onRepeatModeChanged(value) }
            schedulePreloadNext()
        }

    override var playWhenReady: Boolean
        get() = _playWhenReady
        set(value) {
            _playWhenReady = value
            if (value) play() else pause()
        }

    override var playbackParameters: GenericPlaybackParameters
        get() = _playbackParameters
        set(value) {
            _playbackParameters = value
            applyRate()
        }

    override val audioSessionId: Int
        get() = PlayerConstants.AUDIO_SESSION_ID_UNSET

    override var volume: Float
        get() = _volume
        set(value) {
            _volume = value.coerceIn(0f, 1f)
            applyVolume()
            listeners.toList().forEach { it.onVolumeChanged(_volume) }
        }

    override var sleepFadeFactor: Float = 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
            applyVolume()
        }

    override var crossfadeSuppressed: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            onCrossfadeSettingsChanged()
        }

    override var albumTrackIds: Set<String> = emptySet()
        set(value) {
            if (field == value) return
            field = value
            onCrossfadeSettingsChanged()
        }

    override var skipSilenceEnabled: Boolean = false

    override fun setEqualizer(
        bandsDb: List<Float>,
        preampDb: Float,
    ) {
        IosEqualizer.settings(bandsDb, preampDb)
        // The handler emits the stored curve at startup and on every change, including while a
        // track plays: re-attaching is what makes the slider audible without a restart. The
        // fading-out and preloaded decks carry the same curve so the next join does not jump.
        applyEffectsToAllDecks()
    }

    // ---------------------------------------------------------------- listeners

    override fun addListener(listener: MediaPlayerListener) {
        listeners += listener
    }

    override fun removeListener(listener: MediaPlayerListener) {
        listeners -= listener
    }

    override fun release() {
        cancelFade(allowPreload = false)
        cancelPreload()
        resolveJob?.cancel()
        preResolveJob?.cancel()
        watchdogJob?.cancel()
        watchdogJob = null
        clearActiveItem()
        active.timeObserver?.let {
            active.player.removeTimeObserver(it)
            active.timeObserver = null
        }
        active.player.pause()
        if (IosPlayback.player === active.player) IosPlayback.player = null
        items = emptyList()
        index = -1
        listeners.clear()
        scope.cancel()
    }

    // ---------------------------------------------------------------- internals

    private fun load(
        newIndex: Int,
        positionMs: Long,
        play: Boolean,
        reason: Int,
    ) {
        val item = items.getOrNull(newIndex) ?: return
        cancelFade(allowPreload = false)
        cancelPreload()
        val deck = active
        index = newIndex
        stopped = false
        deck.reportedFailure = false
        deck.recoveryAttempts = 0
        deck.stallReported = false
        deck.endHandled = false
        deck.expectedDurationMs = 0L
        deck.durationMismatchLogged = false
        deck.lastDuration = 0L
        deck.lastBufferedPosition = 0L
        deck.progressPositionMs = positionMs
        deck.progressMark = TimeSource.Monotonic.markNow()
        deck.healthyMark = null
        deck.itemReady = false
        deck.itemHasPlayed = false
        deck.lastTimeControlStatus = -1L
        deck.stream = null
        _playWhenReady = play
        pendingPositionMs = positionMs
        lastKnownPositionMs = positionMs
        resolveJob?.cancel()
        clearActiveItem()

        setState(PlayerConstants.STATE_BUFFERING)
        notifyLoading(true)
        listeners.toList().forEach { it.onMediaItemTransition(item, reason) }
        notifyTimeline()
        Logger.d("AvPlayer", "load $newIndex ${item.mediaId} at ${positionMs}ms (play=$play)")

        // The queue only carries video ids; turning one into a playable URL is a network round
        // trip (AVPlayer cannot read youtube.com itself), so it happens off this call.
        resolveJob =
            scope.launch {
                val resolved =
                    try {
                        resolveUri(item)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        Logger.e("AvPlayer", "resolve failed for ${item.mediaId}: ${t.logSummary()}")
                        null
                    }
                if (resolved == null) {
                    failLoad(item, "Aucun flux lisible pour ${item.mediaId}")
                } else {
                    playResolved(newIndex, item, resolved)
                }
            }

        preResolveNext(newIndex)
    }

    /**
     * Warms the formats of the next queue entries while the current one plays.
     *
     * A cold resolve is a YouTube round trip (`getStream`), measured on device at 0.6–2.5 s, and
     * it is the gap between two songs; a fresh format row already in the database costs one read.
     * Resolving writes that row, so the next [load] finds it warm and starts almost at once. The
     * job is cancelled whenever the queue moves, and its failures are logged quietly because a
     * stream YouTube refuses here will be resolved (and reported) properly when it is reached.
     */
    private fun preResolveNext(from: Int) {
        preResolveJob?.cancel()
        val upcoming = (from + 1..from + PRE_RESOLVE_AHEAD).mapNotNull { items.getOrNull(it) }
        if (upcoming.isEmpty()) return
        preResolveJob =
            scope.launch {
                for (item in upcoming) {
                    try {
                        resolveUri(item)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        Logger.w("AvPlayer", "pre-resolve failed for ${item.mediaId}: ${t.logSummary()}")
                    }
                }
            }
    }

    /**
     * Turns a queue entry into something AVPlayer can open.
     *
     * Queue entries are video ids (the Android player resolves them inside its MediaSource), plain
     * sandbox paths for files, or already-resolved http(s)/HLS URLs. Only the first kind needs a
     * lookup: the format row is reused until it expires, then YouTube is asked again.
     */
    private suspend fun resolveUri(item: GenericMediaItem): ResolvedStream? {
        val raw = item.uri?.takeIf { it.isNotBlank() } ?: item.mediaId
        if (raw.startsWith("http://") || raw.startsWith("https://") || raw.startsWith("file://")) {
            return ResolvedStream(raw, 0L)
        }

        // Queue ids mirrored from Android's Cast/media session carry a "Video" prefix for
        // video-only streams. This player is audio-only (downloads are audio-only too), so the
        // prefix is stripped and the same track is resolved as audio rather than as a video
        // stream with no sound. It also lets a downloaded mix play offline whatever its prefix.
        val videoId = raw.removePrefix(MERGING_DATA_TYPE.VIDEO)
        val cached = streamRepository.getNewFormat(videoId).firstOrNull()

        // A downloaded track never touches the network, even when its format row has expired.
        // Long mixes used to land here with the prefix and skip this check, then wait on a
        // network resolve for minutes or fail offline.
        val local = IosDownloads.fileFor(videoId)
        if (local != null) {
            Logger.i("AvPlayer", "local file for $videoId")
            return ResolvedStream(local, cached?.durationMs() ?: 0L, loudnessDb = cached?.loudnessDb)
        }

        val cachedUrl = cached?.audioUrl
        if (cached != null && cachedUrl != null && cached.expiredTime > now()) {
            Logger.d("AvPlayer", "cached stream for $videoId (itag ${cached.itag})")
            return prepareHls(
                ResolvedStream(cachedUrl, cached.durationMs(), cached.contentLength ?: 0L, cached.mimeType, loudnessDb = cached.loudnessDb),
            )
        }

        val fresh =
            streamRepository
                .getStream(dataStoreManager, videoId, isDownloading = false, isVideo = false)
                .filterNotNull()
                .lastOrNull()
        if (fresh == null) {
            Logger.e("AvPlayer", "no stream URL for $videoId")
            return null
        }
        // getStream writes the format row (length included) before it emits the URL, so a fresh
        // row holds the catalog length for the stream we just got. A live stream writes none, and
        // a row left by an earlier play is expired: neither may cap anything.
        val row = streamRepository.getNewFormat(videoId).firstOrNull()?.takeIf { it.expiredTime > now() }
        return prepareHls(
            ResolvedStream(
                withoutRangeParam(fresh),
                row?.durationMs() ?: 0L,
                row?.contentLength ?: 0L,
                row?.mimeType,
                loudnessDb = row?.loudnessDb,
            ),
        )
    }

    /**
     * Builds the HLS byte-range manifest for a long progressive fMP4 from its first bounded header
     * range. Any failure keeps the stream on the range-loader fallback, never failing the track.
     */
    private suspend fun prepareHls(stream: ResolvedStream): ResolvedStream {
        if (!wantsFmp4Hls(stream)) return stream
        val playlist = IosFmp4Hls.preparePlaylist(stream.url, stream.contentLength) ?: return stream
        return stream.copy(hlsPlaylist = playlist)
    }

    private fun wantsFmp4Hls(stream: ResolvedStream): Boolean {
        val url = stream.url
        val isHttp = url.startsWith("http://") || url.startsWith("https://")
        return isHttp && useChunkedStream(stream, isHttp)
    }

    /** The catalog length of a format row, in milliseconds, or 0 when YouTube did not give one. */
    private fun NewFormatEntity.durationMs(): Long {
        val seconds = lengthSeconds ?: 0
        if (seconds > 0) return seconds * 1000L
        // No length in the response: bytes over average bitrate is the same track to within a
        // percent, which is all the sanity check above needs.
        val bytes = contentLength ?: 0L
        val bitsPerSecond = bitrate ?: 0
        return if (bytes > 0L && bitsPerSecond > 0) bytes * 8000L / bitsPerSecond else 0L
    }

    /**
     * The row [resolveUri] caches a stream under: the audio id with any Android "Video" prefix
     * stripped, matching the row [resolveUri] writes. Null for entries that already carry their
     * own URL (`http(s)://`, `file://`), which have no row to invalidate and whose string must
     * never be fed to the stream failure tracker.
     */
    private fun formatCacheKey(item: GenericMediaItem?): String? {
        val raw = item?.uri?.takeIf { it.isNotBlank() } ?: item?.mediaId ?: return null
        if (raw.startsWith("http://") || raw.startsWith("https://") || raw.startsWith("file://")) return null
        return raw.removePrefix(MERGING_DATA_TYPE.VIDEO)
    }

    private fun playResolved(
        targetIndex: Int,
        item: GenericMediaItem,
        stream: ResolvedStream,
    ) {
        if (stopped || index != targetIndex || items.getOrNull(targetIndex)?.mediaId != item.mediaId) return
        val deck = active
        val built = buildAsset(stream) ?: return
        deck.expectedDurationMs =
            if (stream.durationMs > 0L) stream.durationMs else deck.expectedDurationMs
        deck.endHandled = false
        deck.stream = stream

        detachItemObserver(deck)
        IosEqualizer.detach(deck.item)
        val oldLoader = deck.streamLoader
        deck.item = built.item
        deck.streamLoader = built.streamLoader
        deck.playlistLoader = built.playlistLoader
        deck.player.replaceCurrentItemWithPlayerItem(built.item)
        oldLoader?.close()
        attachItemObserver(deck, built.item)
        applyEffectsToDeck(deck)
        // A reload starts a fresh watch window: the stall report belongs to the item we just left.
        // recoveryAttempts is deliberately kept so a track that keeps dying still stops after 3 tries.
        deck.stallReported = false
        deck.progressPositionMs = pendingPositionMs
        deck.progressMark = TimeSource.Monotonic.markNow()
        deck.healthyMark = null
        deck.itemReady = false
        deck.itemHasPlayed = false
        deck.reportedFailure = false
        deck.lastTimeControlStatus = -1L
        deck.lastBufferedPosition = 0L

        // A position saved while the item declared twice its length can sit past the real end.
        // Clamp it to the catalog length, and restart at 0 when it lands in the last seconds.
        val startMs =
            if (deck.expectedDurationMs > 0L && pendingPositionMs >= deck.expectedDurationMs - 2_000L) {
                if (pendingPositionMs > 2_000L) 0L else pendingPositionMs
            } else {
                pendingPositionMs
            }
        if (startMs != pendingPositionMs) {
            Logger.i("AvPlayer", "resume at ${pendingPositionMs}ms is past ${deck.expectedDurationMs}ms, starting at ${startMs}ms")
            pendingPositionMs = startMs
            lastKnownPositionMs = startMs
        }
        if (startMs > 0L) {
            deck.player.seekToTime(
                CMTimeMakeWithSeconds(startMs / 1000.0, 600),
                toleranceBefore = CMTimeMakeWithSeconds(0.0, 600),
                toleranceAfter = CMTimeMakeWithSeconds(0.0, 600),
            )
            lastKnownPositionMs = startMs
        }
        if (_playWhenReady) {
            deck.player.play()
            applyRate()
        } else {
            deck.player.pause()
        }
        schedulePreloadNext()
    }

    /** Builds the AVPlayerItem and its custom-scheme loaders for [stream]. */
    private fun buildAsset(stream: ResolvedStream): BuiltAsset? {
        val url = stream.url
        val isHttp = url.startsWith("http://") || url.startsWith("https://")
        val nsUrl =
            if (isHttp) {
                NSURL.URLWithString(url)
            } else {
                NSURL.fileURLWithPath(url)
            } ?: return null
        var newLoader: IosStreamResourceLoader? = null
        var newPlaylistLoader: IosHlsPlaylistLoader? = null
        val playlist = stream.hlsPlaylist?.takeIf { isHttp }
        val playlistUrl = playlist?.let { NSURL.URLWithString(nextHlsPlaylistUrl()) }
        val proxyUrl =
            if (playlist == null && useChunkedStream(stream, isHttp)) {
                streamProxyUrl(url)?.let { NSURL.URLWithString(it) }
            } else {
                null
            }
        val asset =
            if (playlist != null && playlistUrl != null) {
                val loader = IosHlsPlaylistLoader(playlist)
                newPlaylistLoader = loader
                AVURLAsset(uRL = playlistUrl, options = null).also {
                    it.resourceLoader.setDelegate(loader, dispatch_get_main_queue())
                }
            } else if (proxyUrl != null) {
                val loader = IosStreamResourceLoader(url, stream.contentLength, stream.mimeType)
                newLoader = loader
                AVURLAsset(uRL = proxyUrl, options = null).also {
                    it.resourceLoader.setDelegate(loader, dispatch_get_main_queue())
                }
            } else {
                AVURLAsset(uRL = nsUrl, options = null)
            }
        return BuiltAsset(AVPlayerItem(asset = asset), newLoader, newPlaylistLoader)
    }

    /**
     * Only long progressive audio needs the range proxy: shorter files come back at full speed
     * from a plain GET, and an HLS manifest or a live stream has no byte length to range over.
     */
    private fun useChunkedStream(
        stream: ResolvedStream,
        isHttp: Boolean,
    ): Boolean {
        val type = stream.mimeType ?: return false
        if (type.contains("mpegurl", ignoreCase = true)) return false
        return isHttp &&
            type.startsWith("audio/") &&
            stream.contentLength > CHUNKED_STREAM_MIN_BYTES
    }

    /** Routes the asset through [IosStreamResourceLoader] by giving it a scheme only it answers. */
    private fun streamProxyUrl(url: String): String? {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        return "$STREAM_PROXY_SCHEME://${url.substring(schemeEnd + 3)}"
    }

    /**
     * A fresh custom-scheme URL per playlist so neither AVFoundation nor NSURLCache can hand an
     * earlier item's manifest to the loader that answers for this one.
     */
    private fun nextHlsPlaylistUrl(): String {
        hlsSession++
        return "$HLS_PROXY_SCHEME://stream/$hlsSession/stream.m3u8"
    }

    private fun attachTimeObserver(deck: Deck) {
        deck.timeObserver =
            deck.player.addPeriodicTimeObserverForInterval(CMTimeMakeWithSeconds(0.5, 600), null) {
                if (active === deck) tick()
            }
    }

    private fun newDeck(): Deck {
        val deck = Deck()
        attachTimeObserver(deck)
        return deck
    }

    private fun releaseStreamLoader(deck: Deck) {
        deck.streamLoader?.close()
        deck.streamLoader = null
        deck.playlistLoader = null
    }

    private fun clearActiveItem() {
        val deck = active
        detachItemObserver(deck)
        IosEqualizer.detach(deck.item)
        deck.item = null
        deck.stream = null
        deck.player.replaceCurrentItemWithPlayerItem(null)
        releaseStreamLoader(deck)
    }

    /** Stops a deck for good: its player, observers, equalizer mix and loaders all go. */
    private fun destroyDeck(deck: Deck) {
        deck.player.pause()
        detachItemObserver(deck)
        IosEqualizer.detach(deck.item)
        deck.item = null
        deck.stream = null
        deck.player.replaceCurrentItemWithPlayerItem(null)
        releaseStreamLoader(deck)
        deck.timeObserver?.let {
            deck.player.removeTimeObserver(it)
            deck.timeObserver = null
        }
        if (IosPlayback.player === deck.player) IosPlayback.player = null
    }

    /** Linear loudness gain for [deck]: 1 when normalization is off or the row has no value. */
    private fun effectsGain(deck: Deck): Float =
        if (normalizeVolume) loudnessGain(deck.stream?.loudnessDb) else 1f

    private fun applyEffectsToDeck(deck: Deck) {
        val item = deck.item ?: return
        IosEqualizer.applyTo(item, effectsGain(deck))
    }

    private fun applyEffectsToAllDecks() {
        applyEffectsToDeck(active)
        fadingOut?.let(::applyEffectsToDeck)
        preloaded?.let(::applyEffectsToDeck)
    }

    private fun onCrossfadeSettingsChanged() {
        // A fade already running is left alone, as on Android; only what comes next changes.
        if (isCrossfading) return
        schedulePreloadNext()
    }

    private fun cancelPreload() {
        preloadJob?.cancel()
        preloadJob = null
        preloaded?.let(::destroyDeck)
        preloaded = null
        preloadIndex = -1
        preloadMediaId = null
    }

    private fun nextIndexForCrossfade(): Int? =
        nextCrossfadeIndex(index, items.size, repeatMode == PlayerConstants.REPEAT_MODE_ALL)

    /**
     * Whether the current track may fade into the next. iOS always plays audio-only, so a video
     * id is not a blocker here: the watch-video setting is not consulted by this player.
     */
    private fun crossfadeCanRun(nextIndex: Int): Boolean {
        val current = items.getOrNull(index) ?: return false
        val next = items.getOrNull(nextIndex) ?: return false
        val withinAlbum =
            crossfadeSkipsAlbumTransition(
                skipCrossfadeInAlbum,
                albumTrackIds,
                current.mediaId,
                next.mediaId,
            )
        return crossfadeEligible(
            crossfadeEnabled = crossfadeEnabled,
            suppressed = crossfadeSuppressed,
            repeatOne = repeatMode == PlayerConstants.REPEAT_MODE_ONE,
            hasNext = nextIndex in items.indices && nextIndex != index,
            currentIsVideo = false,
            nextIsVideo = false,
            currentIsLive = LiveStreamRegistry.isLive(current.mediaId),
            nextIsLive = LiveStreamRegistry.isLive(next.mediaId),
            withinAlbum = withinAlbum,
        )
    }

    /**
     * Prepares the track that would follow on its own paused deck, so a fade can start without
     * opening a stream at the last second. Only one next track is held, and only while crossfade
     * can run. Called after a track starts, after a fade ends and when the queue or settings
     * change; a target that is still the same is left alone.
     */
    private fun schedulePreloadNext() {
        if (stopped || !crossfadeEnabled || isCrossfading || active.item == null) {
            cancelPreload()
            return
        }
        val nextIndex = nextIndexForCrossfade()
        if (nextIndex == null || !crossfadeCanRun(nextIndex)) {
            cancelPreload()
            return
        }
        val nextItem = items.getOrNull(nextIndex) ?: run {
            cancelPreload()
            return
        }
        if (preloaded != null && preloadIndex == nextIndex && preloadMediaId == nextItem.mediaId) return
        if (preloadJob?.isActive == true && preloadIndex == nextIndex && preloadMediaId == nextItem.mediaId) return
        cancelPreload()
        preloadIndex = nextIndex
        preloadMediaId = nextItem.mediaId
        val targetId = nextItem.mediaId
        preloadJob =
            scope.launch {
                val resolved =
                    try {
                        resolveUri(nextItem)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        Logger.w("AvPlayer", "crossfade preload failed for $targetId: ${t.logSummary()}")
                        null
                    }
                if (resolved == null) {
                    if (preloadIndex == nextIndex && preloadMediaId == targetId) {
                        preloadIndex = -1
                        preloadMediaId = null
                    }
                    return@launch
                }
                if (stopped || isCrossfading || preloadIndex != nextIndex || preloadMediaId != targetId) return@launch
                if (nextIndexForCrossfade() != nextIndex || !crossfadeCanRun(nextIndex)) return@launch
                if (items.getOrNull(nextIndex)?.mediaId != targetId) return@launch
                val deck = preparePreloadedDeck(resolved) ?: return@launch
                if (stopped || isCrossfading || preloadIndex != nextIndex || preloadMediaId != targetId) {
                    destroyDeck(deck)
                    return@launch
                }
                preloaded = deck
            }
    }

    /** Builds the silent, paused deck a crossfade will bring in. */
    private fun preparePreloadedDeck(stream: ResolvedStream): Deck? {
        val built = buildAsset(stream) ?: return null
        val deck = newDeck()
        deck.stream = stream
        deck.expectedDurationMs = stream.durationMs
        deck.item = built.item
        deck.streamLoader = built.streamLoader
        deck.playlistLoader = built.playlistLoader
        deck.player.volume = 0f
        deck.player.replaceCurrentItemWithPlayerItem(built.item)
        applyEffectsToDeck(deck)
        return deck
    }

    /** Called on every tick: starts the fade once the track is inside its final window. */
    private fun maybeStartCrossfade() {
        if (stopped || isCrossfading || !_playWhenReady) return
        if (resolveJob?.isActive == true) return
        val current = active
        if (current.item?.status != AVPlayerItemStatusReadyToPlay) return
        if (current.player.timeControlStatus != AVPlayerTimeControlStatusPlaying) return
        val nextIndex = nextIndexForCrossfade() ?: return
        if (nextIndex == index || !crossfadeCanRun(nextIndex)) return
        val durationMs = current.lastDuration.takeIf { it > 0L } ?: current.expectedDurationMs
        val fadeMs =
            crossfadeFadeDueMs(
                positionMs = currentPosition,
                durationMs = durationMs,
                playbackSpeed = _playbackParameters.speed,
                configuredDurationMs = crossfadeDurationMs,
            ) ?: return
        val incoming = preloaded ?: return
        if (preloadIndex != nextIndex || preloadMediaId != items.getOrNull(nextIndex)?.mediaId) return
        val status = incoming.item?.status
        if (status == AVPlayerItemStatusFailed) {
            cancelPreload()
            return
        }
        // Not prerolled yet: wait for the next tick rather than fading into silence.
        if (status != AVPlayerItemStatusReadyToPlay) return
        startCrossfade(nextIndex, incoming, fadeMs)
    }

    /**
     * Begin the overlap: the incoming deck becomes [active] at once and the old one fades out on
     * [fadingOut]. The transition goes out before the ramp finishes, because the queue, UI,
     * notification and scrobbler move with the incoming track, as with Android's crossfade.
     */
    private fun startCrossfade(
        nextIndex: Int,
        incoming: Deck,
        fadeMs: Long,
    ) {
        val outgoing = active
        val nextItem = items.getOrNull(nextIndex) ?: return
        if (outgoing.item == null) return
        detachItemObserver(outgoing)
        preloaded = null
        preloadJob = null
        preloadIndex = -1
        preloadMediaId = null
        fadingOut = outgoing
        active = incoming
        IosPlayback.player = incoming.player
        index = nextIndex
        incoming.endHandled = false
        incoming.durationMismatchLogged = false
        incoming.reportedFailure = false
        incoming.recoveryAttempts = 0
        incoming.stallReported = false
        incoming.lastTimeControlStatus = -1L
        incoming.progressPositionMs = 0L
        incoming.progressMark = TimeSource.Monotonic.markNow()
        incoming.healthyMark = null
        incoming.itemHasPlayed = false
        incoming.itemReady = false
        val incomingItem = incoming.item
        incoming.lastDuration =
            incomingItem?.let { ready ->
                val seconds = CMTimeGetSeconds(ready.duration)
                val ms = if (seconds.isFinite() && seconds > 0.0) (seconds * 1000).roundToLong() else 0L
                if (incoming.expectedDurationMs > 0L && ms > incoming.expectedDurationMs + DURATION_SLACK_MS) {
                    incoming.expectedDurationMs
                } else {
                    ms
                }
            } ?: 0L
        incoming.lastBufferedPosition = if (incomingItem != null) bufferedEndMs(incomingItem) else 0L
        pendingPositionMs = 0L
        lastKnownPositionMs = 0L
        incoming.item?.let { attachItemObserver(incoming, it) }
        val fade =
            crossfadeBoundedMs(
                fadeMs = fadeMs,
                incomingDurationMs = incoming.expectedDurationMs,
                playbackSpeed = _playbackParameters.speed,
            )
        Logger.i("AvPlayer", "crossfade into ${nextItem.mediaId} over ${fade / 1000.0} s")
        fadeProgress = 0f
        incoming.player.volume = 0f
        incoming.player.play()
        applyRate()
        applyVolume()
        crossfadeJob =
            scope.launch {
                val steps = crossfadeStepCount(fade, CROSSFADE_STEP_MS)
                for (step in 1..steps) {
                    delay(CROSSFADE_STEP_MS.milliseconds)
                    fadeProgress = step.toFloat() / steps
                    applyVolume()
                }
                finishFade(allowPreload = true)
            }
        setCrossfading(true)
        listeners.toList().forEach {
            it.onMediaItemTransition(nextItem, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        }
        tick()
    }

    /** The one teardown, reached when the ramp ends or when a fade is cut short. */
    private fun finishFade(allowPreload: Boolean = true) {
        crossfadeJob = null
        fadingOut?.let(::destroyDeck)
        fadingOut = null
        fadeProgress = 0f
        applyVolume()
        setCrossfading(false)
        if (allowPreload && !stopped) schedulePreloadNext()
    }

    /**
     * Cuts a fade short, keeping the incoming track, which is already [active]. Everything that
     * changes what plays calls this first (pause, seek, skip, load, stop, a new queue, release).
     */
    private fun cancelFade(allowPreload: Boolean = true) {
        if (fadingOut == null) return
        crossfadeJob?.cancel()
        crossfadeJob = null
        finishFade(allowPreload)
    }

    private fun setCrossfading(value: Boolean) {
        if (isCrossfading == value) return
        isCrossfading = value
        listeners.toList().forEach { it.onCrossfadeStateChanged(value) }
    }

    private fun failLoad(
        item: GenericMediaItem,
        message: String,
    ) {
        cancelPreload()
        setState(PlayerConstants.STATE_IDLE)
        notifyIsPlaying(false)
        notifyLoading(false)
        Logger.e("AvPlayer", "load failed for ${item.mediaId}: $message")
        listeners.toList().forEach {
            it.onPlayerError(
                PlayerError(
                    errorCode = 0,
                    errorCodeName = "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
                    message = message,
                ),
            )
        }
    }

    private fun attachItemObserver(deck: Deck, item: AVPlayerItem) {
        deck.endObserver =
            NSNotificationCenter.defaultCenter.addObserverForName(
                name = AVPlayerItemDidPlayToEndTimeNotification,
                `object` = item,
                queue = NSOperationQueue.mainQueue,
            ) {
                if (active === deck && deck.item === item) onEnded()
            }
        // The other way an item stops: not an error status, just no more sound leaving the player.
        // AVFoundation posts this when the connection dies past the buffered part, and the item
        // stays READY, so without this listener the stop had no explanation in the log.
        deck.failureObserver =
            NSNotificationCenter.defaultCenter.addObserverForName(
                name = AVPlayerItemFailedToPlayToEndTimeNotification,
                `object` = item,
                queue = NSOperationQueue.mainQueue,
            ) { notification ->
                if (active !== deck || deck.item !== item) return@addObserverForName
                val error = notification?.userInfo?.get(AVPlayerItemFailedToPlayToEndTimeErrorKey) as? NSError
                Logger.e(
                    "AvPlayer",
                    "failed to play to end at ${currentPosition}ms: code=${error?.code} '${error?.localizedDescription}'",
                )
                onFailedToPlayToEnd()
            }
        // AVFoundation tells us itself when the bytes stop arriving, which is faster than the
        // watchdog and also covers the background case where timers may be throttled.
        deck.stallObserver =
            NSNotificationCenter.defaultCenter.addObserverForName(
                name = AVPlayerItemPlaybackStalledNotification,
                `object` = item,
                queue = NSOperationQueue.mainQueue,
            ) {
                if (active !== deck || deck.item !== item || stopped || !_playWhenReady) return@addObserverForName
                Logger.w("AvPlayer", "AVFoundation reports a stall at ${currentPosition}ms")
                // Early in an item's life AVPlayer posts this while it buffers the first samples.
                // That is not a dead stream: the watchdog owns the startup window.
                if (!deck.itemHasPlayed) return@addObserverForName
                if (deck.progressMark.elapsedNow() >= 1.seconds) tryRecover("stalled")
            }
    }

    private fun detachItemObserver(deck: Deck) {
        deck.endObserver?.let {
            NSNotificationCenter.defaultCenter.removeObserver(it)
            deck.endObserver = null
        }
        deck.failureObserver?.let {
            NSNotificationCenter.defaultCenter.removeObserver(it)
            deck.failureObserver = null
        }
        deck.stallObserver?.let {
            NSNotificationCenter.defaultCenter.removeObserver(it)
            deck.stallObserver = null
        }
    }

    private fun onEnded() {
        val deck = active
        Logger.i("AvPlayer", "ended at ${currentPosition}ms of ${deck.lastDuration}ms")
        if (repeatMode == PlayerConstants.REPEAT_MODE_ONE) {
            deck.player.seekToTime(CMTimeMakeWithSeconds(0.0, 600))
            // A fresh pass deserves its own end detection.
            deck.endHandled = false
            deck.progressPositionMs = 0L
            deck.progressMark = TimeSource.Monotonic.markNow()
            lastKnownPositionMs = 0L
            if (_playWhenReady) deck.player.play()
            return
        }
        val next =
            when {
                index + 1 < items.size -> index + 1
                repeatMode == PlayerConstants.REPEAT_MODE_ALL && items.isNotEmpty() -> 0
                else -> -1
            }
        if (next >= 0) {
            load(next, 0L, _playWhenReady, PlayerConstants.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        } else {
            cancelPreload()
            setState(PlayerConstants.STATE_ENDED)
            notifyIsPlaying(false)
            notifyLoading(false)
        }
    }

    private fun tick() {
        val deck = active
        val item = deck.item ?: return
        if (stopped) return
        if (item.status == AVPlayerItemStatusFailed) {
            if (!deck.reportedFailure) {
                deck.reportedFailure = true
                val error = item.error
                Logger.e(
                    "AvPlayer",
                    "item failed at ${currentPosition}ms: code=${error?.code} '${error?.localizedDescription}' userInfo=${error?.userInfo}",
                )
                // The URL may have expired between the format row being written and this play;
                // mark it stale so the retry resolves a fresh one.
                if (!tryRecover("item failed")) {
                    expireCurrentFormat()
                    reportFailure(error)
                }
            }
            return
        }
        val seconds = CMTimeGetSeconds(item.duration)
        val itemDurationMs = if (seconds.isFinite() && seconds > 0.0) (seconds * 1000).roundToLong() else 0L
        // See [DURATION_SLACK_MS]: AVFoundation can read a googlevideo AAC as twice its length.
        val expected = deck.expectedDurationMs
        val capped = expected > 0L && itemDurationMs > expected + DURATION_SLACK_MS
        deck.lastDuration = if (capped) expected else itemDurationMs
        if (capped && !deck.durationMismatchLogged) {
            deck.durationMismatchLogged = true
            Logger.w(
                "AvPlayer",
                "item says ${itemDurationMs}ms but the catalog says ${expected}ms, using the catalog",
            )
        }
        deck.lastBufferedPosition = bufferedEndMs(item)

        val control = deck.player.timeControlStatus
        val playing = control == AVPlayerTimeControlStatusPlaying
        val position = currentPosition
        // Loading the header is not a stall: start a fresh startup window when the item turns
        // READY, rather than counting the resolve/range time against the first samples.
        if (item.status == AVPlayerItemStatusReadyToPlay && !deck.itemReady) {
            deck.itemReady = true
            deck.progressPositionMs = position
            deck.progressMark = TimeSource.Monotonic.markNow()
        }
        if (playing) lastKnownPositionMs = position
        if (position >= PLAYED_AFTER_MS) deck.itemHasPlayed = true
        if (control != deck.lastTimeControlStatus) {
            deck.lastTimeControlStatus = control
            // Every commanded and uncommanded stop passes through here: an item that ends early,
            // a stall and a pause all show up as one line with the position it happened at.
            Logger.i(
                "AvPlayer",
                "time control ${timeControlName(control)} at ${position}ms/${deck.lastDuration}ms " +
                    "(playWhenReady=$_playWhenReady, itemStatus=${item.status})",
            )
        }

        // The item keeps its clock running past the real end of a mis-declared stream, with no
        // samples left to play: nothing would ever notify the end. Move the queue on at the end
        // the catalog gives, once the item has clearly outlived it.
        if (
            _playWhenReady &&
            !deck.endHandled &&
            expected > 0L &&
            itemDurationMs > expected + DURATION_SLACK_MS &&
            position >= expected
        ) {
            deck.endHandled = true
            Logger.i(
                "AvPlayer",
                "catalog end at ${position}ms of ${expected}ms (item says ${itemDurationMs}ms)",
            )
            onEnded()
            return
        }

        // Wall-clock progress, not tick counts: the time observer and the watchdog fire at
        // different rates, and a frozen clock may still claim `playing`. Any forward move, or a
        // large jump (seek), starts a fresh window.
        if (position > deck.progressPositionMs + 250 || position < deck.progressPositionMs - 1_500) {
            deck.progressPositionMs = position
            deck.progressMark = TimeSource.Monotonic.markNow()
        }
        val sinceProgressMs = deck.progressMark.elapsedNow().inWholeMilliseconds
        val stallWindowMs = if (deck.itemHasPlayed) STALL_AFTER_MS else STARTUP_STALL_AFTER_MS

        // Sound is wanted, the item is loaded, and the clock has stopped short of the end: that
        // is the "song stops halfway" state. AVPlayer waits instead of failing, so reload the
        // item at the same second with a freshly signed URL. An item that never started gets the
        // longer [STARTUP_STALL_AFTER_MS] window: buffering is not a dead stream. An item still
        // `Unknown` past that window never got its first response either; without this it would
        // sit in `waiting` forever because neither READY nor the duration-based check applies.
        val startupStuck =
            _playWhenReady &&
                item.status != AVPlayerItemStatusReadyToPlay &&
                !deck.itemHasPlayed &&
                sinceProgressMs >= STARTUP_STALL_AFTER_MS
        val stalled =
            startupStuck ||
                (
                    _playWhenReady &&
                        item.status == AVPlayerItemStatusReadyToPlay &&
                        deck.lastDuration > 0L &&
                        position < deck.lastDuration - STALL_MIN_REMAINING_MS &&
                        sinceProgressMs >= stallWindowMs
                )
        if (stalled) {
            deck.healthyMark = null
            if (deck.recoveryAttempts < MAX_STALL_RECOVERIES) {
                if (resolveJob?.isActive != true) tryRecover(if (deck.itemHasPlayed) "stalled" else "never started")
            } else if (!deck.stallReported) {
                // Out of retries and the clock still is not moving: report it so the queue moves on.
                deck.stallReported = true
                Logger.e("AvPlayer", "still stalled at ${position}ms after ${deck.recoveryAttempts} retries")
                expireCurrentFormat()
                reportFailure(null)
            }
        } else if (playing && sinceProgressMs < 1_000) {
            val mark = deck.healthyMark ?: TimeSource.Monotonic.markNow().also { deck.healthyMark = it }
            // Ten seconds of uninterrupted sound: the previous stall is behind us.
            if (mark.elapsedNow().inWholeMilliseconds >= HEALTHY_AFTER_MS) deck.recoveryAttempts = 0
        } else if (!playing) {
            deck.healthyMark = null
        }

        val state =
            when (item.status) {
                AVPlayerItemStatusReadyToPlay -> PlayerConstants.STATE_READY
                else -> PlayerConstants.STATE_BUFFERING
            }
        setState(state)
        notifyIsPlaying(playing)
        notifyLoading(_playWhenReady && state == PlayerConstants.STATE_BUFFERING)
        // A fade swaps [active] mid-call, so it runs last and the tick returns straight after it.
        if (active === deck) maybeStartCrossfade()
    }

    /**
     * Puts the same track back on at the second it stopped, asking YouTube for a fresh URL first:
     * a stream that dies mid-play is usually a connection the CDN dropped, not a bad song. Used by
     * both the stall detector (the clock stopped on a READY item) and the failed-to-play-to-end
     * notification (the item is fine, the bytes are not), so the two report the same way.
     *
     * Returns false when the caller should give up and report the error: paused, stopping, another
     * resolve already running, already at the end, or [MAX_STALL_RECOVERIES] retries spent.
     */
    private fun tryRecover(reason: String): Boolean {
        if (stopped || !_playWhenReady) return false
        if (resolveJob?.isActive == true) return false
        val deck = active
        if (deck.recoveryAttempts >= MAX_STALL_RECOVERIES) return false
        val at = maxOf(currentPosition, lastKnownPositionMs)
        if (deck.lastDuration > 0L && at >= deck.lastDuration - STALL_MIN_REMAINING_MS) return false
        val item = currentMediaItem ?: return false
        deck.recoveryAttempts++
        pendingPositionMs = at
        deck.progressPositionMs = at
        deck.progressMark = TimeSource.Monotonic.markNow()
        deck.healthyMark = null
        Logger.i(
            "AvPlayer",
            "$reason at ${at}ms/${deck.lastDuration}ms, reloading ${item.mediaId} (attempt ${deck.recoveryAttempts})",
        )
        // The lock screen is where a stall is most common, and iOS may suspend an app that has
        // stopped producing audio before the round trip finishes. Ask for the ~30 s a background
        // task guarantees, so the fresh URL can be resolved and playback restarted.
        val app = UIApplication.sharedApplication
        var backgroundTask: UIBackgroundTaskIdentifier? = null
        backgroundTask =
            app.beginBackgroundTaskWithExpirationHandler {
                backgroundTask?.let { app.endBackgroundTask(it) }
                backgroundTask = null
            }
        resolveJob =
            scope.launch {
                try {
                    // Expire (and await it) before resolving: otherwise the cached row is still
                    // fresh and resolveUri hands back the very URL that just died. Only the URL is
                    // dropped, not the client: invalidateFormat also bars WEB_REMIX for half an
                    // hour, and on iOS the fallbacks do not play for every listener, so one
                    // dropped connection must not take the track's working client away.
                    formatCacheKey(item)?.let { key ->
                        runCatching { streamRepository.expireFormat(key) }
                    }
                    val resolved =
                        try {
                            resolveUri(item)
                        } catch (c: CancellationException) {
                            throw c
                        } catch (t: Throwable) {
                            Logger.e("AvPlayer", "recovery failed to resolve ${item.mediaId}: ${t.logSummary()}")
                            null
                        }
                    if (resolved == null) {
                        failLoad(item, "Aucun flux lisible pour ${item.mediaId}")
                    } else {
                        playResolved(index, item, resolved)
                    }
                } finally {
                    val task = backgroundTask
                    backgroundTask = null
                    if (task != null) app.endBackgroundTask(task)
                }
            }
        return true
    }

    /** Tells the queue an item died early and that no retry is left; the handler pauses or skips. */
    private fun reportFailure(error: NSError?) {
        setState(PlayerConstants.STATE_IDLE)
        notifyIsPlaying(false)
        notifyLoading(false)
        listeners.toList().forEach {
            it.onPlayerError(
                PlayerError(
                    errorCode = (error?.code ?: 0L).toInt(),
                    errorCodeName = "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
                    message = error?.localizedDescription ?: "Playback stopped before the end of the track",
                ),
            )
        }
    }

    /** AVFoundation gave up on the stream mid-track; recover, or report it once retries run out. */
    private fun onFailedToPlayToEnd() {
        if (tryRecover("failed to play to end")) return
        if (stopped || !_playWhenReady) return
        Logger.e("AvPlayer", "gave up after ${active.recoveryAttempts} retries for ${currentMediaItem?.mediaId}")
        expireCurrentFormat()
        reportFailure(null)
    }

    private fun expireCurrentFormat() {
        val key = formatCacheKey(currentMediaItem) ?: return
        // Same reason as in tryRecover: a retry needs a fresh URL, not a banned WEB_REMIX.
        scope.launch { runCatching { streamRepository.expireFormat(key) } }
    }

    private fun timeControlName(status: Long): String =
        when (status) {
            AVPlayerTimeControlStatusPaused -> "paused"
            AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate -> "waiting"
            AVPlayerTimeControlStatusPlaying -> "playing"
            else -> "status$status"
        }

    private fun bufferedEndMs(item: AVPlayerItem): Long {
        val range = (item.loadedTimeRanges.lastOrNull() as? NSValue)?.CMTimeRangeValue ?: return currentPosition
        val end = CMTimeGetSeconds(CMTimeRangeGetEnd(range))
        return if (end.isFinite() && end >= 0.0) (end * 1000).roundToLong() else currentPosition
    }

    private fun setState(state: Int) {
        if (state == currentState) return
        currentState = state
        listeners.toList().forEach { it.onPlaybackStateChanged(state) }
        if (state == PlayerConstants.STATE_ENDED) notifyIsPlaying(false)
    }

    private fun notifyIsPlaying(playing: Boolean) {
        if (playing == lastIsPlaying) return
        lastIsPlaying = playing
        listeners.toList().forEach { it.onIsPlayingChanged(playing) }
    }

    private fun notifyLoading(loading: Boolean) {
        if (loading == lastLoading) return
        lastLoading = loading
        listeners.toList().forEach { it.onIsLoadingChanged(loading) }
    }

    private fun notifyTimeline() {
        listeners.toList().forEach { it.onTimelineChanged(items, "avplayer") }
    }

    private fun notifySeeked(positionMs: Long) {
        listeners.toList().forEach { it.onSeeked(positionMs) }
    }

    private fun applyRate() {
        val speed = _playbackParameters.speed.coerceIn(0.25f, 4f)
        val deck = active
        if (deck.player.timeControlStatus == AVPlayerTimeControlStatusPlaying || _playWhenReady) {
            deck.player.rate = speed
        }
        fadingOut?.let { outgoing ->
            if (outgoing.player.timeControlStatus == AVPlayerTimeControlStatusPlaying) {
                outgoing.player.rate = speed
            }
        }
    }

    private fun applyVolume() {
        val master = (_volume * sleepFadeFactor).coerceIn(0f, 1f)
        val outgoing = fadingOut
        if (outgoing != null) {
            val gains = linearCrossfadeGains(master, fadeProgress)
            outgoing.player.volume = gains.outgoing
            active.player.volume = gains.incoming
        } else {
            active.player.volume = master
        }
    }

    private companion object {
        const val SEEK_STEP_MS = 10_000L
        const val PREV_REWIND_MS = 3_000L
        const val STREAM_PROXY_SCHEME = "limusic-stream"
        const val HLS_PROXY_SCHEME = "limusic-hls"
    }
}
