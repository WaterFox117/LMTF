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

/** 某个插件 / 插件 jar 加载失败时的简短原因；设置页用它比“没有插件”更诚实。 */
data class PluginFailure(
    val source: String,
    val message: String,
)

/**
 * 插件注册表。平台无关：桌面端由 [app.listentogether.platform.DesktopPluginLoader] 负责找 jar 并调用
 * [register]；Android 端以后可以换成别的加载方式，注册逻辑不用变。
 */
class PluginManager {

    private val _plugins = mutableStateOf<List<PluginInfo>>(emptyList())
    val plugins: List<PluginInfo> get() = _plugins.value

    private val _failures = mutableStateOf<List<PluginFailure>>(emptyList())
    val failures: List<PluginFailure> get() = _failures.value

    /** 平台加载器 / 注册流程记录加载失败，设置页显示简短原因，完整堆栈在日志里。 */
    fun addFailure(source: String, error: Throwable) {
        val message = (error.message ?: error::class.simpleName ?: "未知错误")
            .lineSequence()
            .firstOrNull()
            ?.take(180)
            .orEmpty()
        _failures.value = _failures.value + PluginFailure(source, message)
    }

    /** 当前启用的房间聊天扩展；Compose 读取这个状态来决定房间卡片列表里要不要加「聊天」卡。 */
    private val _roomChat = mutableStateOf<RoomChatPlugin?>(null)
    val roomChat: RoomChatPlugin? get() = _roomChat.value

    /** 当前启用的房间互动扩展；Compose 读取这个状态来决定右键成员胶囊是否展开互动菜单。 */
    private val _roomInteraction = mutableStateOf<RoomInteractionPlugin?>(null)
    val roomInteraction: RoomInteractionPlugin? get() = _roomInteraction.value

    /** 当前启用的左侧 Dock 悬停提示扩展。 */
    private val _dockTooltip = mutableStateOf<DockTooltipPlugin?>(null)
    val dockTooltip: DockTooltipPlugin? get() = _dockTooltip.value

    /** 当前启用的音乐情绪沉浸背景扩展。 */
    private val _backdropMood = mutableStateOf<BackdropMoodPlugin?>(null)
    val backdropMood: BackdropMoodPlugin? get() = _backdropMood.value

    /** 实际扫描的插件目录（桌面端放在程序根目录，设置页直接显示这个路径）。 */
    private val _pluginsDir = mutableStateOf("")
    val pluginsDir: String get() = _pluginsDir.value

    fun setPluginsDir(path: String) {
        _pluginsDir.value = path
    }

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
        val interactionBefore = _roomInteraction.value
        val dockTooltipBefore = _dockTooltip.value
        val backdropMoodBefore = _backdropMood.value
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
            // onLoad 里可能已经注册了扩展，随后才抛异常：别留下半启用状态。
            if (_roomChat.value !== chatBefore) _roomChat.value = chatBefore
            if (_roomInteraction.value !== interactionBefore) _roomInteraction.value = interactionBefore
            if (_dockTooltip.value !== dockTooltipBefore) _dockTooltip.value = dockTooltipBefore
            if (_backdropMood.value !== backdropMoodBefore) _backdropMood.value = backdropMoodBefore
            addFailure(plugin.id, error)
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

        override fun registerRoomInteraction(plugin: RoomInteractionPlugin) {
            if (_roomInteraction.value != null) {
                Log.i("plugin [$pluginId] 房间互动扩展已被占用，忽略")
                return
            }
            val title = runCatching { plugin.title }.getOrDefault("互动")
            _roomInteraction.value = plugin
            Log.i("plugin [$pluginId] 注册房间互动 $title")
        }

        override fun registerDockTooltip(plugin: DockTooltipPlugin) {
            if (_dockTooltip.value != null) {
                Log.i("plugin [$pluginId] Dock 悬停提示扩展已被占用，忽略")
                return
            }
            val title = runCatching { plugin.title }.getOrDefault("左侧 Dock 悬停提示")
            _dockTooltip.value = plugin
            Log.i("plugin [$pluginId] 注册 Dock 悬停提示 $title")
        }

        override fun registerBackdropMood(plugin: BackdropMoodPlugin) {
            if (_backdropMood.value != null) {
                Log.i("plugin [$pluginId] 音乐情绪沉浸扩展已被占用，忽略")
                return
            }
            val title = runCatching { plugin.title }.getOrDefault("音乐情绪沉浸")
            _backdropMood.value = plugin
            Log.i("plugin [$pluginId] 注册音乐情绪沉浸 $title")
        }
    }
}

