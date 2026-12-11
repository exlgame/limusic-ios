package com.simohypers.limusic.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import com.simohypers.limusic.common.DB_NAME
import org.koin.mp.KoinPlatform.getKoin
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class)
actual fun getDatabaseBuilder(converters: Converters): RoomDatabase.Builder<MusicDatabase> =
    Room
        .databaseBuilder(getKoin().get<Context>(), MusicDatabase::class.java, DB_NAME)
        .applyLimusicMigrations(converters)

actual fun getDatabasePath(): String = getKoin().get<Context>().getDatabasePath(DB_NAME).path
