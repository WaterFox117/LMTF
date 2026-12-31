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
 * 插件注册表。平台无关：支持按 pluginId 动态启用/禁用，无需重启即刻生效。
 */
class PluginManager {

    private val loadedPlugins = mutableListOf<PluginInfo>()
    private val disabledIds = mutableSetOf<String>()

    /** 每次插件注册或启停变更时自增，驱动读取扩展点的 Compose UI 立即重组。 */
    private val _revision = mutableStateOf(0)

    private val _plugins = mutableStateOf<List<PluginInfo>>(emptyList())
    val plugins: List<PluginInfo> get() = _plugins.value

    private val _failures = mutableStateOf<List<PluginFailure>>(emptyList())
    val failures: List<PluginFailure> get() = _failures.value

    private val roomChats = mutableListOf<Pair<String, RoomChatPlugin>>()
    private val roomInteractions = mutableListOf<Pair<String, RoomInteractionPlugin>>()
    private val dockTooltips = mutableListOf<Pair<String, DockTooltipPlugin>>()
    private val backdropMoods = mutableListOf<Pair<String, BackdropMoodPlugin>>()
    private val seasonThemes = mutableListOf<Pair<String, SeasonThemePlugin>>()
    private val audioProcessorsList = mutableListOf<Pair<String, AudioProcessor>>()
    private val lyricsProvidersList = mutableListOf<Pair<String, LyricsProvider>>()

    fun addFailure(source: String, error: Throwable) {
        val message = (error.message ?: error::class.simpleName ?: "未知错误")
            .lineSequence()
            .firstOrNull()
            ?.take(180)
            .orEmpty()
        _failures.value = _failures.value + PluginFailure(source, message)
    }

    @Synchronized
    fun isEnabled(pluginId: String): Boolean = pluginId !in disabledIds

    @Synchronized
    fun setDisabledPlugins(ids: Set<String>) {
        disabledIds.clear()
        disabledIds.addAll(ids)
        refreshSnapshotLocked()
    }

    @Synchronized
    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        if (enabled) disabledIds.remove(pluginId) else disabledIds.add(pluginId)
        refreshSnapshotLocked()
    }

    private fun refreshSnapshotLocked() {
        _plugins.value = loadedPlugins.map { info ->
            info.copy(enabled = info.id !in disabledIds)
        }
        _revision.value = _revision.value + 1
    }

    val roomChat: RoomChatPlugin?
        get() {
            _revision.value
            return synchronized(this) { roomChats.firstOrNull { it.first !in disabledIds }?.second }
        }

    val roomInteraction: RoomInteractionPlugin?
        get() {
            _revision.value
            return synchronized(this) { roomInteractions.firstOrNull { it.first !in disabledIds }?.second }
        }

    val dockTooltip: DockTooltipPlugin?
        get() {
            _revision.value
            return synchronized(this) { dockTooltips.firstOrNull { it.first !in disabledIds }?.second }
        }

    val backdropMood: BackdropMoodPlugin?
        get() {
            _revision.value
            return synchronized(this) { backdropMoods.firstOrNull { it.first !in disabledIds }?.second }
        }

    val seasonTheme: SeasonThemePlugin?
        get() {
            _revision.value
            return synchronized(this) { seasonThemes.firstOrNull { it.first !in disabledIds }?.second }
        }

    /** 实际扫描的插件目录（桌面端放在程序根目录，设置页直接显示这个路径）。 */
    private val _pluginsDir = mutableStateOf("")
    val pluginsDir: String get() = _pluginsDir.value

    fun setPluginsDir(path: String) {
        _pluginsDir.value = path
    }

    /** 给播放器用的只读快照（只含当前已启用的插件）。 */
    @Synchronized
    fun audioProcessors(): List<AudioProcessor> =
        audioProcessorsList.filter { it.first !in disabledIds }.map { it.second }

    @Synchronized
    fun lyricsProviders(): List<LyricsProvider> =
        lyricsProvidersList.filter { it.first !in disabledIds }.map { it.second }

    @Synchronized
    fun register(plugin: LmtfPlugin, dataDir: String, appVersion: String): Boolean {
        if (loadedPlugins.any { it.id == plugin.id }) {
            Log.i("plugin 跳过重复 id=${plugin.id}")
            return false
        }
        val context = Context(plugin.id, appVersion, dataDir)
        val chatSize = roomChats.size
        val interactSize = roomInteractions.size
        val dockSize = dockTooltips.size
        val moodSize = backdropMoods.size
        val seasonSize = seasonThemes.size
        val audioSize = audioProcessorsList.size
        val lyricsSize = lyricsProvidersList.size
        return runCatching {
            plugin.onLoad(context)
            loadedPlugins += PluginInfo(
                id = plugin.id,
                name = plugin.name,
                version = plugin.version,
                description = plugin.description,
                enabled = plugin.id !in disabledIds,
            )
            refreshSnapshotLocked()
            Log.i("plugin 已加载 id=${plugin.id} name=${plugin.name} v=${plugin.version} enabled=${plugin.id !in disabledIds}")
            true
        }.getOrElse { error ->
            while (roomChats.size > chatSize) roomChats.removeLast()
            while (roomInteractions.size > interactSize) roomInteractions.removeLast()
            while (dockTooltips.size > dockSize) dockTooltips.removeLast()
            while (backdropMoods.size > moodSize) backdropMoods.removeLast()
            while (seasonThemes.size > seasonSize) seasonThemes.removeLast()
            while (audioProcessorsList.size > audioSize) audioProcessorsList.removeLast()
            while (lyricsProvidersList.size > lyricsSize) lyricsProvidersList.removeLast()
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
            audioProcessorsList += pluginId to processor
            Log.i("plugin [$pluginId] 注册音频处理器 ${processor.name}")
        }

        override fun registerLyricsProvider(provider: LyricsProvider) {
            lyricsProvidersList += pluginId to provider
            Log.i("plugin [$pluginId] 注册歌词源 ${provider.name}")
        }

        override fun registerRoomChat(plugin: RoomChatPlugin) {
            roomChats += pluginId to plugin
            val title = runCatching { plugin.title }.getOrDefault("聊天")
            Log.i("plugin [$pluginId] 注册房间聊天 $title")
        }

        override fun registerRoomInteraction(plugin: RoomInteractionPlugin) {
            roomInteractions += pluginId to plugin
            val title = runCatching { plugin.title }.getOrDefault("互动")
            Log.i("plugin [$pluginId] 注册房间互动 $title")
        }

        override fun registerDockTooltip(plugin: DockTooltipPlugin) {
            dockTooltips += pluginId to plugin
            val title = runCatching { plugin.title }.getOrDefault("左侧 Dock 悬停提示")
            Log.i("plugin [$pluginId] 注册 Dock 悬停提示 $title")
        }

        override fun registerBackdropMood(plugin: BackdropMoodPlugin) {
            backdropMoods += pluginId to plugin
            val title = runCatching { plugin.title }.getOrDefault("音乐情绪沉浸")
            Log.i("plugin [$pluginId] 注册音乐情绪沉浸 $title")
        }

        override fun registerSeasonTheme(plugin: SeasonThemePlugin) {
            seasonThemes += pluginId to plugin
            val title = runCatching { plugin.title }.getOrDefault("季节主题")
            Log.i("plugin [$pluginId] 注册季节主题 $title")
        }
    }
}
