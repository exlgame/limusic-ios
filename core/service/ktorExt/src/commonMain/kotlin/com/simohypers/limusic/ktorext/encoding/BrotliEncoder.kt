package com.simohypers.limusic.ktorext.encoding

import io.ktor.client.plugins.compression.ContentEncodingConfig

/**
 * Registers Brotli for the client's `ContentEncoding` plugin, where the platform needs it.
 *
 * Android has no Brotli in the OS, so it registers the bundled decoder (see
 * `BrotliEncoder.android.kt`). Apple's URL loading system negotiates and decompresses `br` on its
 * own, so the iOS actual registers nothing: adding a decoder there would run it on a body
 * NSURLSession has already decoded.
 */
expect fun ContentEncodingConfig.brotli(quality: Float? = null)
