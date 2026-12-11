package com.simohypers.limusic.expect

import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortrait
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import platform.UIKit.UIWindow

actual fun currentOrientation(): Orientation =
    when (
        UIApplication.sharedApplication.windows
            .mapNotNull { it as? UIWindow }
            .firstOrNull()
            ?.windowScene
            ?.interfaceOrientation
    ) {
        UIInterfaceOrientationPortrait, UIInterfaceOrientationPortraitUpsideDown -> Orientation.PORTRAIT
        UIInterfaceOrientationLandscapeLeft, UIInterfaceOrientationLandscapeRight -> Orientation.LANDSCAPE
        else -> Orientation.UNSPECIFIED
    }
