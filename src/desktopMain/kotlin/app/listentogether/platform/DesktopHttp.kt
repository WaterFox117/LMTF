package app.listentogether.core.platform

import app.listentogether.core.platform.createHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout

actual fun createHttpClient(): HttpClient = HttpClient(CIO) {
    expectSuccess = false
    followRedirects = true
    install(HttpTimeout) {
        requestTimeoutMillis = 35_000
        connectTimeoutMillis = 15_000
        socketTimeoutMillis = 35_000
    }
    engine {
        requestTimeout = 0
    }
}
