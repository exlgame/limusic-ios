package com.simohypers.limusic.data.mediaservice

import com.simohypers.limusic.common.OFFLINE_FILE_LIMIT
import com.simohypers.limusic.common.OFFLINE_FREE_RESERVE
import com.simohypers.limusic.common.canReserveOffline
import com.simohypers.limusic.common.isCompleteTransfer
import com.simohypers.limusic.common.isSafeOfflineId
import com.simohypers.limusic.common.parseContentRange
import com.simohypers.limusic.common.totalFromContentRange
import com.simohypers.limusic.common.withoutRangeParam
import com.simohypers.limusic.data.download.IosDownloads
import com.simohypers.limusic.domain.data.entities.DownloadState
import com.simohypers.limusic.domain.data.entities.SongEntity
import com.simohypers.limusic.domain.data.model.download.DownloadQueue
import com.simohypers.limusic.domain.data.player.PlaybackRefusals
import com.simohypers.limusic.domain.manager.DataStoreManager
import com.simohypers.limusic.domain.mediaservice.handler.DownloadHandler
import com.simohypers.limusic.domain.repository.SongRepository
import com.simohypers.limusic.domain.repository.StreamRepository
import com.simohypers.limusic.logger.Logger
import com.simohypers.limusic.logger.logSummary
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.readByteArray
import kotlin.concurrent.Volatile
import okio.FileSystem
import okio.HashingSink
import okio.Path.Companion.toPath
import okio.buffer
import okio.use

/**
 * Offline audio on iOS: resolve the same AAC stream the player uses, write it to
 * `Documents/downloads`, and mark the song row downloaded.
 *
 * The queue lives in this process. A track that was downloading when the app was killed comes back
 * as not downloaded at the next launch ([resumeLeftovers]); finished files are found again by
 * scanning the folder, so the database is never the only witness.
 */
