package app.listentogether.core.plugin

import androidx.compose.runtime.mutableStateOf
import app.listentogether.core.Log

/** 已加载插件的信息，给设置页显示。 */
data class PluginInfo(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val enabled: Boolean = true,
)

/**
 * 插件注册表。平台无关：桌面端由 [app.listentogether.platform.DesktopPluginLoader] 负责找 jar 并调用
 * [register]；Android 端以后可以换成别的加载方式，注册逻辑不用变。
 */
class PluginManager {

    private val _plugins = mutableStateOf<List<PluginInfo>>(emptyList())
    val plugins: List<PluginInfo> get() = _plugins.value

    /** 当前启用的房间聊天扩展；Compose 读取这个状态来显示聊天入口和面板。 */
    private val _roomChat = mutableStateOf<RoomChatPlugin?>(null)
    val roomChat: RoomChatPlugin? get() = _roomChat.value

    private val audioProcessors = mutableListOf<AudioProcessor>()
    private val lyricsProviders = mutableListOf<LyricsProvider>()

    /** 给播放器用的只读快照（避免并发修改）。 */
    fun audioProcessors(): List<AudioProcessor> = audioProcessors.toList()

    fun lyricsProviders(): List<LyricsProvider> = lyricsProviders.toList()

    fun register(plugin: LmtfPlugin, dataDir: String, appVersion: String): Boolean {
        if (_plugins.value.any { it.id == plugin.id }) {
            Log.i("plugin 跳过重复 id=${plugin.id}")
            return false
        }
        val context = Context(plugin.id, appVersion, dataDir)
        val chatBefore = _roomChat.value
        return runCatching {
            plugin.onLoad(context)
            _plugins.value = _plugins.value + PluginInfo(
                id = plugin.id,
                name = plugin.name,
                version = plugin.version,
                description = plugin.description,
            )
            Log.i("plugin 已加载 id=${plugin.id} name=${plugin.name} v=${plugin.version}")
            true
        }.getOrElse { error ->
            // onLoad 里可能已经注册了聊天扩展，随后才抛异常：别留下半启用的聊天入口。
            if (_roomChat.value !== chatBefore) _roomChat.value = chatBefore
            Log.e("plugin 加载失败 id=${plugin.id}", error)
            false
        }
    }

    private inner class Context(
        private val pluginId: String,
        override val appVersion: String,
        private val dataDirPath: String,
    ) : PluginContext {
        override val dataDir: String = dataDirPath

        override fun log(message: String) {
            Log.i("[$pluginId] $message")
        }

        override fun registerAudioProcessor(processor: AudioProcessor) {
            audioProcessors += processor
            Log.i("plugin [$pluginId] 注册音频处理器 ${processor.name}")
        }

        override fun registerLyricsProvider(provider: LyricsProvider) {
            lyricsProviders += provider
            Log.i("plugin [$pluginId] 注册歌词源 ${provider.name}")
        }

        override fun registerRoomChat(plugin: RoomChatPlugin) {
            if (_roomChat.value != null) {
                Log.i("plugin [$pluginId] 房间聊天扩展已被占用，忽略")
                return
            }
            val title = runCatching { plugin.title }.getOrDefault("聊天")
            _roomChat.value = plugin
            Log.i("plugin [$pluginId] 注册房间聊天 $title")
        }
    }
}

