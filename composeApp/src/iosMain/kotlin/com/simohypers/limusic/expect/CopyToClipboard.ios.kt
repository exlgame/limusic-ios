package com.simohypers.limusic.expect

import platform.UIKit.UIPasteboard

actual fun copyToClipboard(
    label: String,
    text: String,
) {
    // UIPasteboard has no label/description the way Android's ClipData does.
    UIPasteboard.generalPasteboard.string = text
}
