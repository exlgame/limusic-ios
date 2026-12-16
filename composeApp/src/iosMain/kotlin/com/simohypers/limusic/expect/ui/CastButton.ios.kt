@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.simohypers.limusic.expect.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import com.simohypers.limusic.logger.Logger
import kotlinx.cinterop.readValue
import platform.AVKit.AVRoutePickerView
import platform.AVKit.AVRoutePickerViewDelegateProtocol
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIApplication
import platform.UIKit.UIButton
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventPrimaryActionTriggered
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIView
import platform.UIKit.UIWindow
import platform.darwin.NSObject

/**
 * System audio routing, not a Google Cast session: Apple's route picker hands the existing playback
 * session to AirPlay, Bluetooth, the speaker or a connected device. It must never replace the
 * player, the queue or the Now Playing command handlers, which is why this stays a plain UIView.
 *
 * The picker is present even with no receiver in range: discovery is the system's job, and the
 * popover lists routes as they appear.
 *
 * The visible glyph is rendered natively, but the tap is handled by Compose and opens a picker
 * parked in the key window. UIKit interop views inside a ModalBottomSheet did not receive taps on
 * device, while a picker added to the window presents from the window's root controller as AVKit
 * expects. Earlier route-picker exploration lives in the `extremofr4n/limusic-ios` fork.
 */
@Composable
actual fun PlatformCastButton(
    modifier: Modifier,
    tint: Color,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier =
            modifier
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = { showSystemRoutePicker() },
                ).semantics { contentDescription = "AirPlay" },
        contentAlignment = Alignment.Center,
    ) {
        UIKitView(
            factory = { createAudioRoutePicker(tint) },
            modifier = Modifier.fillMaxSize(),
            update = { it.tintColor = tint.routePickerColor() },
            // The native view is the glyph only. Touch belongs to the surrounding Compose button,
            // so no UIKit interop hit test is involved when the row sits in a sheet.
            properties =
                UIKitInteropProperties(
                    interactionMode = null,
                    isNativeAccessibilityEnabled = false,
                ),
        )
    }
}

/** True wherever the system picker can be presented, whether or not a route is in range. */
actual fun isPlatformCastAvailable(): Boolean = true

internal fun createAudioRoutePicker(tint: Color): AVRoutePickerView =
    AVRoutePickerView(frame = CGRectZero.readValue()).apply {
        prioritizesVideoDevices = false
        backgroundColor = UIColor.clearColor
        tintColor = tint.routePickerColor()
    }

internal fun Color.routePickerColor(): UIColor {
    // UIColor's RGB initializer reads sRGB components, including for cover-derived colours.
    val srgb = convert(ColorSpaces.Srgb)
    return UIColor(
        red = srgb.red.toDouble(),
        green = srgb.green.toDouble(),
        blue = srgb.blue.toDouble(),
        alpha = srgb.alpha.toDouble(),
    )
}

private const val TAG = "AirPlay"

/** One picker for the app lifetime, parked in the key window so AVKit can present from it. */
private var windowRoutePicker: AVRoutePickerView? = null

private val routePickerDelegate =
    object : NSObject(), AVRoutePickerViewDelegateProtocol {
        override fun routePickerViewWillBeginPresentingRoutes(routePickerView: AVRoutePickerView) {
            Logger.i(TAG, "route picker presenting")
        }

        override fun routePickerViewDidEndPresentingRoutes(routePickerView: AVRoutePickerView) {
            Logger.i(TAG, "route picker dismissed")
        }
    }

/** AVRoutePickerView has no public "open" call; its own button is tapped programmatically. */
internal fun showSystemRoutePicker() {
    val windows = UIApplication.sharedApplication.windows.filterIsInstance<UIWindow>()
    val window = windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull()
    if (window == null) {
        Logger.w(TAG, "route picker unavailable: no window")
        return
    }
    val picker =
        windowRoutePicker
            ?: AVRoutePickerView(frame = CGRectMake(0.0, 0.0, 1.0, 1.0)).apply {
                prioritizesVideoDevices = false
                backgroundColor = UIColor.clearColor
                alpha = 0.01
                delegate = routePickerDelegate
                windowRoutePicker = this
            }
    if (picker.superview !== window) {
        picker.removeFromSuperview()
        window.addSubview(picker)
    }
    window.layoutIfNeeded()
    picker.setNeedsLayout()
    picker.layoutIfNeeded()
    val button = findRoutePickerButton(picker)
    if (button == null) {
        Logger.w(TAG, "route picker unavailable: button not found")
    } else {
        Logger.i(TAG, "route picker requested")
        // AVKit registers the picker action on primaryActionTriggered; older builds could still
        // listen to touchUpInside, so send both in one dispatch without firing the handler twice.
        button.sendActionsForControlEvents(
            UIControlEventTouchUpInside or UIControlEventPrimaryActionTriggered,
        )
    }
}

private fun findRoutePickerButton(view: UIView): UIButton? {
    for (subview in view.subviews) {
        if (subview is UIButton) return subview
        if (subview is UIView) {
            val nested = findRoutePickerButton(subview)
            if (nested != null) return nested
        }
    }
    return null
}

/** iOS routes through the system picker; there is no receiver list for the app to draw. */
@Composable
actual fun rememberCastReceivers(discover: Boolean): CastReceivers =
    remember {
        CastReceivers(
            receivers = emptyList(),
            connect = {},
            disconnect = {},
        )
    }
