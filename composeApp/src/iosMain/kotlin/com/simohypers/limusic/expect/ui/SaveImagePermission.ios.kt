package com.simohypers.limusic.expect.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** Writing to the photo library asks for permission itself, so nothing needs gating here. */
@Composable
actual fun rememberSaveImagePermission(onResult: (granted: Boolean) -> Unit): SaveImagePermissionRequester {
    val currentOnResult by rememberUpdatedState(onResult)
    return remember {
        object : SaveImagePermissionRequester {
            override fun requestIfNeeded() = currentOnResult(true)
        }
    }
}
