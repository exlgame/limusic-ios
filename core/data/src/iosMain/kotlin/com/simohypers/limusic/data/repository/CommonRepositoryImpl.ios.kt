package com.simohypers.limusic.data.repository

import com.simohypers.limusic.domain.data.model.cookie.CookieItem

/**
 * iOS apps cannot read another app's cookie store or set a process-wide proxy authenticator.
 * The user's YouTube session travels as the app's own cookie header; an imported browser cookie
 * database is an Android/desktop convenience with no iOS equivalent.
 */
actual fun setProxyAuthenticator(
    username: String,
    password: String,
) = Unit

actual fun clearProxyAuthenticator() = Unit

actual fun getCookies(
    url: String,
    packageName: String,
): CookieItem = CookieItem(url, emptyList())
