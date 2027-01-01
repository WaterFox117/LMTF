package app.listentogether.core

import app.listentogether.core.party.PartyDefaults
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 平台存储抽象。桌面端写入用户目录；以后 Android 端可以用 Context.filesDir 实现同一接口。
 */
interface Storage {
    fun appDir(): String
    fun readText(name: String): String?
    fun writeText(name: String, text: String)
    /** 返回一个缓存文件路径（父目录会被创建）。 */
    fun cachePath(name: String): String
    /** 当前实际生效的缓存目录。 */
    fun cacheDir(): String = "${appDir()}/cache"
    /** 当前缓存目录是否就是默认 `<appDir>/cache`。 */
    fun isDefaultCacheDir(): Boolean = true
    /** 更改自定义缓存目录；传 [DEFAULT_CACHE_DIR] 恢复默认 `<appDir>/cache`。返回目录是否可写生效。 */
    fun setCacheDir(path: String): Boolean = false
    fun cacheSizeBytes(): Long
    fun clearCache()

    companion object {
        const val DEFAULT_CACHE_DIR = "DEFAULT"
    }
}

@Serializable
data class AppConfig(
    val volume: Float = 0.8f,
    val neteaseCookie: String = "",
    val neteaseNickname: String = "",
    val neteaseAvatar: String = "",
    val qqCookie: String = "",
    val qqNickname: String = "",
    val qqAvatar: String = "",
    /** QQ 扫码登录的续期凭证（JSON）；旧版手动 Cookie 登录时为空。 */
    val qqRenewal: String = "",
    val lastSource: String = "NETEASE",
    /** 发现音乐页当前展示的音源：NETEASE / QQ。 */
    val homeSource: String = "NETEASE",
    /** 用户头像来源：NETEASE（网易云）/ QQ（QQ 音乐）。 */
    val avatarSource: String = "NETEASE",
    /** 是否在搜索页空态右侧展示已登录账号的自建歌单（关闭时零请求、零封面加载）。 */
    val showSearchUserPlaylists: Boolean = true,
    /** 双平台均登录时，搜索页默认展示哪一平台的自建歌单：AUTO（首个登录平台）/ NETEASE / QQ。 */
    val searchPlaylistSource: String = "AUTO",
    /** 记录用户最先登录的平台（NETEASE / QQ），用于双平台默认展示平台自动匹配。 */
    val firstLoginSource: String = "",
    val roomPort: Int = 25888,
    val nickname: String = "",
    val accent: String = "pink",
    /** 主题：GLASS / DARK / LIGHT */
    val theme: String = "LIGHT",
    /** 界面字体家族名；空 = 默认 Sans Serif。 */
    val fontFamily: String = "",
    /** 页面转场样式：STYLE_1 = 一式（旧版，默认），STYLE_2 = 二式（新版空间纵深转场）。 */
    val pageTransition: String = "STYLE_1",
    /** 舞台页当前播放到的歌词是否常驻显示灰底方框（默认开启）。 */
    val highlightActiveLyricBox: Boolean = true,
    /** 左侧 Dock 悬停提示插件设置（仅安装 dock-tooltip-plugin 后生效）。 */
    val dockTooltipEnabled: Boolean = true,
    val dockTooltipDelayMs: Int = 180,
    /** 音乐情绪沉浸插件设置（仅安装 mood-backdrop-plugin 后生效）。 */
    val moodBackdropEnabled: Boolean = true,
    val moodBackdropIntensity: Float = 1.0f,
    /** 季节主题装扮插件设置（仅安装并启用季节插件如 season-snow-plugin 后生效）。 */
    val seasonThemeEnabled: Boolean = true,
    val seasonSnowDensity: Float = 1.0f,
    /** 在设置中手动禁用的插件 ID 列表（实时生效，无需删除 jar）。 */
    val disabledPlugins: List<String> = emptyList(),
    /** 自定义缓存目录；空串表示使用默认 `<appDir>/cache`。 */
    val cacheDir: String = "",
    /** 按下播放/恢复前先送出极短静音流唤醒休眠中的蓝牙耳机，避免前奏被吞。 */
    val bluetoothWakeupEnabled: Boolean = true,
    val quality: String = "exhigh",
    /** 设置页上次停留的分组（账号/播放/外观/一起听/关于）。 */
    val settingsSection: Int = 0,
    val showLyricsOnPlayer: Boolean = true,
    /** 舞台页没有歌曲播放时隐藏返回按钮；有歌曲播放时不受影响。 */
    val hideStageBackWhenEmpty: Boolean = false,
    /** 播放时最小化窗口，在屏幕顶部显示灵动岛。 */
    val islandOnMinimize: Boolean = true,
    /** 灵动岛背景：glass（半透明深色玻璃）/ black（纯黑）。 */
    val islandBackground: String = "glass",
    /** 玻璃背景的不透明度 0.4–1；纯黑背景时忽略。 */
    val islandOpacity: Float = 0.90f,
    /** 信息卡展开态是否在歌名下方显示歌手名（默认关，控制台始终不显示）。 */
    val islandInfoShowArtist: Boolean = false,
    /** 点击穿透：开启后鼠标直接落到灵动岛后面的窗口。 */
    val islandClickThrough: Boolean = false,
    /** 灵动岛整体缩放，0.8–1.4（默认 0.85f 对应设置页「小」）。 */
    val islandScale: Float = 0.85f,
    /** 切歌 / 暂停 / 继续时自动展开成卡片。 */
    val islandNotify: Boolean = true,
    /** 自动展开停留时长（毫秒）。 */
    val islandNotifyMs: Int = 3500,
    /** 点击胶囊的行为：console（默认，展开控制台）/ restore（回到主窗口）。 */
    val islandClickAction: String = "console",
    /** Java Sound Mixer 名称 / `asio:<驱动名>`；空 = 系统默认设备 */
    val audioDevice: String = "",
    /** 独占模式：只列出 ASIO 输出设备（ASIO 本身会独占声卡） */
    val audioExclusive: Boolean = false,
    /** 房间服务器地址，例如 ws://1.2.3.4:8848 */
    val serverUrl: String = PartyDefaults.SERVER_URL,
) {
    fun sourceOrDefault(): MusicSource =
        runCatching { MusicSource.valueOf(lastSource) }.getOrDefault(MusicSource.NETEASE)
}

@Serializable
data class AccountBundle(
    val neteaseCookie: String = "",
    val neteaseNickname: String = "",
    val neteaseAvatar: String = "",
    val qqCookie: String = "",
    val qqNickname: String = "",
    val qqAvatar: String = "",
    val qqRenewal: String = "",
)

class ConfigManager(private val storage: Storage) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun load(): AppConfig {
        val raw = storage.readText("config.json") ?: return AppConfig()
        return runCatching { json.decodeFromString<AppConfig>(raw) }.getOrElse { error ->
            Log.e("config.load 失败，使用默认配置", error)
            AppConfig()
        }
    }

    fun save(config: AppConfig) {
        runCatching { storage.writeText("config.json", json.encodeToString(AppConfig.serializer(), config)) }
            .onSuccess {
                Log.i("config.saved dir=${storage.appDir()} cookie=${config.neteaseCookie.length} qq=${config.qqCookie.length}")
            }
            .onFailure { error -> Log.e("config.save 失败 dir=${storage.appDir()}", error) }
    }
}
