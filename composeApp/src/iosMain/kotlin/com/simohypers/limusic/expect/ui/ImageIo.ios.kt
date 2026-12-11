package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.decodeToImageBitmap
import com.simohypers.limusic.expect.documentsDirectory
import com.simohypers.limusic.expect.safeFileName
import com.simohypers.limusic.logger.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toPath

private const val TAG = "ImageIo"
private const val COVER_DIR = "playlist_covers"

actual fun decodeImageBitmap(bytes: ByteArray): ImageBitmap? =
    runCatching {
        bytes.decodeToImageBitmap()
    }.onFailure { Logger.w(TAG, "Could not decode image: ${it.message}") }.getOrNull()

actual suspend fun persistPickedImage(
    bytes: ByteArray,
    fileName: String,
): String? =
    withContext(Dispatchers.Default) {
        // A plain sandbox path, which `readLocalImageBytes` accepts as well as a `file:` URL.
        runCatching {
            val dir = documentsDirectory()
            val path = "$dir/$COVER_DIR/${safeFileName(fileName)}"
            FileSystem.SYSTEM.createDirectories("$dir/$COVER_DIR".toPath())
            FileSystem.SYSTEM.write(path.toPath()) { write(bytes) }
            path
        }.onFailure { Logger.w(TAG, "Could not persist image: ${it.message}") }.getOrNull()
    }
