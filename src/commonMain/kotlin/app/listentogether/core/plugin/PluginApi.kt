package app.listentogether.core.plugin

import app.listentogether.core.party.PartyChatMessage
import app.listentogether.core.party.PartyInteractionEvent
import app.listentogether.core.party.RoomInteractionAction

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

    /** 注册房间互动扩展；重复注册时只保留第一个。宿主会据此在右键成员胶囊时展开互动菜单。 */
    fun registerRoomInteraction(plugin: RoomInteractionPlugin)

    /** 注册左侧 Dock 悬停提示扩展；安装后在「设置 → 外观」出现开关与延迟设置。 */
    fun registerDockTooltip(plugin: DockTooltipPlugin)

    /** 注册音乐情绪沉浸背景扩展；安装后在「设置 → 外观」出现开关与浓度设置。 */
    fun registerBackdropMood(plugin: BackdropMoodPlugin)

    /** 注册季节主题装扮扩展（如底部播放胶囊落雪与积雪）；安装后在「设置 → 外观」可调节。 */
    fun registerSeasonTheme(plugin: SeasonThemePlugin) {}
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
 * 房间互动扩展点（客户端）。
 *
 * 宿主只在有插件注册时，才在右键**自己的**房间成员胶囊时弹出二级互动菜单，
 * 选中后向整个房间广播并播放对应的房间互动动画特效。
 */
interface RoomInteractionPlugin {
    /** 菜单分组标题。 */
    val title: String get() = "房间互动"

    /** 右键自己胶囊时展示的全房间互动选项；宿主最多显示 8 个。 */
    fun actions(): List<RoomInteractionAction> = emptyList()

    /** 生成收到房间互动事件时展示的简短提示；返回 null 使用事件自带文案。 */
    fun formatNotice(event: PartyInteractionEvent, myId: String): String? = null
}

/** 房间互动插件的空实现，方便只重写部分方法。 */
open class RoomInteractionAdapter : RoomInteractionPlugin

/**
 * 左侧 Dock 悬停提示扩展点（客户端可选插件）。
 *
 * 宿主只在有插件注册且设置里开启时，才在鼠标悬停左侧竖坞图标时于右侧弹出文字胶囊提示。
 */
interface DockTooltipPlugin {
    val title: String get() = "左侧 Dock 悬停提示"
    val description: String get() = "鼠标悬停在左侧竖坞图标上时，在右侧轻巧显示功能名称。"
    val defaultDelayMs: Int get() = 180

    /** 按导航项标识定制显示文案；返回 null 表示该项不展示提示。 */
    fun labelFor(itemKey: String, defaultLabel: String): String? = defaultLabel
}

open class DockTooltipAdapter : DockTooltipPlugin

/** 由「音乐情绪沉浸」插件提取的窗口氛围色板。 */
data class BackdropMoodPalette(
    val primaryArgb: Int,
    val secondaryArgb: Int,
    /** 浅色主题下额外叠加的柔焦封面透出透明度（建议 0.04f..0.18f）。 */
    val lightCoverAlpha: Float = 0.09f,
    /** 环境光晕倍率（建议 0.6f..1.6f）。 */
    val glowBoost: Float = 1.0f,
)

/**
 * 音乐情绪沉浸背景扩展点（客户端插件）。
 *
 * 宿主将当前播放封面降采样成小尺寸 ARGB 像素数组后交给 [extractMood]，
 * 插件返回柔和的双氛围主色与柔焦参数，使浅色/深色/玻璃背景色温随切歌自然流动。
 */
interface BackdropMoodPlugin {
    val title: String get() = "音乐情绪沉浸"
    val description: String get() = "根据当前播放歌曲的专辑封面提取柔和色调，让窗口空气色温随切歌自然流动。"

    fun extractMood(argbPixels: IntArray, width: Int, height: Int, isLight: Boolean): BackdropMoodPalette?
}

open class BackdropMoodAdapter : BackdropMoodPlugin {
    override fun extractMood(argbPixels: IntArray, width: Int, height: Int, isLight: Boolean): BackdropMoodPalette? = null
}

/** 底部播放胶囊上的季节主题装扮参数（由季节主题插件提供，宿主负责动画绘制）。 */
data class SeasonCapsuleTheme(
    /** 主题类型标识：当前内置 "snow"（冬日落雪与胶囊顶部积雪）。 */
    val kind: String = "snow",
    /** 飘落粒子数量（建议 18..64）。 */
    val particleCount: Int = 36,
    /** 是否在播放胶囊顶边铺设起伏积雪帽。 */
    val showTopDrift: Boolean = true,
    /** 顶部积雪高度（dp，建议 6f..14f）。 */
    val driftHeightDp: Float = 9.5f,
    /** 胶囊上方飘雪呼吸空间高度（dp）。 */
    val skyHeightDp: Float = 44f,
    /** 粒子下落速度倍率。 */
    val speedScale: Float = 1.0f,
)

/**
 * 季节主题插件扩展点（客户端可选插件）。
 *
 * 安装并启用后，在底部播放胶囊卡片（PlayerBar）上渲染季节落雪与积雪装扮。
 */
interface SeasonThemePlugin {
    val title: String get() = "冬日落雪 · 季节主题"
    val description: String get() = "在底部播放胶囊上方飘落细雪并覆上一层柔和起伏积雪，营造冬日氛围。"
    fun capsuleTheme(isLight: Boolean): SeasonCapsuleTheme
}

open class SeasonThemeAdapter : SeasonThemePlugin {
    override fun capsuleTheme(isLight: Boolean): SeasonCapsuleTheme = SeasonCapsuleTheme()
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
