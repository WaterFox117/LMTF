package app.listentogether.core.plugin

import app.listentogether.core.party.PartyChatMessage

/**
 * 第三方插件接口（v1）。
 *
 * 插件是一个普通 jar：里面实现 [LmtfPlugin]，并在
 * `META-INF/services/app.listentogether.core.plugin.LmtfPlugin` 里写上实现类全名。
 * 放进程序根目录的 `plugins/` 文件夹（与 ListenTogether.exe 同级），启动时由宿主加载（`ServiceLoader`）。
 *
 * 目前开放的扩展点：
 * - [PluginContext.registerAudioProcessor]：拿到解码后的 PCM，做均衡器 / 增益 / 音量归一化；
 * - [PluginContext.registerLyricsProvider]：内置歌词拿不到时补一份 LRC；
 * - [PluginContext.registerRoomChat]：启用房间页的聊天面板，并参与发送 / 显示前的处理；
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

    /** 注册房间聊天扩展；重复注册时只保留第一个。宿主会据此在房间卡片区加入「聊天」卡。 */
    fun registerRoomChat(plugin: RoomChatPlugin)
}

/**
 * 房间聊天扩展点（客户端）。
 *
 * 宿主只在有插件注册时才在房间左侧主卡片区增加「聊天」卡；没有插件时那里只有待播放队列，
 * 也不会有卡片切换按钮。WebSocket 收发、成员权限、消息上限仍由宿主负责，插件只决定卡片文案、
 * 快捷短语，以及发送 / 显示前怎么处理一条 [PartyChatMessage]。服务端的另一半用
 * `ServerPluginContext.registerRoomChat` 注册（见 docs/PLUGINS.md）。
 */
interface RoomChatPlugin {
    /** 面板标题。 */
    val title: String get() = "聊天"

    /** 输入框占位文字。 */
    val placeholder: String get() = "说点什么…"

    /** 单条消息字数上限；宿主会夹到 1..500，服务端也会再截一次。 */
    val maxLength: Int get() = 500

    /** 输入框上方的快捷短语；宿主最多显示 8 个。 */
    fun quickReplies(): List<String> = emptyList()

    /** 发送前处理；返回 null 或空白表示丢弃。传入的 text 已经 trim 过。 */
    fun beforeSend(text: String): String? = text

    /** 显示前处理；返回 null 表示不显示这条消息。 */
    fun onMessage(message: PartyChatMessage): PartyChatMessage? = message
}

/** 给只关心其中一两个回调的插件用的空实现（Kotlin / Java 都可以继承）。 */
open class RoomChatAdapter : RoomChatPlugin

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
