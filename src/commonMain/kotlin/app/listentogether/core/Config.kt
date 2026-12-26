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
    fun cacheSizeBytes(): Long
    fun clearCache()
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
    val roomPort: Int = 25888,
    val nickname: String = "",
    val accent: String = "pink",
    /** 主题：GLASS / DARK / LIGHT */
    val theme: String = "LIGHT",
    /** 界面字体家族名；空 = 默认 Sans Serif。 */
    val fontFamily: String = "",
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
    val islandOpacity: Float = 0.8f,
    /** 点击穿透：开启后鼠标直接落到灵动岛后面的窗口。 */
    val islandClickThrough: Boolean = false,
    /** 灵动岛整体缩放，0.8–1.4。 */
    val islandScale: Float = 1f,
    /** 切歌 / 暂停 / 继续时自动展开成卡片。 */
    val islandNotify: Boolean = true,
    /** 自动展开停留时长（毫秒）。 */
    val islandNotifyMs: Int = 3500,
    /** 点击胶囊的行为：restore（回到主窗口）/ console（展开控制台）。 */
    val islandClickAction: String = "restore",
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
