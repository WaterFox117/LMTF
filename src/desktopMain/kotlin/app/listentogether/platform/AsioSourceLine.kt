package app.listentogether.platform

import com.synthbot.jasiohost.AsioChannel
import com.synthbot.jasiohost.AsioDriver
import com.synthbot.jasiohost.AsioDriverListener
import app.listentogether.core.Log
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.Control
import javax.sound.sampled.DataLine
import javax.sound.sampled.Line
import javax.sound.sampled.LineListener
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.SourceDataLine

/**
 * 把 ASIO 驱动包成 Java Sound 的 [SourceDataLine]，这样桌面播放引擎原有的解码/进度/音量逻辑
 * 可以直接用 ASIO 输出，不需要另写一套播放线程。
 *
 * ASIO 回调线程负责从环形缓冲区取 16bit PCM、转成 float 并写进每个输出通道；解码线程仍然阻塞
 * 在 [write] 上，行为和普通声卡 line 一致。ASIO 天然是独占的，所以打开它会独占声卡。
 *
 * 注意：JAsioHost 的原生库 `jasiohost64.dll` 必须随应用放在 `java.library.path` 里。
 */
internal class AsioSourceLine(private val driverName: String) : SourceDataLine {

    private val lock = Object()
    @Volatile private var closed = false
    @Volatile private var opened = false
    @Volatile private var running = false
    @Volatile private var driverStarted = false
    @Volatile private var positionFrames = 0L
    private var driver: AsioDriver? = null
    private var outChannels: List<AsioChannel> = emptyList()
    private var format: AudioFormat? = null
    private var channels = 2
    private var bufferFrames = 512
    private var capacityShorts = 0
    private var ring = ShortArray(0)
    private var readPos = 0
    private var writePos = 0
    private var size = 0
    private var channelData: Array<FloatArray> = emptyArray()

    override fun open(format: AudioFormat, bufferSize: Int) {
        if (opened) return
        if (format.encoding != AudioFormat.Encoding.PCM_SIGNED || format.sampleSizeInBits != 16) {
            throw LineUnavailableException("ASIO 输出目前只支持 16bit PCM")
        }
        channels = format.channels
        if (channels !in 1..8) throw LineUnavailableException("不支持的声道数：$channels")
        val d = try {
            AsioDriver.getDriver(driverName)
        } catch (t: Throwable) {
            throw LineUnavailableException("ASIO 驱动加载失败：${t.message ?: t::class.simpleName}")
        }
        if (d.numChannelsOutput < channels) {
            throw LineUnavailableException("ASIO 驱动 $driverName 只有 ${d.numChannelsOutput} 个输出通道")
        }
        val rate = format.sampleRate.toDouble()
        if (!d.canSampleRate(rate)) {
            throw LineUnavailableException("ASIO 驱动 $driverName 不支持 ${rate.toInt()} Hz")
        }
        d.setSampleRate(rate)
        driver = d
        outChannels = (0 until channels).map { d.getChannelOutput(it) }
        bufferFrames = d.bufferPreferredSize.takeIf { it > 0 } ?: 512
        // 引擎会在写满 0.2 秒 preroll 后才 line.start()；环形缓冲至少要能装下这段数据，
        // 否则解码线程会卡在 write() 里，永远走不到 start()。
        val capacityFrames = maxOf(bufferFrames * 8, format.sampleRate.toInt().coerceAtLeast(8000))
        capacityShorts = capacityFrames * channels
        ring = ShortArray(capacityShorts)
        channelData = Array(channels) { FloatArray(bufferFrames) }
        this.format = format
        readPos = 0
        writePos = 0
        size = 0
        positionFrames = 0L
        closed = false
        d.addAsioDriverListener(listener)
        d.createBuffers(outChannels.toSet())
        opened = true
        Log.i("asio open driver=$driverName rate=${rate.toInt()} ch=$channels buffer=$bufferFrames")
    }

    override fun open(format: AudioFormat) {
        open(format, 0)
    }

    override fun open() {
        val f = format ?: throw LineUnavailableException("ASIO line 还没有指定格式")
        open(f, 0)
    }

    override fun close() {
        if (!opened && driver == null) return
        closed = true
        opened = false
        running = false
        driverStarted = false
        synchronized(lock) {
            size = 0
            readPos = 0
            writePos = 0
            lock.notifyAll()
        }
        val d = driver
        driver = null
        outChannels = emptyList()
        runCatching { d?.shutdownAndUnloadDriver() }
            .onFailure { Log.e("asio close 失败 driver=$driverName", it) }
    }

