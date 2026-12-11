package com.simohypers.limusic.ktorext

import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.darwin.Darwin

/**
 * NSURLSession under every Ktor client on iOS, the counterpart of Android's pooled OkHttp.
 *
 * Android shares one connection pool so a network switch can drop it in one call
 * (`dropIdleConnections`). Darwin keeps its own session cache; the iOS port will add its equivalent
 * when the connectivity watcher lands, since NSURLSessionConfiguration has no pool handle to evict.
 */
actual fun getEngine(): HttpClientEngineFactory<HttpClientEngineConfig> = Darwin
