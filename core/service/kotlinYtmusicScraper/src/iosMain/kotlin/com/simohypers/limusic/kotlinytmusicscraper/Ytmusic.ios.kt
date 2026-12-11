package com.simohypers.limusic.kotlinytmusicscraper

import platform.Foundation.NSLocale
import platform.Foundation.countryCode
import platform.Foundation.currentLocale
import platform.Foundation.languageCode

/**
 * Locale as the device reports it, the iOS counterpart of `Locale.getDefault()` on Android.
 *
 * YouTube's InnerTube context wants an ISO country and language; the nullable Objective-C
 * properties become the same defaults the rest of the app already assumes when a device reports
 * nothing.
 */
actual fun getCountry(): String = NSLocale.currentLocale.countryCode ?: "US"

actual fun getLanguage(): String = NSLocale.currentLocale.languageCode ?: "en"
