package com.simohypers.limusic.kotlinytmusicscraper.extractor

import com.simohypers.limusic.kotlinytmusicscraper.cipher.FaradayCipherEngine
import com.simohypers.limusic.ktorext.getEngine
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers

/**
 * The extractor on iOS.
 *
 * What works: the cipher engine. [FaradayCipherEngine] is deliberately platform-agnostic and
 * QuickJS ships Apple klibs, so signature and `n` challenges are solved on the device exactly as
 * on Android — same remote player tables, same solver, same `getEngine()`.
 *
 * What is deliberately absent for now:
 *
 *  - **Live HLS** — the Android implementation wraps PipePipe and BravePipe, two JVM libraries
 *    with no iOS build. [liveHlsUrl] answers null, which the player already treats as "no live
 *    stream"; live radio just falls back to the normal chain.
 *  - **BotGuard / PO token** — minting it needs the BotGuard VM inside a web view. [webPoTokens]
 *    answers null and [webPoTokenRefused] does nothing. This is the first thing to fill in on
 *    device: some videos may answer 403 without a `pot`, in which case a `WKWebView` host lands
 *    here (see the Phase 1 checklist in IOS-PORT.md).
 *  - **Player-id persistence** — Android keeps the last good player id in `cacheDir`. The engine
 *    works without it (it re-reads `iframe_api` each launch); an iOS cache path can be wired once
 *    the data layer owns a cache directory.
 *
 * The dispatcher is single-threaded because a QuickJS runtime is not thread-safe, and
 * `limitedParallelism(1)` is the multiplatform equivalent of Android's single-thread executor.
 * KNOWN RISK to validate on device: Android sizes that thread to 32 MB because the n-transform
 * recurses on the native stack; Kotlin/Native workers cannot be sized from common code, so if a
 * long player script crashes here, this is the line to revisit.
 */
actual class Extractor {
    private val jsThread = Dispatchers.Default.limitedParallelism(1)

    private val engine: FaradayCipherEngine by lazy {
        FaradayCipherEngine(
            httpClient = HttpClient(getEngine()),
            jsThread = jsThread,
        )
    }

    actual fun init() = Unit

    actual fun logIn(cookie: String?) = Unit

    actual val cipher: FaradayCipherEngine get() = engine

    actual suspend fun webPoTokens(
        videoId: String,
        visitorData: String,
    ): WebPoTokens? = null

    actual fun webPoTokenRefused() = Unit

    actual fun liveHlsUrl(videoId: String): String? = null
}