internal class IosDownloadHandler(
    private val streamRepository: StreamRepository,
    private val songRepository: SongRepository,
    private val dataStoreManager: DataStoreManager,
) : DownloadHandler {
    private val _queue = MutableStateFlow(DownloadQueue())
    override val queue: StateFlow<DownloadQueue> = _queue.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val http = HttpClient(Darwin)
    private val mutex = Mutex()
    private val pending = ArrayDeque<SongEntity>()
    private var worker: Job? = null

    @Volatile private var paused = false
    @Volatile private var active = false

    /** [pending]`s size, readable without the lock; the queue counts it on every publish. */
    @Volatile private var queued = 0

    /** The track the worker is writing right now, so a removal leaves its open `.part` to the worker. */
    @Volatile private var activeId: String? = null

    /** Tracks removed while a download was running; the worker checks this before writing state. */
    private val cancelled = mutableSetOf<String>()

    override suspend fun downloadTracks(songs: List<SongEntity>): List<String> {
        if (songs.isEmpty()) return emptyList()
        // A playlist page may not have stored every song yet; the state lives on the row.
        songRepository.insertSongs(songs)
        val refused = mutableListOf<String>()
        val alreadyOnDisk = mutableListOf<String>()
        val wanted =
            songs
                .distinctBy { it.videoId }
                .filter { it.downloadState == DownloadState.STATE_NOT_DOWNLOADED }
                .filter { song ->
                    val reason = PlaybackRefusals.reasonFor(song.videoId)
                    when {
                        // The id becomes a file name; one that could escape the downloads folder is
                        // refused here rather than trusted by four different path builders.
                        !isSafeOfflineId(song.videoId) -> {
                            Logger.w("Download", "refusing unsafe id")
                            refused += song.videoId
                            false
                        }
                        song.videoId in PlaybackRefusals.refusedDownloads.value || reason != null -> {
                            refused += song.videoId
                            false
                        }
                        IosDownloads.fileFor(song.videoId) != null -> {
                            // The row missed the folder: repair it without fetching anything.
                            alreadyOnDisk += song.videoId
                            false
                        }
                        else -> true
                    }
                }
        if (alreadyOnDisk.isNotEmpty()) {
            songRepository.updateDownloadStates(alreadyOnDisk, DownloadState.STATE_DOWNLOADED)
        }
        if (wanted.isNotEmpty()) {
            songRepository.updateDownloadStates(wanted.map { it.videoId }, DownloadState.STATE_PREPARING)
            mutex.withLock {
                wanted.forEach { cancelled.remove(it.videoId) }
                pending.addAll(wanted)
                queued = pending.size
                if (worker == null) worker = scope.launch { runQueue() }
            }
            publishQueue()
        }
        return refused
    }

    override fun removeDownload(videoId: String) {
        scope.launch {
            mutex.withLock {
                cancelled += videoId
                pending.removeAll { it.videoId == videoId }
                queued = pending.size
                publishQueue()
            }
            IosDownloads.delete(videoId, includePartial = activeId != videoId)
            songRepository.updateDownloadState(videoId, DownloadState.STATE_NOT_DOWNLOADED)
        }
    }

    override suspend fun releaseDownloads(videoIds: List<String>) {
        if (videoIds.isEmpty()) return
        // The collection's own state must already be cleared: this is what keeps a shared track.
        val kept = songRepository.keptVideoIds()
        val released = videoIds.filterNot { it in kept }
        mutex.withLock {
            released.forEach { cancelled += it }
            pending.removeAll { it.videoId in released }
            queued = pending.size
            publishQueue()
        }
        released.forEach {
            IosDownloads.delete(it, includePartial = activeId != it)
            songRepository.updateDownloadState(it, DownloadState.STATE_NOT_DOWNLOADED)
        }
    }

    override fun removeAllDownloads() {
        scope.launch {
            mutex.withLock {
                pending.clear()
                queued = 0
                cancelled.clear()
                worker?.cancel()
                worker = null
                publishQueue()
            }
            IosDownloads.deleteAll()
            songRepository.forgetAllDownloads()
            _queue.value = DownloadQueue()
        }
    }

    override fun setPaused(paused: Boolean) {
        this.paused = paused
        _queue.update { it.copy(paused = paused) }
        if (!paused) {
            scope.launch {
                mutex.withLock {
                    if (worker == null && pending.isNotEmpty()) worker = scope.launch { runQueue() }
                }
            }
        }
    }

    override fun resumeLeftovers() {
        scope.launch {
            IosDownloads.cleanPartials()
            // Receipts are checked here and not on every play: a file that was truncated or
            // replaced is removed once, at launch, and its row goes back to not downloaded.
            val (completed, dropped) = IosDownloads.verifyAll()
            songRepository.reconcileDownloads(active = emptyList(), completed = completed)
            if (dropped.isNotEmpty()) {
                songRepository.updateDownloadStates(dropped, DownloadState.STATE_NOT_DOWNLOADED)
                Logger.w("Download", "${dropped.size} download(s) failed their receipt and were removed")
            }
            Logger.i("Download", "${completed.size} track(s) already on disk")
        }
    }

    private suspend fun runQueue() {
        while (true) {
            val song =
                mutex.withLock {
                    if (paused) {
                        worker = null
                        return@withLock null
                    }
                    val next = pending.removeFirstOrNull()
                    queued = pending.size
                    if (next == null) worker = null
                    next
                } ?: return
            downloadOne(song)
        }
    }

    private suspend fun downloadOne(song: SongEntity) {
        val videoId = song.videoId
        val wasCancelled = mutex.withLock { cancelled.remove(videoId) }
        if (wasCancelled) return

        activeId = videoId
        active = true
        publishQueue()
        songRepository.updateDownloadState(videoId, DownloadState.STATE_DOWNLOADING)
        try {
            val url =
                streamRepository
                    .getStream(dataStoreManager, videoId, isDownloading = true, isVideo = false)
                    .filterNotNull()
                    .lastOrNull()
            if (url == null) {
                throw IllegalStateException(PlaybackRefusals.reasonFor(videoId) ?: "no stream")
            }
            // getStream pins its URL to one byte window for ExoPlayer (`&range=0-<size>`, 10 MB when
            // the response carried no length). Drop that parameter and ask for bounded ranges
            // instead: googlevideo throttles an unbounded GET (or `&range=0-<length>`) to roughly
            // real time, while a bounded 4 MiB range comes back at full speed. The same fix lives
            // on Android in ChunkedDataSource.
            val downloadUrl = withoutRangeParam(url)
            val part = IosDownloads.partPath(videoId).toPath()
            var received = 0L
            var total = 0L
            var digest = ""
            // Both numbers are read before writing: the library ceiling and the free-space
            // reserve have to be decided on, not discovered when the disk fills.
            val used = IosDownloads.totalBytes()
            val free = IosDownloads.freeBytes()
            if (free < OFFLINE_FREE_RESERVE) throw IllegalStateException("storage: less than the reserve is free")
            // Hashing as the bytes go past costs nothing and is what the receipt records; one
            // sink stays open across every range so the hash covers the whole file in order.
            val hashing = HashingSink.sha256(FileSystem.SYSTEM.sink(part))
            val sink = hashing.buffer()
            try {
                var position = 0L
                var done = false
                while (!done) {
                    if (total > 0L && position >= total) {
                        done = true
                        break
                    }
                    val requestedEnd = position + DOWNLOAD_CHUNK_BYTES - 1L
                    val requestEnd = if (total > 0L) minOf(requestedEnd, total - 1L) else requestedEnd
                    http
                        .prepareGet(downloadUrl) {
                            header(HttpHeaders.UserAgent, DOWNLOAD_USER_AGENT)
                            header(HttpHeaders.Accept, "*/*")
                            header(HEADER_RANGE, "bytes=$position-$requestEnd")
                        }.execute { response ->
                            when (response.status.value) {
                                200 -> {
                                    // The server ignored Range and sent the whole file. Only safe
                                    // as the first response; anything later would duplicate bytes.
                                    if (position > 0L) {
                                        throw IllegalStateException("server ignored range at $position")
                                    }
                                    val declared = response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: 0L
                                    if (declared > 0L && !canReserveOffline(declared, used, free)) {
                                        throw IllegalStateException("storage: $declared bytes does not fit")
                                    }
                                    val channel = response.bodyAsChannel()
                                    var bodyBytes = 0L
                                    while (!channel.isClosedForRead) {
                                        val packet = channel.readRemaining(DOWNLOAD_BUFFER_BYTES)
                                        while (!packet.exhausted()) {
                                            val bytes = packet.readByteArray()
                                            bodyBytes += bytes.size
                                            received += bytes.size
                                            if (declared > 0L && received > declared) {
                                                throw IllegalStateException("stream longer than declared")
                                            } else if (declared <= 0L && received > OFFLINE_FILE_LIMIT) {
                                                throw IllegalStateException("stream exceeds the per-track limit")
                                            }
                                            sink.write(bytes)
                                            if (declared > 0L) {
                                                _queue.update { it.copy(progress = (received.toFloat() / declared).coerceIn(0f, 1f)) }
                                            }
                                        }
                                    }
                                    if (declared > 0L) {
                                        if (!isCompleteTransfer(declared, bodyBytes)) {
                                            throw IllegalStateException("truncated: $bodyBytes of $declared bytes")
                                        }
                                        total = declared
                                    } else {
                                        total = received
                                    }
                                    done = true
                                }
                                206 -> {
                                    val range =
                                        parseContentRange(response.headers[HEADER_CONTENT_RANGE])
                                            ?: throw IllegalStateException("invalid Content-Range")
                                    if (range.first != position) {
                                        throw IllegalStateException("range starts at ${range.first}, expected $position")
                                    }
                                    val rangeTotal = range.total
                                    if (rangeTotal != null) {
                                        if (total == 0L) {
                                            if (!canReserveOffline(rangeTotal, used, free)) {
                                                throw IllegalStateException("storage: $rangeTotal bytes does not fit")
                                            }
                                            total = rangeTotal
                                        } else if (rangeTotal != total) {
                                            throw IllegalStateException("total changed from $total to $rangeTotal")
                                        }
                                    }
                                    if (range.last > requestEnd) {
                                        throw IllegalStateException("range ends at ${range.last}, past requested $requestEnd")
                                    }
                                    val chunkBytes = range.last - range.first + 1L
                                    if (chunkBytes <= 0L || chunkBytes > DOWNLOAD_CHUNK_BYTES) {
                                        throw IllegalStateException("invalid range length $chunkBytes")
                                    }
                                    val channel = response.bodyAsChannel()
                                    var chunkRead = 0L
                                    while (!channel.isClosedForRead) {
                                        val packet = channel.readRemaining(DOWNLOAD_BUFFER_BYTES)
                                        while (!packet.exhausted()) {
                                            val bytes = packet.readByteArray()
                                            if (chunkRead + bytes.size > chunkBytes) {
                                                throw IllegalStateException("range longer than declared")
                                            }
                                            chunkRead += bytes.size
                                            received += bytes.size
                                            if (received > OFFLINE_FILE_LIMIT) {
                                                throw IllegalStateException("stream exceeds the per-track limit")
                                            }
                                            if (total > 0L && received > total) {
                                                throw IllegalStateException("stream longer than declared")
                                            }
                                            sink.write(bytes)
                                            if (total > 0L) {
                                                _queue.update { it.copy(progress = (received.toFloat() / total).coerceIn(0f, 1f)) }
                                            }
                                        }
                                    }
                                    if (chunkRead != chunkBytes) {
                                        throw IllegalStateException("range truncated: $chunkRead of $chunkBytes bytes")
                                    }
                                    position = range.last + 1L
                                    if (total > 0L && position >= total) done = true
                                }
                                416 -> {
                                    // Requesting past the end is how an unknown total finally
                                    // reveals itself: `Content-Range: bytes */<total>`.
                                    val headerTotal = totalFromContentRange(response.headers[HEADER_CONTENT_RANGE])
                                    if (headerTotal != null) {
                                        if (total == 0L) {
                                            if (!canReserveOffline(headerTotal, used, free)) {
                                                throw IllegalStateException("storage: $headerTotal bytes does not fit")
                                            }
                                            total = headerTotal
                                        }
                                        if (position == headerTotal) done = true else throw IllegalStateException("HTTP 416 at $position of $headerTotal")
                                    } else if (total > 0L && position == total) {
                                        done = true
                                    } else {
                                        throw IllegalStateException("HTTP 416 at $position")
                                    }
                                }
                                else -> throw IllegalStateException("HTTP ${response.status.value}")
                            }
                        }
                }
                sink.flush()
            } finally {
                sink.close()
            }
            digest = hashing.hash.hex()
            // A body that ends cleanly but early looks exactly like a finished download.
            if (total <= 0L || !isCompleteTransfer(total, received)) {
                throw IllegalStateException("truncated: $received of $total bytes")
            }
            if (received <= 0L) throw IllegalStateException("empty stream")

            IosDownloads.finish(videoId, received, digest)
            if (mutex.withLock { cancelled.remove(videoId) }) {
                IosDownloads.delete(videoId)
                songRepository.updateDownloadState(videoId, DownloadState.STATE_NOT_DOWNLOADED)
                return
            }
            songRepository.updateDownloadState(videoId, DownloadState.STATE_DOWNLOADED)
            _queue.update { it.copy(done = it.done + 1, progress = 0f) }
            Logger.i("Download", "saved $videoId, ${received / 1024} KB, sha256 ${digest.take(12)}")
        } catch (c: CancellationException) {
            runCatching { FileSystem.SYSTEM.delete(IosDownloads.partPath(videoId).toPath(), mustExist = false) }
            throw c
        } catch (t: Throwable) {
            IosDownloads.delete(videoId)
            songRepository.updateDownloadState(videoId, DownloadState.STATE_NOT_DOWNLOADED)
            val reason = PlaybackRefusals.reasonFor(videoId)
            if (reason != null) PlaybackRefusals.rememberDownloadRefusals(listOf(videoId))
            _queue.update { it.copy(failed = it.failed + 1, progress = 0f) }
            Logger.e("Download", "failed for $videoId: ${t.logSummary()}")
        } finally {
            activeId = null
            active = false
            publishQueue()
        }
    }

    private fun publishQueue() {
        _queue.update {
            it.copy(
                remaining = queued + if (active) 1 else 0,
                paused = paused,
            )
        }
    }

    private companion object {
        const val DOWNLOAD_BUFFER_BYTES = 64L * 1024L
        const val DOWNLOAD_CHUNK_BYTES = 4L * 1024L * 1024L
        const val HEADER_RANGE = "Range"
        const val HEADER_CONTENT_RANGE = "Content-Range"
        const val DOWNLOAD_USER_AGENT =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) " +
                "AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
    }
}
