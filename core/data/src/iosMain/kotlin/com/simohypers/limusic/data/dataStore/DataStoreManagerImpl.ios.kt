package com.simohypers.limusic.data.dataStore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.simohypers.limusic.common.SETTINGS_FILENAME
import com.simohypers.limusic.data.io.iosDirectory
import createDataStore

actual fun createDataStoreInstance(): DataStore<Preferences> {
    val dir = iosDirectory("datastore")
    return createDataStore(
        producePath = { "$dir/$SETTINGS_FILENAME.preferences_pb" },
    )
}