    override fun isOpen(): Boolean = opened

    override fun getLineInfo(): Line.Info =
        DataLine.Info(SourceDataLine::class.java, format ?: AudioFormat(44100f, 16, 2, true, false))

    override fun getControls(): Array<Control> = emptyArray()

    override fun isControlSupported(type: Control.Type): Boolean = false

    override fun getControl(type: Control.Type): Control? = null

    override fun addLineListener(listener: LineListener) {}

    override fun removeLineListener(listener: LineListener) {}

    override fun drain() {
        synchronized(lock) {
            var remaining = 60_000L
            while (size > 0 && remaining > 0) {
                val step = 50L
                lock.wait(step)
                remaining -= step
            }
        }
    }

    override fun flush() {
        synchronized(lock) {
            size = 0
            readPos = 0
            writePos = 0
            lock.notifyAll()
        }
    }

    override fun start() {
        if (!opened) return
        val d = driver ?: return
        if (!driverStarted) {
            d.start()
            driverStarted = true
        }
        synchronized(lock) {
            running = true
            lock.notifyAll()
        }
    }

    override fun stop() {
        synchronized(lock) {
            running = false
            lock.notifyAll()
        }
    }

    override fun isRunning(): Boolean = running

    override fun isActive(): Boolean = running

    override fun getFormat(): AudioFormat = format ?: AudioFormat(44100f, 16, 2, true, false)

    override fun getBufferSize(): Int = capacityShorts * 2

    override fun available(): Int = synchronized(lock) { (capacityShorts - size) * 2 }

    override fun getFramePosition(): Int = positionFrames.toInt()

    override fun getLongFramePosition(): Long = positionFrames

    override fun getMicrosecondPosition(): Long {
        val rate = format?.sampleRate ?: return 0L
        return positionFrames * 1_000_000L / rate.toLong()
    }

    override fun getLevel(): Float = 0f

    override fun write(b: ByteArray, off: Int, len: Int): Int {
        if (!opened || len <= 0) return 0
        val bytes = (len / 2) * 2
        if (bytes <= 0) return 0
        val samples = ShortArray(bytes / 2)
        var j = 0
        var i = off
        while (i + 1 < off + bytes) {
            val lo = b[i].toInt() and 0xFF
            val hi = b[i + 1].toInt() shl 8
            samples[j++] = (lo or hi).toShort()
            i += 2
        }
        var done = 0
        synchronized(lock) {
            while (done < samples.size && !closed) {
                val free = capacityShorts - size
                if (free <= 0) {
                    lock.wait(50)
                    continue
                }
                val n = minOf(samples.size - done, free)
                for (k in 0 until n) {
                    ring[writePos] = samples[done + k]
                    writePos = (writePos + 1) % capacityShorts
                }
                size += n
                done += n
                lock.notifyAll()
            }
        }
        return done * 2
    }

    private val listener = object : AsioDriverListener {
        override fun sampleRateDidChange(sampleRate: Double) {}
        override fun resetRequest() {
            Log.e("asio resetRequest driver=$driverName")
        }

        override fun resyncRequest() {}
        override fun bufferSizeChanged(bufferSize: Int) {}
        override fun latenciesChanged(inputLatency: Int, outputLatency: Int) {}

        override fun bufferSwitch(sampleTime: Long, samplePosition: Long, activeChannels: Set<AsioChannel>) {
            if (!opened) return
            val chans = outChannels
            if (chans.isEmpty()) return
            var played = false
            synchronized(lock) {
                if (running && !closed) {
                    val frames = bufferFrames
                    val availableFrames = size / channels
                    val n = minOf(frames, availableFrames)
                    for (ch in 0 until channels) {
                        val data = channelData[ch]
                        var p = readPos + ch
                        for (f in 0 until n) {
                            data[f] = ring[p].toFloat() / 32768f
                            p += channels
                            if (p >= capacityShorts) p -= capacityShorts
                        }
                        for (f in n until frames) data[f] = 0f
                    }
                    if (n > 0) {
                        val consumed = n * channels
                        readPos = (readPos + consumed) % capacityShorts
                        size -= consumed
                        played = true
                        lock.notifyAll()
                    }
                    positionFrames += frames
                }
            }
            if (played) {
                for (idx in chans.indices) {
                    runCatching { chans[idx].write(channelData[idx]) }
                }
            } else {
                val zeros = FloatArray(bufferFrames)
                for (ch in chans) runCatching { ch.write(zeros) }
            }
        }
    }
}
