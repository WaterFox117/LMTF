package app.listentogether

import app.listentogether.core.net.MUSIC_USER_AGENT
import app.listentogether.core.plugin.AudioProcessor
import app.listentogether.core.player.AudioEngine
import app.listentogether.platform.DesktopAudioEngine
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress

/**
 * 音频引擎冒烟测试：验证解码、播放、暂停、恢复、跳转，以及插件 PCM 处理器。
 *
 * - 默认下载一段 15 秒 MP3；
 * - 传本地文件路径（如 `build/test.flac`）时，会在本地起一个临时 HTTP 服务把它喂给引擎，
 *   这样 FLAC 路径也能在没有网易云账号的情况下验证。
 *
 * 运行：`gradlew audioSmoke` 或 `gradlew audioSmoke -PaudioUrl=D:\path\to\test.flac`
 */
fun main(args: Array<String>) {
    val arg = args.firstOrNull() ?: "https://download.samplelib.com/mp3/sample-15s.mp3"
    val local = File(arg).takeIf { it.isFile }
    val server = local?.let { startLocalServer(it) }
    val url = if (local != null && server != null) {
        "http://127.0.0.1:${server.address.port}/${local.name}"
    } else {
        arg
    }
    val ext = local?.extension ?: "mp3"
    val cache = File("build/tmp/audio-smoke.$ext")
    cache.parentFile?.mkdirs()
    if (cache.exists()) cache.delete()

    val engine = DesktopAudioEngine()
    var started = false
    var ended = false
    var error: String? = null
    var maxPosition = 0L
    var processorOpen = false
    var processorCalls = 0
    var processorSamples = 0L
    var processorClosed = false

    // 插件 PCM 后处理：把音量减半并计数，验证解码 → 插件 → 声卡这条链
    engine.setAudioProcessors(
        listOf(object : AudioProcessor {
            override val name = "smoke-half-volume"
            override fun open(sampleRate: Int, channels: Int, bitsPerSample: Int): Boolean {
                processorOpen = true
                println("SMOKE processor open rate=$sampleRate ch=$channels bits=$bitsPerSample")
                return true
            }

            override fun process(pcm: ShortArray, frames: Int) {
                processorCalls++
                processorSamples += frames
                for (i in pcm.indices) pcm[i] = (pcm[i] / 2).toShort()
            }

            override fun close() {
                processorClosed = true
            }
        }),
    )

    engine.setListener(object : AudioEngine.Listener {
        override fun onStarted() {
            started = true
            println("SMOKE onStarted")
        }

        override fun onProgress(positionMs: Long, durationMs: Long) {
            if (positionMs > maxPosition) maxPosition = positionMs
            if (positionMs in 1000L..1100L || positionMs in 5000L..5100L) {
                println("SMOKE progress=$positionMs duration=$durationMs")
            }
        }

        override fun onBuffering(progress: Float) {
            if (progress > 0.99f) println("SMOKE buffered")
        }

        override fun onEnded() {
            ended = true
            println("SMOKE onEnded")
        }

        override fun onError(message: String) {
            error = message
            println("SMOKE error=$message")
        }

        override fun onPaused() = Unit
    })

    engine.setVolume(0.35f)
    engine.play(url, cache.absolutePath, mapOf("User-Agent" to MUSIC_USER_AGENT), 0L, true)

    val deadline = System.currentTimeMillis() + 30_000
    while (System.currentTimeMillis() < deadline && !started && error == null) {
        Thread.sleep(200)
    }
    Thread.sleep(1_200)
    println("SMOKE afterStart pos=${engine.currentPositionMs()} playing=${engine.isPlaying()}")

    engine.pause()
    Thread.sleep(500)
    val pausedAt = engine.currentPositionMs()
    engine.resume()
    Thread.sleep(900)
    println("SMOKE pauseAt=$pausedAt afterResume=${engine.currentPositionMs()}")

    // 跳转：FLAC 走 seektable，MP3 走帧扫描，这里记录耗时
    val seekStarted = System.currentTimeMillis()
    engine.seekTo(SEEK_TARGET_MS)
    Thread.sleep(1_600)
    val seekCost = System.currentTimeMillis() - seekStarted
    println("SMOKE afterSeek=${engine.currentPositionMs()} seekTarget=$SEEK_TARGET_MS costMs=$seekCost")

    println(
        "SMOKE processor open=$processorOpen calls=$processorCalls " +
            "frames=$processorSamples closed=$processorClosed",
    )

    val ok = started &&
        error == null &&
        maxPosition > 1_000L &&
        engine.currentPositionMs() > SEEK_TARGET_MS - 2_000L &&
        processorOpen && processorCalls > 0 && processorClosed
    engine.release()
    server?.stop(0)
    println("SMOKE result ok=$ok ended=$ended error=$error maxPos=$maxPosition")
    if (!ok) kotlin.system.exitProcess(1)
}

private const val SEEK_TARGET_MS = 8_000L

/** 把本地文件通过临时 HTTP 服务暴露给引擎（引擎只认 http/https 地址）。 */
private fun startLocalServer(file: File): HttpServer {
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/${file.name}") { exchange ->
        val bytes = file.readBytes()
        exchange.responseHeaders.add("Content-Type", contentMime(file.extension))
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
    server.start()
    println("SMOKE local server http://127.0.0.1:${server.address.port}/${file.name}")
    return server
}

private fun contentMime(ext: String): String = when (ext.lowercase()) {
    "flac" -> "audio/flac"
    "wav" -> "audio/wav"
    else -> "audio/mpeg"
}
