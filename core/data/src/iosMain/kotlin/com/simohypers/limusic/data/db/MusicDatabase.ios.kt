package com.simohypers.limusic.data.db

import androidx.room.Room
import androidx.room.RoomDatabase
import com.simohypers.limusic.common.DB_NAME
import com.simohypers.limusic.data.io.iosDocumentsDir
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class)
actual fun getDatabaseBuilder(converters: Converters): RoomDatabase.Builder<MusicDatabase> =
    Room
        .databaseBuilder<MusicDatabase>(name = "${iosDocumentsDir()}/$DB_NAME")
        .applyLimusicMigrations(converters)

actual fun getDatabasePath(): String = "${iosDocumentsDir()}/$DB_NAME"
