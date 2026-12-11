package com.simohypers.limusic.network

import io.ktor.client.HttpClient

/**
 * A bare Ktor client for the few UI-side loads that do not need the app's session (artwork tints,
 * the updater): Android uses CIO, iOS uses NSURLSession through Darwin.
 */
expect fun platformHttpClient(): HttpClient
