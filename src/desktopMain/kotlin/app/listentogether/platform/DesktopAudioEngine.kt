package app.listentogether.platform

import app.listentogether.core.Log
import app.listentogether.core.MusicException
import app.listentogether.core.net.MUSIC_USER_AGENT
import app.listentogether.core.player.AudioDevice
import app.listentogether.core.player.AudioEngine
import com.synthbot.jasiohost.AsioDriver
import javazoom.jl.decoder.Bitstream
import javazoom.jl.decoder.Decoder
import javazoom.jl.decoder.SampleBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicLong
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.FloatControl
import javax.sound.sampled.SourceDataLine
import kotlin.math.log10
import kotlin.math.pow

/**
 * 桌面音频引擎：先缓存 MP3 到本地，再用 JLayer 解码，写入 Java Sound。
 * 缓存带来可靠的暂停/跳转，也能让一起听在弱网下更稳。
 */
class DesktopAudioEngine : AudioEngine {

    private companion object {
        /** 开播前预滚的时长：先往声卡缓冲里写这么多再 start（foobar 的 prerollMS 思路）。 */
        const val PREROLL_SECONDS = 0.2f

        /** 边下边播时，攒到这么多字节就开播（320kbps 大约 3 秒的音频）。 */
        const val START_BYTES = 192L * 1024L

        /** 小于这个大小的文件不当成完整缓存，继续下载。 */
        const val CACHE_MIN_BYTES = 32L * 1024L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listener: AudioEngine.Listener? = null
    private var loadJob: Job? = null
    private var thread: PlaybackThread? = null
    private var streamLine: SourceDataLine? = null
    /** 每次 stop/play 原子递增；所有旧下载任务与旧播放线程回调必须核对会话号，杜绝切歌残留串台。 */
    private val playSession = AtomicLong(0L)

    private fun isCurrentSession(session: Long): Boolean = playSession.get() == session

    private fun emitBuffering(session: Long, progress: Float) {
        if (isCurrentSession(session)) listener?.onBuffering(progress)
    }

    private fun emitStarted(session: Long) {
        if (isCurrentSession(session)) listener?.onStarted()
    }

    private fun emitProgress(session: Long, positionMs: Long, durationMs: Long) {
        if (isCurrentSession(session)) listener?.onProgress(positionMs, durationMs)
    }

    private fun emitEnded(session: Long) {
        if (isCurrentSession(session)) listener?.onEnded()
    }

    private fun emitError(session: Long, message: String) {
        if (isCurrentSession(session)) listener?.onError(message)
    }

    @Volatile
    private var volume: Float = 0.8f

    @Volatile
    private var outputDeviceId: String = ""

    @Volatile
    private var bluetoothWakeupEnabled: Boolean = true

    /** 上一次实际向声卡输出音频的时间戳；空闲超过 1.2s 再起播/恢复时先送一段静音唤醒蓝牙耳机。 */
    @Volatile
    private var lastAudioActiveMs: Long = 0L

    override fun setListener(listener: AudioEngine.Listener?) {
        this.listener = listener
    }

    override fun play(
        url: String,
        cachePath: String,
        headers: Map<String, String>,
        startMs: Long,
        autoPlay: Boolean,
    ) {
        stopInternal()
        val session = playSession.incrementAndGet()
        emitBuffering(session, 0f)
        loadJob = scope.launch {
            try {
                val target = File(cachePath)
                target.parentFile?.mkdirs()

                // 1) 已经有完整缓存：直接播，零等待
                if (target.isFile && target.length() > CACHE_MIN_BYTES) {
                    val duration = probeDuration(target)
                    emitBuffering(session, 1f)
                    if (!isActive || !isCurrentSession(session)) return@launch
                    val player = PlaybackThread(session, target, startMs, autoPlay, duration)
                    thread = player
                    streamLine = null
                    player.start()
                    return@launch
                }

                // 2) 边下边播：先下到 .part，读到足够数据就开声，剩下的边放边下
                // part 名字带纳秒：同一台机器上开两个实例（一起听本机双开测试）会写同一个缓存路径，
                // 共用同一个 .part 会互相截断，表现就是「一直缓冲、没有声音」。
                val part = File("$cachePath.${System.nanoTime()}.part")
                part.parentFile?.mkdirs()
                // 顺手清掉上次崩溃留下的旧 part（2 小时前的才算陈旧）
                runCatching {
                    val now = System.currentTimeMillis()
                    part.parentFile?.listFiles { f ->
                        f.name.startsWith(target.name + ".") && f.name.endsWith(".part")
                    }?.forEach { stale -> if (now - stale.lastModified() > 2 * 3600_000L) stale.delete() }
                }
                part.createNewFile()
                val source = GrowingSource(part)
                val downloader = launch {
                    downloadInto(url, part, headers, source) { progress ->
                        source.reportProgress(progress) { p -> emitBuffering(session, p) }
                    }
                }

                source.awaitBytes(START_BYTES, 15_000)
                if (!isActive || !isCurrentSession(session)) return@launch
                if (source.bytes() <= 0L) {
                    val cause = source.error()
                    throw MusicException(cause?.message ?: "音频缓冲超时，请检查网络")
                }
                // 平台偶尔返回网页/JSON 或非 MP3/FLAC 容器（如 M4A ftyp）：先看文件头，别让解码器卡死
                val head = part.inputStream().use { stream ->
                    val bytes = ByteArray(12)
                    val n = stream.read(bytes)
                    if (n <= 0) ByteArray(0) else bytes.copyOf(n)
                }
                if (head.isNotEmpty() && (head[0] == '<'.code.toByte() || head[0] == '{'.code.toByte())) {
                    throw MusicException("该歌曲暂无版权，暂时无法播放。")
                }
                if (head.size >= 8 && String(head, 4, 4, Charsets.US_ASCII) == "ftyp") {
                    throw MusicException("音频格式暂不支持（M4A），正在尝试切换音质")
                }

                // 时长先不探测：探测要读到文件尾，等于又回到「等下完」。进度按已播采样算，时长用元数据里的。
                Log.i("audio.stream start bytes=${source.bytes()} file=${part.name}")
                if (!isActive || !isCurrentSession(session)) return@launch
                val player = PlaybackThread(session, part, startMs, autoPlay, 0L, source)
                thread = player
                streamLine = null
                player.start()

                downloader.join()
                val failure = source.error()
                if (failure != null) {
                    Log.e("audio.stream 下载中断", failure)
                    if (!source.playbackStarted && isActive && isCurrentSession(session)) {
                        player.shutdown()
                        emitError(session, friendlyError(failure as? Exception ?: MusicException(failure.message ?: "音频下载失败")))
                    }
                } else {
                    // 下载已经 100% 完成，如果播放线程仍未出声，最多等 6 秒兜底，避免界面永远卡在「缓冲中 99%」
                    if (!source.playbackStarted && isActive && isCurrentSession(session)) {
                        val deadline = System.currentTimeMillis() + 6_000L
                        while (!source.playbackStarted && player.isAlive && isActive && isCurrentSession(session) && System.currentTimeMillis() < deadline) {
                            kotlinx.coroutines.delay(100)
                        }
                        if (!source.playbackStarted && isActive && isCurrentSession(session)) {
                            Log.e("audio.stream 下载完成但解码超时 file=${part.name}")
                            player.shutdown()
                            runCatching { part.delete() }
                            emitError(session, "音频解码超时，正在尝试重新获取音源")
                            return@launch
                        }
                    }
                    if (part.length() > CACHE_MIN_BYTES && source.playbackStarted) {
                        // 3) 确认能正常出声后再落成正式缓存：先写 tmp 再原子替换，避免坏文件被永久缓存
                        runCatching {
                            val tmp = File("$cachePath.tmp")
                            part.copyTo(tmp, overwrite = true)
                            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                        }.onFailure { Log.e("audio.cache 写入失败", it) }
                        runCatching { part.delete() }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isActive && isCurrentSession(session)) emitError(session, friendlyError(e))
            }
        }
    }

    override fun pause() {
        thread?.pause()
        runCatching { streamLine?.stop() }
    }

    override fun resume() {
        thread?.resumePlayback()
    }

    override fun seekTo(positionMs: Long) {
        thread?.seekTo(positionMs)
    }

    override fun stop() {
        stopInternal()
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        thread?.applyVolume(this.volume)
    }

    override fun release() {
        stopInternal()
        scope.coroutineContext[Job]?.cancel()
    }

    override fun outputDevices(): List<AudioDevice> {
        val result = mutableListOf(AudioDevice("", "系统默认（跟随 Windows）", isDefault = true))
        val formats = listOf(
            AudioFormat(48000f, 16, 2, true, false),
            AudioFormat(44100f, 16, 2, true, false),
        )
        runCatching {
            for (info in AudioSystem.getMixerInfo()) {
                val mixer = runCatching { AudioSystem.getMixer(info) }.getOrNull() ?: continue
                if (mixer.sourceLineInfo.isEmpty()) continue
                // 只保留当前真的能打开的设备；Windows 里“已禁用”的声卡/虚拟设备不会被列出。
                val available = formats.any { format ->
                    runCatching {
                        val line = AudioSystem.getSourceDataLine(format, info)
                        line.open(format, 1024)
                        line.close()
                        true
                    }.getOrDefault(false)
                }
                if (!available) continue
                if (result.none { it.id == info.name }) {
                    result += AudioDevice(info.name, info.name)
                }
            }
        }
        runCatching {
            AsioDriver.getDriverNames().forEach { name ->
                val id = "asio:$name"
                if (result.none { it.id == id }) {
                    result += AudioDevice(id, "ASIO：$name")
                }
            }
        }.onFailure { Log.i("asio 设备枚举不可用：${it.message}") }
        return result
    }

    override val supportsExclusive: Boolean = true

    override fun setOutputDevice(deviceId: String) {
        outputDeviceId = deviceId
    }

    @Volatile
    private var audioProcessors: List<app.listentogether.core.plugin.AudioProcessor> = emptyList()

    override fun setAudioProcessors(processors: List<app.listentogether.core.plugin.AudioProcessor>) {
        audioProcessors = processors
    }

    override fun setBluetoothWakeupEnabled(enabled: Boolean) {
        bluetoothWakeupEnabled = enabled
    }

    private fun openLine(format: AudioFormat): SourceDataLine {
        val id = outputDeviceId
        if (id.startsWith("asio:")) {
            return AsioSourceLine(id.removePrefix("asio:"))
        }
        if (id.isNotBlank()) {
            val info = AudioSystem.getMixerInfo().firstOrNull { it.name == id }
            if (info != null) {
                val line = runCatching { AudioSystem.getSourceDataLine(format, info) }.getOrNull()
                if (line != null) return line
            }
        }
        return AudioSystem.getSourceDataLine(format)
    }

    override fun currentPositionMs(): Long = thread?.positionMs ?: 0L

    override fun isPlaying(): Boolean = thread?.playing == true

    private fun stopInternal() {
        // 先递增会话号，确保任何尚未退出循环的旧线程和在途下载立刻失声，不再上报回调。
        playSession.incrementAndGet()
        loadJob?.cancel()
        loadJob = null
        val player = thread
        thread = null
        player?.shutdown()
        runCatching { streamLine?.close() }
        streamLine = null
    }

    private fun friendlyError(e: Exception): String {
        val msg = e.message ?: e::class.simpleName ?: "播放失败"
        return when {
            msg.contains("HTTP 404") || msg.contains("HTTP 403") ->
                "无法获取音频（可能需要登录，或该歌曲没有版权）"
            msg.contains("text/html") -> "平台返回了网页而不是音频，请重新登录后再试"
            else -> msg
        }
    }

    // ------------------------------------------------------------ 下载缓存

    /**
     * 把音频写进 [part]，边写边通知 [source]。
     * 与旧实现「下完再返回」不同：播放线程同时从同一个文件读，所以缓冲一点就能出声。
     */
    private suspend fun downloadInto(
        url: String,
        part: File,
        headers: Map<String, String>,
        source: GrowingSource,
        onProgress: (Float) -> Unit,
    ) {
        var current = url
        var hop = 0
        // 网易云给的 CDN 地址经常是明文 http://m701.music.126.net/...：
        // 明文下载会被某些网络/安全软件塞进 HTML 提示页，能走 https 就走 https。
        if (current.startsWith("http://") && current.contains(".music.126.net")) {
            current = "https://" + current.removePrefix("http://")
        }
        try {
            while (true) {
                val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    // 网易云外链是 302 跳到 http CDN，JDK 默认不会跟随 https→http 的降级跳转，
                    // 所以这里手动跟跳（同 DangoMusic 的做法），并只对官方域名带 Cookie/Referer。
                    instanceFollowRedirects = false
                    connectTimeout = 15_000
                    readTimeout = 45_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", MUSIC_USER_AGENT)
                    // HttpURLConnection 默认的 Accept 是 text/html, image/gif...，
                    // 个别 CDN 边缘会照着它回一个 HTML 页面（表现就是「平台返回了网页」），必须固定成 */*
                    setRequestProperty("Accept", "*/*")
                    setRequestProperty("Accept-Encoding", "identity")
                    headersFor(current, headers).forEach { (k, v) -> setRequestProperty(k, v) }
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        throw MusicException("音频地址跳转失败（HTTP $code），可能需要登录或该歌曲没有版权。")
                    }
                    if (hop >= 6) throw MusicException("音频地址跳转次数过多（HTTP $code）。")
                    current = URL(URL(current), location).toString()
                    if (current.startsWith("http://") && current.contains(".music.126.net")) {
                        current = "https://" + current.removePrefix("http://")
                    }
                    hop++
                    continue
                }
                if (code !in 200..299) {
                    conn.disconnect()
                    throw MusicException("音频下载失败（HTTP $code），可能需要登录或该歌曲没有版权。")
                }
                val type = conn.contentType.orEmpty().lowercase()
                if (type.contains("text/") || type.contains("json") || type.contains("html")) {
                    conn.disconnect()
                    throw MusicException("该歌曲暂无版权，暂时无法播放。")
                }
                val total = conn.contentLengthLong
                Log.i("audio.download host=${runCatching { URL(current).host }.getOrDefault("?")} status=$code type=$type len=$total")
                var read = 0L
                var lastUpdate = 0L
                java.io.FileOutputStream(part, true).use { output ->
                    conn.inputStream.use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            if (!kotlinx.coroutines.currentCoroutineContext().isActive) break
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            // 必须立刻刷：播放线程读的是同一个文件，不 flush 可能一直读到旧长度
                            output.flush()
                            read += n
                            source.appended(n.toLong())
                            val now = System.currentTimeMillis()
                            if (now - lastUpdate > 150) {
                                lastUpdate = now
                                onProgress(if (total > 0) (read.toFloat() / total).coerceIn(0f, 0.99f) else 0f)
                            }
                        }
                    }
                }
                conn.disconnect()
                break
            }
            source.finish()
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 被新播放请求顶掉：当成正常结束，让读端自己收尾
            source.finish()
            throw e
        } catch (e: Exception) {
            Log.e("audio.download 失败 url=$url hops=$hop", e)
            source.fail(e)
        }
    }

    /**
     * 边下边播的数据源：下载线程往里追加，播放线程读到文件尾就等一会儿再读，
     * 只有下载结束（或出错）才真正返回 EOF。
     */
    private class GrowingSource(val file: File) {
        private val lock = Object()
        private var written = 0L

        @Volatile
        private var finished = false

        @Volatile
        private var failure: Throwable? = null

        /** 播放线程真正出声之后置 true：之后不再上报下载百分比。 */
        @Volatile
        var playbackStarted = false
        private val progressLock = Object()

        fun markPlaybackStarted(onStarted: () -> Unit) {
            synchronized(progressLock) {
                if (playbackStarted) return
                playbackStarted = true
                onStarted()
            }
        }

        fun reportProgress(progress: Float, callback: (Float) -> Unit) {
            synchronized(progressLock) {
                if (!playbackStarted) callback(progress)
            }
        }

        fun bytes(): Long = synchronized(lock) { written }

        fun error(): Throwable? = failure

        /** 下载成功收尾（不是中断/失败）。 */
        fun isComplete(): Boolean = finished && failure == null

        fun appended(n: Long) {
            synchronized(lock) {
                written += n
                lock.notifyAll()
            }
        }

        fun finish() {
            synchronized(lock) {
                finished = true
                lock.notifyAll()
            }
        }

        fun fail(t: Throwable) {
            synchronized(lock) {
                failure = t
                finished = true
                lock.notifyAll()
            }
        }

        /** 等到至少有 [minBytes]，或者下载结束/超时。 */
        fun awaitBytes(minBytes: Long, timeoutMs: Long): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(lock) {
                while (written < minBytes && !finished) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0) break
                    lock.wait(minOf(left, 200L))
                }
                return written >= minBytes || finished
            }
        }

        fun openStream(): InputStream {
            val input = FileInputStream(file)
            return object : InputStream() {
                override fun read(): Int {
                    val one = ByteArray(1)
                    val n = read(one, 0, 1)
                    return if (n <= 0) -1 else one[0].toInt() and 0xFF
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (len == 0) return 0
                    while (true) {
                        val n = input.read(b, off, len)
                        if (n > 0) return n
                        failure?.let { throw java.io.IOException(it.message ?: "音频下载失败", it) }
                        if (finished) return -1
                        try {
                            synchronized(lock) { if (!finished) lock.wait(100L) }
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return -1
                        }
                    }
                }

                override fun close() {
                    runCatching { input.close() }
                }
            }
        }
    }

    /** 官方域名才带 Cookie/Referer，CDN 只带 UA，避免 403/风控。 */
    private fun headersFor(rawUrl: String, headers: Map<String, String>): Map<String, String> {
        val host = runCatching { URL(rawUrl).host.lowercase() }.getOrDefault("")
        val official = host.endsWith("music.163.com") || host.endsWith("qq.com") || host.endsWith("kugou.com")
        return if (official) headers else headers.filterKeys { it.equals("User-Agent", true) || it.equals("Accept", true) }
    }

    private fun probeDuration(file: File): Long {
        if (isFlacFile(file)) {
            return runCatching {
                val decoder = org.jflac.FLACDecoder(BufferedInputStream(FileInputStream(file), 64 * 1024))
                val info = decoder.streamInfo ?: decoder.readStreamInfo()
                if (info.sampleRate > 0) info.totalSamples * 1000L / info.sampleRate else 0L
            }.getOrDefault(0L)
        }
        var total = 0.0
        val stream = Bitstream(BufferedInputStream(FileInputStream(file), 64 * 1024))
        try {
            while (true) {
                val header = stream.readFrame() ?: break
                total += header.ms_per_frame()
                stream.closeFrame()
            }
        } catch (_: Exception) {
        } finally {
            runCatching { stream.close() }
        }
        return total.toLong()
    }

    /** 按文件头判断是不是 FLAC（不看扩展名，缓存文件可能被改名）。 */
    private fun isFlacFile(file: File): Boolean = runCatching {
        file.inputStream().use { stream ->
            val head = ByteArray(4)
            if (stream.read(head) == 4) String(head, Charsets.US_ASCII) == "fLaC" else false
        }
    }.getOrDefault(false)

    /** 用异常从 jflac 的 PCM 回调里跳出解码循环（seek / stop）。 */
    private class FlacSeek : RuntimeException()
    private class FlacStop : RuntimeException()

    // ------------------------------------------------------------ 播放线程

    private inner class PlaybackThread(
        private val session: Long,
        private val file: File,
        private val initialStartMs: Long,
        initialAutoPlay: Boolean,
        private val durationMs: Long,
        /** 非空 = 边下边播：读的是还在增长的文件，读到底要等下载线程继续写。 */
        private val source: GrowingSource? = null,
    ) : Thread("ResonantFennec-Audio") {

        private val autoPlayInitially: Boolean = initialAutoPlay

        @Volatile var paused: Boolean = !initialAutoPlay
        @Volatile var stopRequested: Boolean = false
        @Volatile var seekTarget: Long? = null
        @Volatile var positionMs: Long = initialStartMs
        @Volatile var playing: Boolean = false

        private var line: SourceDataLine? = null
        private var gain: FloatControl? = null
        private var softGain = false
        private var started = false
        private var activeProcessors: List<app.listentogether.core.plugin.AudioProcessor> = emptyList()
        private var processorChannels = 2
        /** 开播前先攒够这么多字节再 start，避免刚出声就断（foobar 的 preroll）。 */
        private var prerollBytes = 0
        private var writtenBytes = 0L
        private var lineStarted = false
        /** 蓝牙静音唤醒阶段写入的静音帧数，算播放位置时扣除以保持时间轴精准。 */
        private var wakeupFramesOffset = 0L

        private fun armPreroll(sampleRate: Int, channels: Int) {
            prerollBytes = (sampleRate * channels * 2 * PREROLL_SECONDS).toInt()
            writtenBytes = 0L
            lineStarted = false
            wakeupFramesOffset = 0L
        }

        /**
         * 若声卡已静默超过 1.2 秒，先送出一段纯零静音 PCM 唤醒可能休眠的蓝牙耳机（A2DP），
         * 避免歌曲开头 0.3 秒前奏被蓝牙唤醒延迟吞掉。
         */
        private fun wakeBluetoothIfIdle(targetLine: SourceDataLine, sampleRate: Int, channels: Int, durationMs: Int = 320) {
            if (!bluetoothWakeupEnabled || paused || stopRequested) return
            val now = System.currentTimeMillis()
            if (now - lastAudioActiveMs < 1200L) return
            val totalFrames = (sampleRate.toLong() * durationMs / 1000L).toInt().coerceAtLeast(0)
            if (totalFrames <= 0) return
            if (!lineStarted) {
                targetLine.start()
                playing = true
                lineStarted = true
            }
            val chunkFrames = (sampleRate / 25).coerceAtLeast(256)
            val silence = ByteArray(chunkFrames * channels * 2)
            var remaining = totalFrames
            var sent = 0L
            while (remaining > 0 && !stopRequested && !paused && seekTarget == null) {
                val take = minOf(remaining, chunkFrames)
                targetLine.write(silence, 0, take * channels * 2)
                remaining -= take
                sent += take
            }
            wakeupFramesOffset += sent
            lastAudioActiveMs = System.currentTimeMillis()
        }

        private fun afterWrite(bytes: Int, autoPlay: Boolean) {
            writtenBytes += bytes
            if (lineStarted || !autoPlay || paused) return
            if (writtenBytes >= prerollBytes) {
                line?.start()
                playing = true
                lineStarted = true
            }
        }

        private fun startLineForced() {
            if (lineStarted) return
            line?.start()
            playing = true
            lineStarted = true
        }

        /** 播放线程真正开始出声（或暂停起播就绪）时通知 onStarted，并原子停掉缓冲百分比上报。 */
        private fun markStarted() {
            if (started || stopRequested || !isCurrentSession(session)) return
            started = true
            val src = source
            if (src != null) {
                src.markPlaybackStarted { emitStarted(session) }
            } else {
                emitStarted(session)
            }
        }

        override fun run() {
            var start = initialStartMs
            var auto = autoPlayInitially
            while (!stopRequested && isCurrentSession(session)) {
                seekTarget = null
                val completed = try {
                    playFrom(start, auto)
                } catch (e: Exception) {
                    if (!stopRequested && isCurrentSession(session)) {
                        if (source == null) runCatching { file.delete() }
                        emitError(session, friendlyError(e))
                    }
                    true
                }
                if (stopRequested || !isCurrentSession(session)) break
                val seek = seekTarget
                if (seek != null) {
                    start = seek
                    auto = !paused
                    continue
                }
                if (completed) {
                    if (!stopRequested && isCurrentSession(session)) {
                        if (!started) {
                            // 没解析出任何有效音频帧就读到 EOF：不能静默 onEnded 留下「缓冲中 99%」，
                            // 清理可能损坏的缓存文件并走 onError 触发自动重取流/降级重试。
                            if (source == null) runCatching { file.delete() }
                            emitError(session, "音频解码失败，正在尝试重新获取音源")
                        } else {
                            emitEnded(session)
                        }
                    }
                    break
                }
            }
            closeLine()
        }

        /** @return true 表示正常播放到结尾 */
        private fun playFrom(startMs: Long, autoPlay: Boolean): Boolean {
            // 边下边播时走「读到底就等」的流；完整缓存（或这次下载已经收尾）时走普通文件路径，
            // 这样 FLAC 能按 seek table 随机定位、MP3 不用一边等下载一边跳帧。
            // 一起听的客人中途加入后要追房主进度，这个区别很明显。
            val growing = source?.takeIf { !it.isComplete() }
            if (isFlacFile(file)) {
                return if (growing != null) playFlacStreaming(growing, startMs, autoPlay) else playFlacFrom(startMs, autoPlay)
            }
            val raw: InputStream = growing?.openStream() ?: FileInputStream(file)
            val input = BufferedInputStream(raw, 128 * 1024)
            val bitstream = Bitstream(input)
            val decoder = Decoder()
            var baseMs = startMs
            try {
                var skipped = 0.0
                while (skipped < startMs) {
                    if (stopRequested || seekTarget != null) return false
                    val header = bitstream.readFrame() ?: return true
                    skipped += header.ms_per_frame()
                    bitstream.closeFrame()
                }

                var lineOpened = false
                var openedSampleRate = 44100
                var openedChannels = 2
                var lastReport = 0L
                while (!stopRequested) {
                    seekTarget?.let { return false }
                    if (paused) {
                        if (!started) markStarted()
                        line?.stop()
                        playing = false
                        while (paused && !stopRequested && seekTarget == null) {
                            Thread.sleep(25)
                        }
                        if (stopRequested || seekTarget != null) return false
                        line?.let { activeLine ->
                            activeLine.start()
                            playing = true
                            lineStarted = true
                            wakeBluetoothIfIdle(activeLine, openedSampleRate, openedChannels, durationMs = 260)
                        }
                        continue
                    }

                    val header = bitstream.readFrame() ?: break
                    val sample = try {
                        decoder.decodeFrame(header, bitstream) as? SampleBuffer
                    } finally {
                        bitstream.closeFrame()
                    } ?: continue

                    if (!lineOpened) {
                        val format = AudioFormat(
                            sample.sampleFrequency.toFloat(),
                            16,
                            sample.channelCount,
                            true,
                            false,
                        )
                        val newLine = openLine(format)
                        newLine.open(format, 64 * 1024)
                        line = newLine
                        if (isCurrentSession(session)) streamLine = newLine
                        openedSampleRate = sample.sampleFrequency
                        openedChannels = sample.channelCount
                        applyVolume(volume)
                        armPreroll(sample.sampleFrequency, sample.channelCount)
                        if (autoPlay && !paused) {
                            wakeBluetoothIfIdle(newLine, sample.sampleFrequency, sample.channelCount, durationMs = 320)
                            if (prerollBytes <= 0 && !lineStarted) {
                                newLine.start()
                                playing = true
                                lineStarted = true
                            }
                        }
                        lineOpened = true
                        openProcessors(sample.sampleFrequency, sample.channelCount)
                        markStarted()
                    }
                    if (!paused) {
                        afterWrite(writePcm(toShorts(sample)), autoPlay)
                        val frames = ((line?.longFramePosition ?: 0L) - wakeupFramesOffset).coerceAtLeast(0L)
                        positionMs = baseMs + frames * 1000L / sample.sampleFrequency
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 200L) {
                        lastReport = now
                        if (!started && playing) markStarted()
                        // 正在跳转或已切歌时不要上报旧位置/旧时长
                        if (seekTarget == null && !stopRequested) emitProgress(session, positionMs, durationMs)
                    }
                }
                if (!started && playing) markStarted()
                // 曲子比 preroll 还短：把攒下的缓冲放出来
                startLineForced()
                return true
            } finally {
                // 跳转/停止时直接丢弃声卡缓冲；只有正常播完才等它放干净
                if (seekTarget != null || stopRequested) runCatching { line?.flush() } else runCatching { line?.drain() }
                closeLine()
                runCatching { bitstream.close() }
                runCatching { input.close() }
            }
        }

        /**
         * 边下边播的 FLAC：文件还在增长，不能随机访问，只能顺序解帧。
         * 起始位置靠「解出来再丢掉前面的采样」实现，和 MP3 跳帧是同一个思路。
         */
        private fun playFlacStreaming(source: GrowingSource, startMs: Long, autoPlay: Boolean): Boolean {
            val input = BufferedInputStream(source.openStream(), 128 * 1024)
            val decoder = org.jflac.FLACDecoder(input)
            val info = decoder.readStreamInfo()
            // 必须先消费剩余元数据块（含内嵌大图 PICTURE / PADDING / SEEKTABLE），否则 findFrameSync 会在封面图片里误同步导致卡死。
            decoder.readMetadata(info)
            val sampleRate = info.sampleRate.takeIf { it > 0 } ?: 44100
            val channels = info.channels.coerceAtLeast(1)
            val bytesPerSample = ((info.bitsPerSample + 7) / 8).coerceAtLeast(2)
            val frameSize = bytesPerSample * channels
            val totalSamples = info.totalSamples
            val streamDurationMs = if (durationMs > 0L) durationMs else if (totalSamples > 0L && sampleRate > 0) totalSamples * 1000L / sampleRate else 0L
            var skipFrames = startMs * sampleRate / 1000
            val baseMs = startMs
            var totalFrames = 0L
            val framesWritten = AtomicLong(0)
            var lineOpened = false
            var lastReport = 0L

            decoder.addPCMProcessor(object : org.jflac.PCMProcessor {
                override fun processStreamInfo(info: org.jflac.metadata.StreamInfo) = Unit

                override fun processPCM(pcm: org.jflac.util.ByteData) {
                    if (stopRequested) throw FlacStop()
                    if (seekTarget != null) throw FlacSeek()
                    if (paused) {
                        if (!started) markStarted()
                        line?.stop()
                        playing = false
                        while (paused && !stopRequested && seekTarget == null) Thread.sleep(25)
                        if (stopRequested) throw FlacStop()
                        if (seekTarget != null) throw FlacSeek()
                        line?.let { activeLine ->
                            activeLine.start()
                            playing = true
                            lineStarted = true
                            wakeBluetoothIfIdle(activeLine, sampleRate, channels, durationMs = 260)
                        }
                    }
                    var offset = 0
                    val len = pcm.len
                    val incomingFrames = (len / frameSize).toLong()
                    totalFrames += incomingFrames
                    if (skipFrames > 0L) {
                        val drop = minOf(skipFrames, incomingFrames).toInt()
                        skipFrames -= drop
                        offset = drop * frameSize
                    }
                    if (offset >= len) {
                        if (totalSamples > 0 && totalFrames >= totalSamples) throw FlacStop()
                        return
                    }
                    if (!lineOpened) {
                        val outFormat = AudioFormat(sampleRate.toFloat(), 16, channels, true, false)
                        val newLine = try {
                            openLine(outFormat).also { it.open(outFormat, 128 * 1024) }
                        } catch (e: Exception) {
                            emitError(session, "无法打开音频输出：${e.message}")
                            throw FlacStop()
                        }
                        line = newLine
                        if (isCurrentSession(session)) streamLine = newLine
                        applyVolume(volume)
                        armPreroll(sampleRate, channels)
                        if (autoPlay && !paused) {
                            wakeBluetoothIfIdle(newLine, sampleRate, channels, durationMs = 320)
                            if (prerollBytes <= 0 && !lineStarted) {
                                newLine.start()
                                playing = true
                                lineStarted = true
                            }
                        }
                        lineOpened = true
                        openProcessors(sampleRate, channels)
                        markStarted()
                    }
                    val samples = toShorts16(pcm.data, offset, len - offset, bytesPerSample)
                    if (line == null) return
                    afterWrite(writePcm(samples), autoPlay)
                    val written = framesWritten.addAndGet((samples.size / channels).toLong())
                    positionMs = baseMs + written * 1000L / sampleRate
                    if (totalSamples > 0 && totalFrames >= totalSamples) throw FlacStop()
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 200L) {
                        lastReport = now
                        // 正在跳转或已切歌时不要上报旧位置/旧时长
                        if (seekTarget == null && !stopRequested) emitProgress(session, positionMs, streamDurationMs)
                    }
                }
            })

            return try {
                decodeFlacFrames(decoder)
                startLineForced()
                true
            } catch (_: FlacSeek) {
                false
            } catch (_: FlacStop) {
                true
            } finally {
                // 跳转/停止时直接丢弃声卡缓冲；只有正常播完才等它放干净
                if (seekTarget != null || stopRequested) runCatching { line?.flush() } else runCatching { line?.drain() }
                closeLine()
                runCatching { input.close() }
            }
        }

        /**
         * 用 jflac 解码 FLAC。
         *
         * 跳转按采样定位：`RandomFileInputStream` + `FLACDecoder.seek(sample)` 会落到最近的 seek point，
         * 返回实际落点（借鉴 foobar2000 里 input 组件「按 sample seek、进度按实际位置算」的做法）。
         * 没有 seektable 的文件退回「从文件头解码并丢弃前面的采样」。
         */
        private fun playFlacFrom(startMs: Long, autoPlay: Boolean): Boolean {
            val input = org.jflac.io.RandomFileInputStream(file)
            val decoder = org.jflac.FLACDecoder(input)
            val info = decoder.readStreamInfo()
            // 完整读取全部元数据块（同步加载 SEEKTABLE 并跳过内嵌封面 PICTURE）。
            decoder.readMetadata(info)
            val sampleRate = info.sampleRate.takeIf { it > 0 } ?: 44100
            val channels = info.channels.coerceAtLeast(1)
            val bytesPerSample = ((info.bitsPerSample + 7) / 8).coerceAtLeast(2)
            val frameSize = bytesPerSample * channels
            val totalSamples = info.totalSamples
            val targetSample = startMs * sampleRate / 1000
            val baseSample = if (targetSample > 0) {
                runCatching { decoder.seek(targetSample) }.getOrDefault(0L)
            } else {
                0L
            }
            // seek 落到 seek point 之前就少跳一点；seek 完全不可用时退回丢弃前段采样
            var skipped = (targetSample - baseSample).coerceAtLeast(0L) * frameSize
            val baseMs = baseSample * 1000L / sampleRate
            val framesWritten = AtomicLong(0)
            var lineOpened = false
            var lastReport = 0L

            decoder.addPCMProcessor(object : org.jflac.PCMProcessor {
                override fun processStreamInfo(info: org.jflac.metadata.StreamInfo) = Unit

                override fun processPCM(pcm: org.jflac.util.ByteData) {
                    if (stopRequested) throw FlacStop()
                    if (seekTarget != null) throw FlacSeek()
                    if (paused) {
                        if (!started) markStarted()
                        line?.stop()
                        playing = false
                        while (paused && !stopRequested && seekTarget == null) Thread.sleep(25)
                        if (stopRequested) throw FlacStop()
                        if (seekTarget != null) throw FlacSeek()
                        line?.let { activeLine ->
                            activeLine.start()
                            playing = true
                            lineStarted = true
                            wakeBluetoothIfIdle(activeLine, sampleRate, channels, durationMs = 260)
                        }
                    }
                    var offset = 0
                    val len = pcm.len
                    if (skipped > 0L) {
                        val drop = minOf(skipped, len.toLong()).toInt()
                        skipped -= drop
                        offset = drop
                    }
                    if (offset >= len) return
                    if (!lineOpened) {
                        val outFormat = AudioFormat(sampleRate.toFloat(), 16, channels, true, false)
                        val newLine = try {
                            openLine(outFormat).also { it.open(outFormat, 128 * 1024) }
                        } catch (e: Exception) {
                            emitError(session, "无法打开音频输出：${e.message}")
                            throw FlacStop()
                        }
                        line = newLine
                        if (isCurrentSession(session)) streamLine = newLine
                        applyVolume(volume)
                        armPreroll(sampleRate, channels)
                        if (autoPlay && !paused) {
                            wakeBluetoothIfIdle(newLine, sampleRate, channels, durationMs = 320)
                            if (prerollBytes <= 0 && !lineStarted) {
                                newLine.start()
                                playing = true
                                lineStarted = true
                            }
                        }
                        lineOpened = true
                        openProcessors(sampleRate, channels)
                        markStarted()
                    }
                    val samples = toShorts16(pcm.data, offset, len - offset, frameSize / channels)
                    if (line == null) return
                    afterWrite(writePcm(samples), autoPlay)
                    val written = framesWritten.addAndGet((samples.size / channels).toLong())
                    positionMs = baseMs + written * 1000L / sampleRate
                    // QQ 的 FLAC 末尾偶尔会被 jflac 当成损坏帧一直循环，按 STREAMINFO 的总采样数主动收尾。
                    if (totalSamples > 0 && baseSample + written >= totalSamples) throw FlacStop()
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 200L) {
                        lastReport = now
                        // 正在跳转或已切歌时不要上报旧位置/旧时长
                        if (seekTarget == null && !stopRequested) emitProgress(session, positionMs, durationMs)
                    }
                }
            })

            return try {
                // readStreamInfo + seek 之后流已经定位到帧边界，直接解帧
                decodeFlacFrames(decoder)
                startLineForced()
                true
            } catch (_: FlacSeek) {
                false
            } catch (_: FlacStop) {
                true
            } finally {
                // 跳转/停止时直接丢弃声卡缓冲；只有正常播完才等它放干净
                if (seekTarget != null || stopRequested) runCatching { line?.flush() } else runCatching { line?.drain() }
                closeLine()
                runCatching { input.close() }
            }
        }

        private val flacFrameField = org.jflac.FLACDecoder::class.java
            .getDeclaredField("frame").apply { isAccessible = true }
        private val flacFindSyncMethod = org.jflac.FLACDecoder::class.java
            .getDeclaredMethod("findFrameSync").apply { isAccessible = true }
        private val flacPcmMethod = org.jflac.FLACDecoder::class.java
            .getDeclaredMethod("callPCMProcessors", org.jflac.frame.Frame::class.java).apply { isAccessible = true }

        /**
         * jflac 的 decodeFrames() 遇到文件末尾的坏帧会无限重试，永远不返回（QQ 的 FLAC 就会触发）。
         * 这里自己驱动逐帧解码：读到的字节数长时间不前进，或连续读不到帧，就当作播放结束。
         */
        private fun decodeFlacFrames(decoder: org.jflac.FLACDecoder) {
            var lastRead = decoder.totalBytesRead
            var stalled = 0
            while (!stopRequested && seekTarget == null) {
                try {
                    // jflac 每解一帧前都会重新找同步头；流式播放时首帧尤其依赖这一步。
                    invokeFlac(decoder, flacFindSyncMethod, null)
                    decoder.readFrame()
                } catch (_: java.io.EOFException) {
                    return
                } catch (_: org.jflac.FrameDecodeException) {
                    val read = decoder.totalBytesRead
                    if (read <= lastRead) {
                        stalled++
                        if (stalled >= 4) return
                    } else {
                        lastRead = read
                        stalled = 0
                    }
                    continue
                }
                val read = decoder.totalBytesRead
                if (read > lastRead) {
                    lastRead = read
                    stalled = 0
                }
                val frame = flacFrameField.get(decoder) as? org.jflac.frame.Frame ?: return
                invokeFlac(decoder, flacPcmMethod, frame)
            }
        }

        private fun invokeFlac(decoder: org.jflac.FLACDecoder, method: java.lang.reflect.Method, frame: Any?) {
            try {
                if (frame == null) method.invoke(decoder) else method.invoke(decoder, frame)
            } catch (e: java.lang.reflect.InvocationTargetException) {
                val cause = e.targetException
                if (cause is java.io.EOFException) throw cause
                if (cause is org.jflac.FrameDecodeException) throw cause
                if (cause is RuntimeException) throw cause
                throw java.io.IOException(cause)
            }
        }

        /** 24-bit 之类的采样统一取高 16 位转成 16-bit 采样。 */
        private fun toShorts16(data: ByteArray, offset: Int, length: Int, bytesPerSample: Int): ShortArray {
            val samples = length / bytesPerSample
            val out = ShortArray(samples)
            var i = 0
            while (i < samples) {
                val src = offset + i * bytesPerSample
                val lo = data[src + bytesPerSample - 2].toInt() and 0xFF
                val hi = data[src + bytesPerSample - 1].toInt()
                out[i] = ((hi shl 8) or lo).toShort()
                i++
            }
            return out
        }

        private fun toShorts(sample: SampleBuffer): ShortArray {
            val shorts = sample.buffer
            val length = sample.bufferLength
            val gainValue = if (softGain) volume else 1f
            val out = ShortArray(length)
            var i = 0
            while (i < length) {
                var value = shorts[i].toInt()
                if (gainValue != 1f) value = (value * gainValue).toInt().coerceIn(-32768, 32767)
                out[i] = value.toShort()
                i++
            }
            return out
        }

        /** 打开插件注册的音频处理器；任何一个失败只跳过它自己。 */
        private fun openProcessors(sampleRate: Int, channels: Int) {
            processorChannels = channels
            val opened = mutableListOf<app.listentogether.core.plugin.AudioProcessor>()
            for (processor in audioProcessors) {
                runCatching {
                    if (processor.open(sampleRate, channels, 16)) opened += processor
                }.onFailure { Log.e("plugin 音频处理器初始化失败 ${processor.name}", it) }
            }
            activeProcessors = opened
            if (opened.isNotEmpty()) Log.i("audio.processors=${opened.map { it.name }}")
        }

        private fun closeProcessors() {
            for (processor in activeProcessors) runCatching { processor.close() }
            activeProcessors = emptyList()
        }

        /** 交给插件处理后写给声卡；返回写入的字节数。 */
        private fun writePcm(samples: ShortArray): Int {
            if (samples.isEmpty()) return 0
            if (activeProcessors.isNotEmpty()) {
                val frames = samples.size / processorChannels.coerceAtLeast(1)
                for (processor in activeProcessors) {
                    runCatching { processor.process(samples, frames) }
                        .onFailure { Log.e("plugin 音频处理器处理失败 ${processor.name}", it) }
                }
            }
            val bytes = ByteArray(samples.size * 2)
            var i = 0
            while (i < samples.size) {
                val value = samples[i].toInt()
                bytes[i * 2] = (value and 0xFF).toByte()
                bytes[i * 2 + 1] = ((value shr 8) and 0xFF).toByte()
                i++
            }
            line?.write(bytes, 0, bytes.size)
            lastAudioActiveMs = System.currentTimeMillis()
            return bytes.size
        }

        fun applyVolume(value: Float) {
            val control = runCatching {
                line?.getControl(FloatControl.Type.MASTER_GAIN) as? FloatControl
            }.getOrNull()
            if (control != null) {
                gain = control
                val db = if (value <= 0.001f) control.minimum else (20.0 * log10(value.toDouble())).toFloat()
                control.value = db.coerceIn(control.minimum, control.maximum)
            } else {
                softGain = true
            }
        }

        fun pause() {
            paused = true
            runCatching { line?.stop() }
            playing = false
        }

        fun resumePlayback() {
            paused = false
            runCatching { line?.start() }
            playing = true
            lineStarted = true
        }

        fun seekTo(ms: Long) {
            seekTarget = ms.coerceAtLeast(0L)
            positionMs = ms.coerceAtLeast(0L)
        }

        fun shutdown() {
            stopRequested = true
            paused = false
            runCatching { line?.stop() }
            runCatching { line?.flush() }
            interrupt()
            // 自动切歌是在播放线程的 onEnded 里触发的，不能 join 自己。
            if (Thread.currentThread() !== this) runCatching { join(1200) }
            closeLine()
        }

        private fun closeLine() {
            closeProcessors()
            val l = line
            line = null
            if (l != null) {
                runCatching { l.stop() }
                runCatching { l.flush() }
                runCatching { l.close() }
            }
            gain = null
        }
    }

}
