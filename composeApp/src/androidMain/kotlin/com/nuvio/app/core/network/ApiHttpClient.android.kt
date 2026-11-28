package com.nuvio.app.core.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool

internal actual fun createApiHttpClient(
    connectionPoolKeepAliveSeconds: Long?,
): HttpClient = HttpClient(OkHttp) {
    followRedirects = false
    expectSuccess = false
    install(HttpTimeout) {
        requestTimeoutMillis = 30_000
        connectTimeoutMillis = 15_000
        socketTimeoutMillis = 30_000
    }
    engine {
        config {
            followRedirects(false)
            followSslRedirects(false)
            retryOnConnectionFailure(false)
            if (connectionPoolKeepAliveSeconds != null) {
                connectionPool(
                    ConnectionPool(5, connectionPoolKeepAliveSeconds, TimeUnit.SECONDS),
                )
            }
        }
        addInterceptor(NetworkErrorInterceptor())
    }
}
