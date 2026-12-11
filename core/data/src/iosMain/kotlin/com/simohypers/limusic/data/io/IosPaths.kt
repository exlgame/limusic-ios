package com.simohypers.limusic.data.io

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask

/**
 * The app's Documents directory, the iOS counterpart of Android's `filesDir`.
 *
 * Documents (rather than Library/Application Support) because downloads and exported files are
 * meant to outlive the app and be reachable from Files; everything the app keeps under it is
 * either user data or a cache it can rebuild.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun iosDocumentsDir(): String {
    val url =
        NSFileManager.defaultManager.URLForDirectory(
            directory = NSDocumentDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = true,
            error = null,
        )
    return requireNotNull(url?.path) { "No Documents directory on this device" }
}

/** Creates [dir] (and its parents) under Documents and returns its absolute path. */
@OptIn(ExperimentalForeignApi::class)
internal fun iosDirectory(name: String): String {
    val base = iosDocumentsDir()
    val path = if (name.isEmpty()) base else "$base/$name"
    NSFileManager.defaultManager.createDirectoryAtPath(
        path = path,
        withIntermediateDirectories = true,
        attributes = null,
        error = null,
    )
    return path
}

/** A `file://` URI or a plain path as a filesystem path. */
internal fun iosPathOf(uri: String): String =
    if (uri.startsWith("file:")) {
        NSURL(string = uri)?.path ?: uri.removePrefix("file://")
    } else {
        uri
    }
