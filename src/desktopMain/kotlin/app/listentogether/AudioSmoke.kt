package app.listentogether

import app.listentogether.core.player.AudioEngine
import app.listentogether.core.net.MUSIC_USER_AGENT
import app.listentogether.platform.DesktopAudioEngine
import java.io.File

/**
 * 音频引擎冒烟测试：下载一段公开的 15 秒 MP3，验证解码、播放、暂停、恢复和跳转。
 * 运行：gradlew audioSmoke
 */
fun main(args: Array<String>) {
    val url = args.firstOrNull() ?: "https://download.samplelib.com/mp3/sample-15s.mp3"
    val cache = File("build/tmp/audio-smoke.mp3")
    cache.parentFile?.mkdirs()
    if (cache.exists()) cache.delete()

    val engine = DesktopAudioEngine()
    var started = false
    var ended = false
    var error: String? = null
    var progress = 0L

    engine.setListener(object : AudioEngine.Listener {
        override fun onStarted() {
            started = true
            println("SMOKE onStarted")
        }

        override fun onProgress(positionMs: Long, durationMs: Long) {
            progress = positionMs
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

    engine.seekTo(8_000)
    Thread.sleep(1_600)
    println("SMOKE afterSeek=${engine.currentPositionMs()}")

    val ok = started && error == null && engine.currentPositionMs() > 8_000
    engine.release()
    println("SMOKE result ok=$ok ended=$ended error=$error")
    if (!ok) kotlin.system.exitProcess(1)
}
