@file:OptIn(ExperimentalForeignApi::class)

package com.simohypers.limusic.expect

import com.simohypers.limusic.logger.Logger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Photos.PHAssetChangeRequest
import platform.Photos.PHPhotoLibrary
import platform.UIKit.UIActivityViewController
import kotlin.coroutines.resume

private const val TAG = "ShareImage"

actual suspend fun saveImageToDevice(
    bytes: ByteArray,
    fileName: String,
): Boolean =
    withContext(Dispatchers.Main) {
        val image = bytes.toUIImage() ?: return@withContext false
        suspendCancellableCoroutine { continuation ->
            PHPhotoLibrary.sharedPhotoLibrary().performChanges(
                changeBlock = {
                    PHAssetChangeRequest.creationRequestForAssetFromImage(image)
                    Unit
                },
                completionHandler = { success, error ->
                    if (!success) Logger.e(TAG, "Could not save $fileName: ${error?.localizedDescription}")
                    if (continuation.isActive) continuation.resume(success)
                },
            )
        }
    }

actual suspend fun shareImage(
    bytes: ByteArray,
    fileName: String,
    chooserTitle: String,
    mimeType: String,
): Boolean =
    withContext(Dispatchers.Main) {
        val url = writeSharedFile(bytes, fileName) ?: return@withContext false
        runCatching {
            present(UIActivityViewController(activityItems = listOf(url), applicationActivities = null))
            true
        }.getOrElse { error ->
            Logger.e(TAG, "Could not share $fileName: ${error.message}")
            false
        }
    }
