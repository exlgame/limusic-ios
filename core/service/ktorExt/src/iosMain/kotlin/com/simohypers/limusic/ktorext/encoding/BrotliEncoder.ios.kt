package com.simohypers.limusic.ktorext.encoding

import io.ktor.client.plugins.compression.ContentEncodingConfig

/**
 * No-op on Apple platforms.
 *
 * The iOS engine is NSURLSession, and the URL loading system advertises and decodes `br` itself.
 * Registering a second decoder here would decompress a body that has already been decompressed.
 * What is left to verify on a device: that the server still answers with a body Ktor can read when
 * the ContentEncoding plugin also advertises `gzip` (see the Phase 1 checklist in IOS-PORT.md).
 */
@Suppress("UNUSED_PARAMETER")
actual fun ContentEncodingConfig.brotli(quality: Float?) {
}
