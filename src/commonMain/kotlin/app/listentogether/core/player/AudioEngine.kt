package app.listentogether.core.player

data class AudioDevice(
    val id: String,
    val name: String,
    val isDefault: Boolean = false,
)

/** 平台音频引擎。桌面端用 JLayer + Java Sound，Android 端以后用 ExoPlayer。 */
interface AudioEngine {
    interface Listener {
        fun onStarted()
        fun onProgress(positionMs: Long, durationMs: Long)
        fun onBuffering(progress: Float)
        fun onEnded()
        fun onError(message: String)
        fun onPaused()
    }

    fun setListener(listener: Listener?)

    /**
     * 开始播放一个网络地址。实现方负责缓存到 cachePath，并在准备好后自动播放。
     * @param startMs 从某个位置开始（用于一起听同步）。
     * @param autoPlay 准备好后是否立即播放（一起听里房主暂停时用 false）。
     */
    fun play(
        url: String,
        cachePath: String,
        headers: Map<String, String>,
        startMs: Long = 0L,
        autoPlay: Boolean = true,
    )

    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun stop()
    fun setVolume(volume: Float)
    fun release()
    fun currentPositionMs(): Long
    fun isPlaying(): Boolean

    /** 可选输出设备；空 id 表示系统默认。 */
    fun outputDevices(): List<AudioDevice> = listOf(AudioDevice("", "系统默认", isDefault = true))

    /** 是否支持独占输出（桌面端 ASIO）；Android 端没有这个选项。 */
    val supportsExclusive: Boolean get() = false

    fun setOutputDevice(deviceId: String) {}

    /** 插件注册的 PCM 后处理器；不支持后处理的实现可以不覆写。 */
    fun setAudioProcessors(processors: List<app.listentogether.core.plugin.AudioProcessor>) {}

    /** 按下播放或恢复前播放极短静音以唤醒休眠中的蓝牙耳机，避免前奏开头被截断。 */
    fun setBluetoothWakeupEnabled(enabled: Boolean) {}
}
