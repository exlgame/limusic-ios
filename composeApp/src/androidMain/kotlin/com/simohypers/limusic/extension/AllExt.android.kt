package com.simohypers.limusic.extension

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The backup archive is a plain zip of the app's files, which `java.util.zip` reads and writes
 * without pulling in a library. Only the Android backup/restore paths use these, so they live
 * here rather than in common code.
 */
fun InputStream.zipInputStream(): ZipInputStream = ZipInputStream(this)

fun OutputStream.zipOutputStream(): ZipOutputStream = ZipOutputStream(this)

/** The total size of [dir] and everything under it, for the Settings storage breakdown. */
fun getSizeOfFile(dir: File): Long {
    var dirSize: Long = 0
    dir.listFiles()?.forEach { f ->
        dirSize += f.length()
        if (f.isDirectory) {
            dirSize += getSizeOfFile(f)
        }
    }
    return dirSize
}
