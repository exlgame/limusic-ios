package com.simohypers.limusic.expect

import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication

actual fun openUrl(url: String) {
    val nsUrl = NSURL.URLWithString(url) ?: return
    UIApplication.sharedApplication.openURL(
        url = nsUrl,
        options = emptyMap<Any?, Any>(),
        completionHandler = null,
    )
}

actual fun shareUrl(
    title: String,
    url: String,
) {
    val nsUrl = NSURL.URLWithString(url) ?: return
    present(UIActivityViewController(activityItems = listOf(nsUrl), applicationActivities = null))
}
