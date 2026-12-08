package app.listentogether

import app.listentogether.core.MusicSource
import app.listentogether.core.Track
import app.listentogether.core.net.Http
import app.listentogether.core.platform.createHttpClient
import app.listentogether.core.source.netease.NeteaseApi
import kotlinx.coroutines.runBlocking

/**
 * 诊断入口：gradlew neteaseProbe -Pcookie=... -Pid=...
 * 用和 App 完全相同的 Http/Ktor 客户端请求播放地址，把真实异常打出来。
 */
fun main(args: Array<String>) {
    val cookiePath = args.getOrNull(0).orEmpty()
    val trackId = args.getOrNull(1).orEmpty()
    val cookie = java.io.File(cookiePath).readText().trim()
    val api = NeteaseApi(Http(createHttpClient()))
    api.setCookie(cookie)
    println("cookieLen=${cookie.length} loggedIn=${api.loggedIn}")
    val track = Track(
        source = MusicSource.NETEASE,
        id = trackId,
        name = "probe",
        artists = "probe",
    )
    runBlocking {
        val options = runCatching { api.probeQualities(track) }.getOrNull().orEmpty()
        println("qualities=" + options.joinToString(",") { "${it.key}:${it.br}" })
        for (quality in listOf("lossless", "exhigh", "higher", "standard")) {
            try {
                val resolved = api.resolve(track, quality)
                println("quality=$quality trial=${resolved.trial} URL=${resolved.url}")
            } catch (e: Exception) {
                println("quality=$quality FAILED: ${e::class.simpleName}: ${e.message}")
            }
        }
    }
}
