package app.listentogether.core.platform

import io.ktor.client.HttpClient

expect fun createHttpClient(): HttpClient

expect object Platform {
    fun openUrl(url: String)
    fun localIpAddress(): String?
    suspend fun publicIpAddress(): String?
    fun nowEpochMs(): Long
}
