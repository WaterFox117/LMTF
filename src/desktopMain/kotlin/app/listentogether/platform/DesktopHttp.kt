package app.listentogether.core.platform

import app.listentogether.platform.JvmHttpClient
import io.ktor.client.HttpClient

actual fun createHttpClient(): HttpClient = JvmHttpClient.create()
