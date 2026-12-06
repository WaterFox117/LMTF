package app.listentogether.core.plugin

/**
 * 第三方插件接口（v1）。
 *
 * 插件是一个普通 jar：里面实现 [LmtfPlugin]，并在
 * `META-INF/services/app.listentogether.core.plugin.LmtfPlugin` 里写上实现类全名。
 * 放进程序目录的 `plugins/` 文件夹，启动时由宿主加载（`ServiceLoader`）。
 *
 * 这一版只开放三个稳定的扩展点：
 * - [PluginContext.registerAudioProcessor]：拿到解码后的 PCM，做均衡器 / 增益 / 音量归一化；
 * - [PluginContext.registerLyricsProvider]：内置歌词拿不到时补一份 LRC；
 * - [PluginContext.log] / [PluginContext.dataDir]：日志与自己的配置目录。
 *
 * 刻意不让插件改宿主 UI 或替换音源实现——那需要把 [app.listentogether.core.MusicSource]
 * 从 enum 改成开放 id，属于破坏性改动，留到 v2。
 */
interface LmtfPlugin {
    /** 全局唯一，建议 `作者.插件名`，也用作数据目录名。 */
    val id: String
    val name: String
    val version: String
    val description: String get() = ""

    /** 宿主加载成功后调用一次；抛异常会被记录并停用该插件。 */
    fun onLoad(context: PluginContext)
}

/** 宿主提供给插件的能力。 */
interface PluginContext {
    val appVersion: String

    /** 插件自己的数据目录，已创建。 */
    val dataDir: String

    fun log(message: String)

    fun registerAudioProcessor(processor: AudioProcessor)

    fun registerLyricsProvider(provider: LyricsProvider)
}

/**
 * 音频后处理。宿主会在每个解码出的 PCM 块上调用 [process]。
 *
 * [open] 的音源格式固定是 16-bit 有符号、小端、交错；[process] 里就地修改。
 */
interface AudioProcessor {
    val name: String

    /** 返回 false 表示这个插件不参与当前音频流。 */
    fun open(sampleRate: Int, channels: Int, bitsPerSample: Int): Boolean

    /** @param pcm 交错采样，长度 = frames * channels；@param frames 每声道采样数 */
    fun process(pcm: ShortArray, frames: Int)

    fun close()
}

/** 歌词补充：内置歌词源拿不到（或为空）时按顺序询问。 */
interface LyricsProvider {
    val name: String

    /** 返回 LRC 文本；null 或空串表示不处理。会在后台线程调用，不要阻塞太久。 */
    fun fetch(trackId: String, title: String, artist: String): String?
}
