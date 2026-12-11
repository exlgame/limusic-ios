package com.simohypers.limusic.expect.ui

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.unit.IntSize
import coil3.Image
import coil3.toBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage

actual fun ImageBitmap.toByteArray(): ByteArray? =
    SkiaImage
        .makeFromBitmap(asSkiaBitmap())
        .encodeToData(EncodedImageFormat.JPEG, 100)
        ?.bytes

actual fun ImageBitmap.toPngByteArray(): ByteArray? =
    SkiaImage
        .makeFromBitmap(asSkiaBitmap())
        .encodeToData(EncodedImageFormat.PNG, 100)
        ?.bytes

actual fun Image.toImageBitmap(): ImageBitmap = toBitmap().asComposeImageBitmap()

/**
 * iOS bitmaps are CPU-side (Coil on Skiko never hands back a GPU-backed bitmap), so this only has
 * to resize. Built through the common canvas so it behaves like every other platform.
 */
actual fun ImageBitmap.toReadableBitmap(
    width: Int,
    height: Int,
): ImageBitmap {
    val resized = ImageBitmap(width, height)
    Canvas(resized).drawImageRect(
        image = this,
        dstSize = IntSize(width, height),
        paint = Paint(),
    )
    return resized
}
