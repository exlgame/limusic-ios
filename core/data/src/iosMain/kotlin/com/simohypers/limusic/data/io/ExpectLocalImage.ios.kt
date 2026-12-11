package com.simohypers.limusic.data.io

import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath

/**
 * iOS hands back a `file://` URL from the document picker; read it through the same okio
 * filesystem the rest of the data layer uses so a revoked or missing file fails the same way.
 */
actual suspend fun readLocalImageBytes(uri: String): ByteArray? =
    withContext(Dispatchers.IO) {
        runCatching {
            fileSystem().read(iosPathOf(uri).toPath()) { readByteArray() }
        }.onFailure {
            Logger.w("LocalImage", "Could not read $uri: ${it.message}")
        }.getOrNull()
    }
