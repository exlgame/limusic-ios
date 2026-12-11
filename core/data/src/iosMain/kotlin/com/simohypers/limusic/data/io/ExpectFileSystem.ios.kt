package com.simohypers.limusic.data.io

import okio.FileSystem

actual fun fileSystem(): FileSystem = FileSystem.SYSTEM

actual fun fileDir(): String = iosDirectory("")
