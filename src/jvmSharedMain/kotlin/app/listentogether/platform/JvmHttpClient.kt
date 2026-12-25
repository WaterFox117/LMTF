package app.listentogether.platform

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.websocket.WebSockets

/**
 * Ktor CIO 客户端：桌面和 Android 共用。
 *
 * CIO 是纯 JVM 引擎，不依赖 OkHttp；Android 上同样可用，所以没必要为手机端换一套网络栈。
 */
object JvmHttpClient {
    fun create(): HttpClient = HttpClient(CIO) {
        expectSuccess = false
        followRedirects = true
        install(HttpTimeout) {
            requestTimeoutMillis = 35_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 35_000
        }
        install(WebSockets)
        engine {
            requestTimeout = 0
        }
    }
}
