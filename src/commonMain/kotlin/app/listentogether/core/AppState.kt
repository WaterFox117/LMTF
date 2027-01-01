package app.listentogether.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.listentogether.core.net.Http
import app.listentogether.core.party.PartyService
import app.listentogether.core.party.PartyTab
import app.listentogether.core.party.RoomCard
import app.listentogether.core.party.PartyTrackResolver
import app.listentogether.core.party.TrackRef
import app.listentogether.core.platform.ImageLoader
import app.listentogether.core.platform.Platform
import app.listentogether.core.platform.QrRenderer
import app.listentogether.core.player.AudioEngine
import app.listentogether.core.player.PlaybackController
import app.listentogether.core.source.netease.NeteaseApi
import app.listentogether.core.source.netease.NeteaseQrLogin
import app.listentogether.core.source.qq.QqApi
import app.listentogether.core.source.qq.QqQrLogin
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * 应用状态。UI 只读这里的 Compose 状态，操作通过方法发起。
 */
class AppState(
    val storage: Storage,
    val http: Http,
    val images: ImageLoader,
    val qrRenderer: QrRenderer,
    val audio: AudioEngine,
    private val serverParty: PartyService,
    initialConfig: AppConfig,
    /** 第三方插件；桌面端启动时扫描 plugins 目录后传入。 */
    val plugins: app.listentogether.core.plugin.PluginManager = app.listentogether.core.plugin.PluginManager(),
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val netease = NeteaseApi(http)
    val qq = QqApi(http)
    private val configManager = ConfigManager(storage)
    private val userPlaylistsCache = UserPlaylistsCache(storage)

    var config by mutableStateOf(initialConfig)
        private set

    val player = PlaybackController(
        audio = audio,
        netease = netease,
        qq = qq,
        storage = storage,
        scope = scope,
        initialVolume = initialConfig.volume,
        initialQuality = initialConfig.quality,
        onNotice = { message -> toast(message, ToastKind.ERROR) },
        onInfo = { message -> toast(message, ToastKind.INFO) },
        plugins = plugins,
    )

    val login: NeteaseQrLogin
    val qqLogin: QqQrLogin

    /** 一起听唯一的房间服务端连接。 */
    val party: PartyService = serverParty

    /** 大厅右上角的 公共房间 / 私人房间 切换；每次启动默认停在公共房间。 */
    var partyTab by mutableStateOf(PartyTab.PUBLIC)

    private var _page by mutableStateOf<Page>(Page.Stage)

    /** 从哪一页进入舞台；舞台页右上角的返回按钮据此回到歌单 / 搜索等原页面。 */
    var stageBackPage by mutableStateOf<Page?>(null)
        private set

    /** 从哪一页进入歌单详情；歌单页的返回入口据此回到搜索 / 曲库等原页面。 */
    var playlistBackPage by mutableStateOf<Page?>(null)
        private set

    var page: Page
        get() = _page
        set(value) {
            if (value is Page.Stage && _page !is Page.Stage) stageBackPage = _page
            if (value is Page.PlaylistDetail && _page !is Page.PlaylistDetail) playlistBackPage = _page
            _page = value
        }

    fun backFromStage() {
        val target = stageBackPage ?: Page.Home
        stageBackPage = null
        _page = target
    }

    fun backFromPlaylist() {
        val target = playlistBackPage ?: Page.Home
        playlistBackPage = null
        _page = target
    }

    var home by mutableStateOf(
        HomeUiState(
            source = runCatching { MusicSource.valueOf(initialConfig.homeSource) }.getOrDefault(MusicSource.NETEASE),
        ),
    )
    var search by mutableStateOf(SearchUiState(source = initialConfig.sourceOrDefault()))
    var playlistUi by mutableStateOf(PlaylistUiState())
    var userPlaylistsBySource by mutableStateOf<Map<MusicSource, List<Playlist>>>(emptyMap())
        private set
    var userPlaylistsLoadingSource by mutableStateOf<MusicSource?>(null)
        private set
    var userPlaylistsErrorBySource by mutableStateOf<Map<MusicSource, String>>(emptyMap())
        private set
    private var userPlaylistsLoadedSources = emptySet<MusicSource>()

    val userPlaylists: List<Playlist>
        get() = userPlaylistsFor(search.source)

    val userPlaylistsLoading: Boolean
        get() = userPlaylistsLoadingSource == search.source

    var queueOpen by mutableStateOf(false)
    var nowPlayingOpen by mutableStateOf(false)
    /** 房间左侧当前显示的内容卡；装了客户端聊天插件时可以在队列 / 聊天之间切换。 */
    var roomCard by mutableStateOf(RoomCard.QUEUE)
    /** 聊天输入框草稿：切到队列卡再切回来不会丢。 */
    var roomChatDraft by mutableStateOf("")
    /** 已经播放过的房间互动事件 id（挂在会话级，切到其他页面再切回房间不会重播旧特效）。 */
    val seenInteractionIds: LinkedHashSet<String> = LinkedHashSet()
    var loginOpen by mutableStateOf(false)
    var loginTab by mutableStateOf(0) // 0 = 网易云扫码，1 = QQ 扫码
    /** 主题 key：GLASS / DARK / LIGHT */
    var themeKey by mutableStateOf(initialConfig.theme)
        private set
    /** Compose 可观察的登录态：CookieJar 本身不是 State，直接用 netease.loggedIn 不会触发重组。 */
    var neteaseLoggedIn by mutableStateOf(initialConfig.neteaseCookie.isNotBlank())
        private set
    var qqLoggedIn by mutableStateOf(initialConfig.qqCookie.isNotBlank())
        private set
    var publicIp by mutableStateOf<String?>(null)
    var cacheBytes by mutableStateOf(0L)

    val toasts = mutableStateListOf<ToastMessage>()
    private var toastSeq = 0L
    private var searchJob: Job? = null
    private var saveJob: Job? = null
    private var homeJob: Job? = null
    private var qqRenewJob: Job? = null
    private var neteaseProfileJob: Job? = null
    private var playlistJob: Job? = null
    private var qqProfileJob: Job? = null
    /** 网易云 / QQ 登录态版本号：登录 / 导入 / 退出时 +1，旧请求回来发现版本变了就不再写回。 */
    private var neteaseSession = 0
    private var qqSession = 0
    private var qqProfileVersion = 0
    /** 用户歌单加载版本号：切换登录态 / 来源 / 开关时 +1，作废在途请求。 */
    private var userPlaylistsVersion = 0

    init {
        TrackMetaCache.attach(storage)
        if (initialConfig.cacheDir.isNotBlank()) storage.setCacheDir(initialConfig.cacheDir)
        plugins.setDisabledPlugins(initialConfig.disabledPlugins.toSet())
        AppColors.applyFont(initialConfig.fontFamily)
        audio.setOutputDevice(initialConfig.audioDevice)
        audio.setBluetoothWakeupEnabled(initialConfig.bluetoothWakeupEnabled)
        // 兼容单独的 Cookie 文件：config.json 写入失败或被清理时仍能保持登录。
        val savedNeteaseCookie = config.neteaseCookie.ifBlank { storage.readText("netease_cookie.txt").orEmpty() }
        if (savedNeteaseCookie.isNotBlank() && config.neteaseCookie.isBlank()) {
            config = config.copy(neteaseCookie = savedNeteaseCookie)
        }
        val savedQqCookie = config.qqCookie.ifBlank { storage.readText("qq_cookie.txt").orEmpty() }
        if (savedQqCookie.isNotBlank() && config.qqCookie.isBlank()) {
            config = config.copy(qqCookie = savedQqCookie)
        }
        // 没有 Cookie 就是未登录：旧版本里晚到的资料同步可能把昵称 / 头像留在配置里，启动时一并清掉。
        var scrub = false
        if (savedNeteaseCookie.isBlank() &&
            (config.neteaseCookie.isNotBlank() || config.neteaseNickname.isNotBlank() || config.neteaseAvatar.isNotBlank())
        ) {
            config = config.copy(neteaseCookie = "", neteaseNickname = "", neteaseAvatar = "")
            scrub = true
        }
        if (savedQqCookie.isBlank() &&
            (config.qqCookie.isNotBlank() || config.qqNickname.isNotBlank() || config.qqAvatar.isNotBlank() || config.qqRenewal.isNotBlank())
        ) {
            config = config.copy(qqCookie = "", qqNickname = "", qqAvatar = "", qqRenewal = "")
            scrub = true
        }
        netease.setCookie(savedNeteaseCookie)
        qq.setCookie(savedQqCookie)
        qq.setRenewal(config.qqRenewal)
        neteaseLoggedIn = netease.loggedIn
        qqLoggedIn = qq.loggedIn
        // 兼容老配置：尚未记录首个登录平台时，按当前已登录平台补齐，优先尊重仅登录单一平台的用户。
        if (config.firstLoginSource.isBlank() ||
            (config.firstLoginSource.equals("NETEASE", ignoreCase = true) && !neteaseLoggedIn) ||
            (config.firstLoginSource.equals("QQ", ignoreCase = true) && !qqLoggedIn)
        ) {
            val inferred = when {
                neteaseLoggedIn && !qqLoggedIn -> "NETEASE"
                qqLoggedIn && !neteaseLoggedIn -> "QQ"
                neteaseLoggedIn && qqLoggedIn -> config.lastSource.uppercase().takeIf { it == "QQ" || it == "NETEASE" } ?: "NETEASE"
                else -> ""
            }
            if (inferred != config.firstLoginSource) {
                config = config.copy(firstLoginSource = inferred)
                scrub = true
            }
        }
        if (scrub) saveConfigNow()
        // 开启搜索页歌单展示时，初始搜索平台默认对齐到默认展示平台（单账号即已登录平台，双账号按设置）。
        if (config.showSearchUserPlaylists) {
            defaultSearchPlaylistSource?.let { defaultSource ->
                if (search.source != defaultSource) {
                    search = search.copy(source = defaultSource)
                }
            }
        }
        Log.i("init appDir=${storage.appDir()} cookieLen=${savedNeteaseCookie.length} loggedIn=${netease.loggedIn} nickname=${config.nickname}")

        login = NeteaseQrLogin(netease, qrRenderer, scope) { cookie, name ->
            resetNeteaseSession()
            player.forgetResolvedUrls(MusicSource.NETEASE)
            runCatching { storage.writeText("netease_cookie.txt", cookie) }
                .onFailure { Log.e("netease_cookie.txt 写入失败", it) }
            Log.i("netease login success name=$name cookieLen=${cookie.length}")
            val nextFirst = resolveFirstLoginAfterSignIn(MusicSource.NETEASE)
            config = config.copy(
                neteaseCookie = cookie,
                neteaseNickname = name,
                neteaseAvatar = netease.avatarUrl,
                firstLoginSource = nextFirst,
            )
            saveConfigNow()
            neteaseLoggedIn = netease.loggedIn
            toast("已登录网易云音乐：$name", ToastKind.SUCCESS)
            onUserPlaylistAuthChanged(MusicSource.NETEASE, signedIn = true)
            loginOpen = false
        }
        qqLogin = QqQrLogin(qq, http, images, qrRenderer, scope) { cookie, name ->
            resetQqProfileSync()
            player.forgetResolvedUrls(MusicSource.QQ)
            Log.i("QQ login success name=$name cookieLen=${cookie.length}")
            runCatching { storage.writeText("qq_cookie.txt", cookie) }
                .onFailure { Log.e("qq_cookie.txt 写入失败", it) }
            val nextFirst = resolveFirstLoginAfterSignIn(MusicSource.QQ)
            config = config.copy(
                qqCookie = cookie,
                qqNickname = name,
                qqAvatar = qq.avatarUrl,
                qqRenewal = qq.renewalJson(),
                firstLoginSource = nextFirst,
            )
            qqLoggedIn = qq.loggedIn
            saveConfigNow()
            startQqRenewal()
            toast("已登录 QQ 音乐：$name", ToastKind.SUCCESS)
            onUserPlaylistAuthChanged(MusicSource.QQ, signedIn = true)
            loginOpen = false
        }

        serverParty.updateServerConfig(config.serverUrl)
        // 房间消息只传歌曲身份（source/id/mediaId）：展示信息先查本地缓存，
        // 缓存没有再按 ID 回源平台详情接口，回源结果同样写回缓存。封面 URL 不进消息。
        val trackResolver = object : PartyTrackResolver {
            override suspend fun resolveOne(source: MusicSource, id: String, mediaId: String): Track? {
                if (id.isBlank()) return null
                TrackMetaCache.find(source, id)?.let { return it }
                val track = runCatching {
                    when (source) {
                        MusicSource.NETEASE -> netease.songDetails(listOf(id)).firstOrNull()
                        MusicSource.QQ -> qq.songDetail(id, mediaId)
                    }
                }.getOrNull() ?: return null
                TrackMetaCache.remember(track)
                return track
            }

            override suspend fun resolveMany(refs: List<TrackRef>): List<Track> {
                if (refs.isEmpty()) return emptyList()
                val resolved = arrayOfNulls<Track>(refs.size)
                val misses = mutableListOf<Int>()
                refs.forEachIndexed { index, ref ->
                    val source = runCatching { MusicSource.valueOf(ref.source) }.getOrNull()
                    val cached = source?.let { TrackMetaCache.find(it, ref.id) }
                    if (cached != null) resolved[index] = cached else misses += index
                }
                misses.groupBy { refs[it].source }.forEach { (sourceName, indexes) ->
                    val source = runCatching { MusicSource.valueOf(sourceName) }.getOrNull() ?: return@forEach
                    when (source) {
                        MusicSource.NETEASE -> indexes.chunked(100).forEach { chunk ->
                            val found = runCatching { netease.songDetails(chunk.map { refs[it].id }) }
                                .getOrDefault(emptyList())
                            val byId = found.associateBy { it.id }
                            chunk.forEach { i -> resolved[i] = byId[refs[i].id] }
                        }
                        // QQ 没有稳定的批量详情接口：队列回查设上限，其余先用身份占位，播到时再补。
                        MusicSource.QQ -> indexes.take(40).forEach { i ->
                            resolved[i] = resolveOne(source, refs[i].id, refs[i].mediaId)
                        }
                    }
                }
                return refs.mapIndexed { index, ref ->
                    resolved[index] ?: Track(
                        source = runCatching { MusicSource.valueOf(ref.source) }.getOrDefault(MusicSource.NETEASE),
                        id = ref.id,
                        name = "",
                        artists = "",
                        mediaId = ref.mediaId,
                    )
                }
            }
        }
        serverParty.setTrackResolver(trackResolver)
        serverParty.attach(player)
        party.attach(player)
        player.attachParty(party)

        cacheBytes = runCatching { storage.cacheSizeBytes() }.getOrDefault(0L)
        loadHome()
        if (netease.loggedIn) syncNeteaseAccount()
        if (qq.loggedIn && (config.qqNickname.isBlank() || config.qqNickname == "QQ 用户" || config.qqAvatar.isBlank())) {
            syncQqProfile()
        }
        startQqRenewal()
    }

    // ---------------------------------------------------------------- 配置

    fun saveConfig() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(350)
            saveConfigNow()
        }
    }

    private fun saveConfigNow() {
        configManager.save(config)
    }

    fun setVolume(volume: Float) {
        player.setVolume(volume)
        config = config.copy(volume = volume)
        saveConfig()
    }

    fun flushConfig() {
        saveConfigNow()
        TrackMetaCache.flush()
    }

    fun setNickname(name: String) {
        config = config.copy(nickname = name.take(24))
        saveConfig()
    }

    fun hostRoomPortSave(port: Int) {
        config = config.copy(roomPort = port)
        saveConfigNow()
        toast("端口已保存：$port", ToastKind.SUCCESS)
    }

    /** 房间服务器地址；保存后立即用于下一次连接。 */
    fun setServerUrl(url: String) {
        val clean = url.trim()
        if (clean == config.serverUrl) return
        config = config.copy(serverUrl = clean)
        serverParty.updateServerConfig(clean)
        saveConfigNow()
        toast("服务器地址已保存", ToastKind.SUCCESS)
    }

    /** 设置页「房间服务器 → 测试连接」：请求服务器的 `/health`。 */
    fun testServerConnection(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) {
            toast("先填服务器地址，例如 ws://1.2.3.4:8848", ToastKind.ERROR)
            return
        }
        serverParty.updateServerConfig(clean)
        scope.launch {
            toast("正在测试 $clean …", ToastKind.INFO)
            serverParty.testConnection()
                .onSuccess { toast(it, ToastKind.SUCCESS) }
                .onFailure { error ->
                    toast("服务器连接失败：${error.message ?: "连不上"}", ToastKind.ERROR)
                }
        }
    }

    /**
     * 进入「一起听」时静默探测服务器，不弹 toast，结果交给页面展示。
     * 用已保存的 serverUrl；从设置页保存后回到「一起听」会重新探测。
     */
    suspend fun probePartyServer(): Result<String> {
        val clean = config.serverUrl.trim()
        if (clean.isBlank()) return Result.failure(Exception("还没有填写服务器地址"))
        serverParty.updateServerConfig(clean)
        return serverParty.testConnection()
    }

    /** 服务器重新可用后，把上一次断线留下的错误卡片清掉。 */
    fun clearPartyError() {
        party.clearError()
    }

    /** 轮播图真正要显示时再下载对应图片，避免进入房间就把所有图拉下来。 */
    fun ensureNoticeImage(hash: String) {
        party.ensureNoticeImage(hash)
    }

    /** 从「一起听」跳到 设置 → 一起听（「房间服务器」就在这一组）。 */
    fun openPartyServerSettings() {
        setSettingsSection(3)
        page = Page.Settings
    }

    fun setAudioDevice(deviceId: String) {
        config = config.copy(audioDevice = deviceId)
        audio.setOutputDevice(deviceId)
        saveConfigNow()
        val position = player.state.value.positionMs
        if (player.state.value.current != null) player.seekTo(position)
        toast(
            if (deviceId.isBlank()) "已切换为系统默认音频设备" else "音频输出已切换：$deviceId",
            ToastKind.SUCCESS,
        )
    }

    fun setAudioExclusive(enabled: Boolean) {
        if (config.audioExclusive == enabled) return
        val isAsio = config.audioDevice.startsWith("asio:")
        val nextDevice = if (enabled == isAsio) config.audioDevice else ""
        config = config.copy(audioExclusive = enabled, audioDevice = nextDevice)
        audio.setOutputDevice(nextDevice)
        saveConfigNow()
        if (player.state.value.current != null) player.seekTo(player.state.value.positionMs)
        toast(
            if (enabled) "已开启独占模式（ASIO），请选择 ASIO 输出设备" else "已关闭独占模式",
            ToastKind.INFO,
        )
    }

    fun setTheme(key: String) {
        if (themeKey == key) return
        themeKey = key
        config = config.copy(theme = key)
        AppColors.apply(AppTheme.fromKey(key))
        saveConfigNow()
    }

    /** 切换界面字体；空字符串恢复默认 Sans Serif。 */
    fun setFontFamily(name: String) {
        val clean = name.trim().take(80)
        if (clean == config.fontFamily) return
        config = config.copy(fontFamily = clean)
        AppColors.applyFont(clean)
        saveConfigNow()
        toast(
            if (clean.isBlank()) "已恢复默认字体" else "字体已切换：$clean",
            ToastKind.SUCCESS,
        )
    }

    fun setQuality(quality: String) {
        config = config.copy(quality = quality)
        player.setQuality(quality)
        saveConfig()
    }

    /** 播放页没有歌曲时是否隐藏返回按钮。 */
    fun setHideStageBackWhenEmpty(hide: Boolean) {
        if (config.hideStageBackWhenEmpty == hide) return
        config = config.copy(hideStageBackWhenEmpty = hide)
        saveConfig()
    }

    /** 切换页面转场风格：STYLE_1 = 一式（旧版，默认），STYLE_2 = 二式（新版）。 */
    fun setPageTransition(style: String) {
        val next = if (style == "STYLE_2") "STYLE_2" else "STYLE_1"
        if (config.pageTransition == next) return
        config = config.copy(pageTransition = next)
        saveConfigNow()
    }

    /** 舞台页当前播放到的歌词行是否常驻显示圆角灰底方框。 */
    fun setHighlightActiveLyricBox(show: Boolean) {
        if (config.highlightActiveLyricBox == show) return
        config = config.copy(highlightActiveLyricBox = show)
        saveConfig()
    }

    fun setDockTooltipEnabled(enabled: Boolean) {
        if (config.dockTooltipEnabled == enabled) return
        config = config.copy(dockTooltipEnabled = enabled)
        saveConfig()
    }

    fun setDockTooltipDelayMs(delayMs: Int) {
        val clamped = delayMs.coerceIn(0, 1000)
        if (config.dockTooltipDelayMs == clamped) return
        config = config.copy(dockTooltipDelayMs = clamped)
        saveConfig()
    }

    fun setMoodBackdropEnabled(enabled: Boolean) {
        if (config.moodBackdropEnabled == enabled) return
        config = config.copy(moodBackdropEnabled = enabled)
        saveConfig()
    }

    fun setMoodBackdropIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0.4f, 1.6f)
        if (kotlin.math.abs(config.moodBackdropIntensity - clamped) < 0.01f) return
        config = config.copy(moodBackdropIntensity = clamped)
        saveConfig()
    }

    fun setSeasonThemeEnabled(enabled: Boolean) {
        if (config.seasonThemeEnabled == enabled) return
        config = config.copy(seasonThemeEnabled = enabled)
        saveConfig()
    }

    fun setSeasonSnowDensity(density: Float) {
        val clamped = density.coerceIn(0.5f, 1.6f)
        if (kotlin.math.abs(config.seasonSnowDensity - clamped) < 0.01f) return
        config = config.copy(seasonSnowDensity = clamped)
        saveConfig()
    }

    fun setBluetoothWakeupEnabled(enabled: Boolean) {
        if (config.bluetoothWakeupEnabled == enabled) return
        config = config.copy(bluetoothWakeupEnabled = enabled)
        audio.setBluetoothWakeupEnabled(enabled)
        saveConfigNow()
    }

    /** 实时启用或禁用某个已加载插件，立即对界面和音频处理器生效并落盘。 */
    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        val nextDisabled = config.disabledPlugins.toMutableSet()
        if (enabled) nextDisabled.remove(pluginId) else nextDisabled.add(pluginId)
        val sorted = nextDisabled.sorted()
        if (sorted == config.disabledPlugins) return
        config = config.copy(disabledPlugins = sorted)
        plugins.setPluginEnabled(pluginId, enabled)
        runCatching { audio.setAudioProcessors(plugins.audioProcessors()) }
        saveConfigNow()
        val label = plugins.plugins.firstOrNull { it.id == pluginId }?.name ?: pluginId
        toast(if (enabled) "已启用插件：$label" else "已禁用插件：$label", ToastKind.INFO)
    }

    /** 更改缓存目录；传入空字符串或 [Storage.DEFAULT_CACHE_DIR] 恢复默认 `<appDir>/cache`。 */
    fun setCacheDir(path: String) {
        val clean = path.trim()
        val restoreBuiltIn = clean.isBlank() || clean.equals(Storage.DEFAULT_CACHE_DIR, ignoreCase = true)
        val storageTarget = if (restoreBuiltIn) Storage.DEFAULT_CACHE_DIR else clean
        if (!storage.setCacheDir(storageTarget)) {
            toast("所选缓存目录不可写，请换一个目录", ToastKind.ERROR)
            return
        }
        config = config.copy(cacheDir = if (restoreBuiltIn) Storage.DEFAULT_CACHE_DIR else clean)
        saveConfigNow()
        refreshCacheSize()
        toast(
            if (restoreBuiltIn) "已恢复默认缓存目录：${storage.cacheDir()}" else "缓存目录已更新：${storage.cacheDir()}",
            ToastKind.SUCCESS,
        )
    }

    /** 弹出系统文件夹选择器来修改缓存目录。 */
    fun pickCacheDir() {
        val current = storage.cacheDir()
        scope.launch {
            val chosen = kotlinx.coroutines.withContext(Dispatchers.IO) {
                Platform.chooseDirectory("选择缓存目录", current)
            }
            if (!chosen.isNullOrBlank()) setCacheDir(chosen)
        }
    }

    /** 播放时最小化窗口是否显示灵动岛。桌面端窗口层直接读 config，改完立刻生效。 */
    fun setIslandOnMinimize(enabled: Boolean) {
        if (config.islandOnMinimize == enabled) return
        config = config.copy(islandOnMinimize = enabled)
        saveConfigNow()
        toast(if (enabled) "已开启灵动岛" else "已关闭灵动岛", ToastKind.SUCCESS)
    }

    /** 灵动岛的外观 / 行为设置：一次改一个字段，走 350ms 防抖落盘。 */
    fun updateIsland(transform: (AppConfig) -> AppConfig) {
        val next = transform(config)
        if (next == config) return
        config = next
        saveConfig()
    }

    /** 记住设置页停留的分组，下次打开还在同一页。 */
    fun setSettingsSection(index: Int) {
        if (config.settingsSection == index) return
        config = config.copy(settingsSection = index)
        saveConfig()
    }

    // ---------------------------------------------------------------- 首页

    /** 按用户在「设置 → 账号」中选定的平台返回当前用户头像 URL。 */
    val currentAvatarUrl: String
        get() = if (config.avatarSource.equals("QQ", ignoreCase = true)) {
            if (qqLoggedIn) config.qqAvatar else ""
        } else {
            if (neteaseLoggedIn) config.neteaseAvatar else ""
        }

    fun setAvatarSource(source: String) {
        val next = if (source.equals("QQ", ignoreCase = true)) "QQ" else "NETEASE"
        if (config.avatarSource.equals(next, ignoreCase = true)) return
        config = config.copy(avatarSource = next)
        saveConfigNow()
    }

    fun toggleHomeSource() {
        val next = if (home.source == MusicSource.NETEASE) MusicSource.QQ else MusicSource.NETEASE
        config = config.copy(homeSource = next.name)
        saveConfigNow()
        loadHome(next)
    }

    fun loadHome(source: MusicSource = home.source) {
        // 切换或刷新时取消上一次请求：即使它卡在网络里，按钮也不会被 loading 永久锁死。
        homeJob?.cancel()
        home = home.copy(source = source, loading = true, error = null)
        homeJob = scope.launch {
            val result = runCatching {
                when (source) {
                    MusicSource.NETEASE -> {
                        val recommended = netease.recommendPlaylists(12)
                        val neteaseTops = netease.toplists().take(6)
                        recommended to neteaseTops
                    }
                    MusicSource.QQ -> {
                        val recommended = qq.recommendPlaylists(12)
                        val qqTops = qq.toplists()
                        recommended to qqTops
                    }
                }
            }
            home = result.fold(
                onSuccess = { (rec, tops) ->
                    HomeUiState(
                        source = source,
                        playlists = rec,
                        toplists = tops,
                        loading = false,
                        error = if (rec.isEmpty()) "推荐歌单加载失败，请检查网络后重试" else null,
                    )
                },
                onFailure = { e ->
                    HomeUiState(
                        source = source,
                        loading = false,
                        error = e.message ?: "加载失败，请检查网络",
                    )
                },
            )
        }
    }

    // ---------------------------------------------------------------- 搜索

    fun updateSearchQuery(text: String) {
        search = search.copy(query = text)
        searchJob?.cancel()
        if (text.isBlank()) {
            search = search.copy(results = emptyList(), playlists = emptyList(), searched = false, error = null, loading = false)
            return
        }
        searchJob = scope.launch {
            delay(420)
            performSearch()
        }
    }

    fun switchSearchSource(source: MusicSource) {
        if (search.source == source) return
        search = search.copy(
            source = source,
            results = emptyList(),
            playlists = emptyList(),
            searched = false,
            error = null,
            loading = false,
        )
        config = config.copy(lastSource = source.name)
        saveConfig()
        if (search.query.isNotBlank()) {
            performSearch()
        } else if (config.showSearchUserPlaylists && page is Page.Search) {
            ensureSearchUserPlaylistsLoaded(source)
        }
    }

    fun switchSearchKind(kind: SearchKind) {
        if (search.kind == kind) return
        search = search.copy(
            kind = kind,
            results = emptyList(),
            playlists = emptyList(),
            searched = false,
            error = null,
            loading = false,
        )
        if (search.query.isNotBlank()) performSearch()
    }

    fun performSearch() {
        val query = search.query.trim()
        if (query.isEmpty()) return
        val source = search.source
        val kind = search.kind
        search = search.copy(loading = true, error = null, searched = true)
        scope.launch {
            if (kind == SearchKind.PLAYLIST) {
                val result = runCatching {
                    when (source) {
                        MusicSource.NETEASE -> netease.searchPlaylists(query, 20)
                        MusicSource.QQ -> qq.searchPlaylists(query, 20)
                    }
                }
                if (search.source != source || search.kind != kind || search.query.trim() != query) return@launch
                search = result.fold(
                    onSuccess = { playlists -> search.copy(playlists = playlists, loading = false) },
                    onFailure = { search.copy(loading = false, error = it.message ?: "搜索失败") },
                )
            } else {
                val result = runCatching {
                    when (source) {
                        MusicSource.NETEASE -> netease.search(query, 50)
                        MusicSource.QQ -> qq.search(query, 50)
                    }
                }
                if (search.source != source || search.kind != kind || search.query.trim() != query) return@launch
                search = result.fold(
                    onSuccess = { tracks ->
                        TrackMetaCache.rememberAll(tracks)
                        search.copy(results = tracks, loading = false)
                    },
                    onFailure = { search.copy(loading = false, error = it.message ?: "搜索失败") },
                )
            }
        }
    }

    // ---------------------------------------------------------------- 歌单

    fun openPlaylist(playlist: Playlist) {
        page = Page.PlaylistDetail(playlist)
        playlistUi = PlaylistUiState(playlist = playlist, loading = true)
        scope.launch {
            val result = runCatching {
                when (playlist.source) {
                    MusicSource.NETEASE -> netease.playlistTracks(playlist.id)
                    MusicSource.QQ -> qq.playlistTracks(playlist.id)
                }
            }
            playlistUi = result.fold(
                onSuccess = { tracks ->
                    TrackMetaCache.rememberAll(tracks)
                    PlaylistUiState(playlist = playlist, tracks = tracks, loading = false)
                },
                onFailure = {
                    PlaylistUiState(
                        playlist = playlist,
                        loading = false,
                        error = it.message ?: "歌单加载失败",
                    )
                },
            )
        }
    }

    fun playPlaylist(playlist: Playlist) {
        val ps = party.state.value
        if (ps.inRoom && !ps.isHost) {
            toast("仅房主可替换整个房间队列", ToastKind.ERROR)
            return
        }
        if (playlistUi.playlist?.id == playlist.id && playlistUi.tracks.isNotEmpty()) {
            player.playPlaylist(playlistUi.tracks, 0)
        } else {
            scope.launch {
                val tracks = runCatching {
                    when (playlist.source) {
                        MusicSource.NETEASE -> netease.playlistTracks(playlist.id)
                        MusicSource.QQ -> qq.playlistTracks(playlist.id)
                    }
                }.getOrElse {
                    toast(it.message ?: "歌单加载失败", ToastKind.ERROR)
                    return@launch
                }
                if (tracks.isNotEmpty()) player.playPlaylist(tracks, 0)
            }
        }
    }

    fun surpriseMe() {
        val ps = party.state.value
        if (ps.inRoom && !ps.isHost) {
            toast("仅房主可替换整个房间队列", ToastKind.ERROR)
            return
        }
        // 只从已经登录的平台里随机：没登录 QQ 音乐就不要抽到 QQ 歌单，否则点开也播不了。
        val loggedSources = buildSet {
            if (neteaseLoggedIn) add(MusicSource.NETEASE)
            if (qqLoggedIn) add(MusicSource.QQ)
        }
        if (loggedSources.isEmpty()) {
            toast("先在设置里登录一个音乐平台，再随便听听", ToastKind.INFO)
            return
        }
        val pool = (home.playlists + home.toplists).filter {
            it.trackCount != 0 && it.source in loggedSources
        }
        val playlist = pool.randomOrNull() ?: run {
            toast("推荐还在路上，稍后再试", ToastKind.INFO)
            return
        }
        scope.launch {
            val tracks = runCatching {
                when (playlist.source) {
                    MusicSource.NETEASE -> netease.playlistTracks(playlist.id)
                    MusicSource.QQ -> qq.playlistTracks(playlist.id)
                }
            }.getOrElse {
                toast(it.message ?: "播放失败", ToastKind.ERROR)
                return@launch
            }
            if (tracks.isNotEmpty()) player.playPlaylist(tracks, 0)
        }
    }

    val bothMusicAccountsLoggedIn: Boolean
        get() = neteaseLoggedIn && qqLoggedIn

    fun isSourceLoggedIn(source: MusicSource): Boolean = when (source) {
        MusicSource.NETEASE -> neteaseLoggedIn
        MusicSource.QQ -> qqLoggedIn
    }

    fun userPlaylistsFor(source: MusicSource): List<Playlist> =
        if (isSourceLoggedIn(source)) userPlaylistsBySource[source].orEmpty() else emptyList()

    fun isUserPlaylistsLoading(source: MusicSource): Boolean =
        userPlaylistsLoadingSource == source

    /**
     * 搜索页默认展示哪一平台的自建歌单：
     * - 仅登录单一平台时，自动默认展示该平台；
     * - 双账号都登录时，按设置项（首个登录平台 / 网易云 / QQ 音乐）决定默认展示平台；
     * - 均未登录时返回 null。
     */
    val defaultSearchPlaylistSource: MusicSource?
        get() = when {
            bothMusicAccountsLoggedIn -> when (config.searchPlaylistSource.uppercase()) {
                "NETEASE" -> MusicSource.NETEASE
                "QQ" -> MusicSource.QQ
                else -> if (config.firstLoginSource.equals("QQ", ignoreCase = true)) {
                    MusicSource.QQ
                } else {
                    MusicSource.NETEASE
                }
            }
            neteaseLoggedIn -> MusicSource.NETEASE
            qqLoggedIn -> MusicSource.QQ
            else -> null
        }

    /** 开关搜索页用户歌单；关闭时立刻取消在途请求并清空缓存，确保零资源浪费。 */
    fun setShowSearchUserPlaylists(enabled: Boolean) {
        if (config.showSearchUserPlaylists == enabled) return
        config = config.copy(showSearchUserPlaylists = enabled)
        saveConfigNow()
        if (!enabled) {
            clearAllUserPlaylistsState()
        } else {
            if (search.query.isBlank() && !search.searched) {
                defaultSearchPlaylistSource?.let { defaultSource ->
                    if (search.source != defaultSource) {
                        search = search.copy(source = defaultSource)
                    }
                }
            }
            if (page is Page.Search) {
                ensureSearchUserPlaylistsLoaded(search.source)
            }
        }
    }

    /** 设置双平台均登录时，搜索页默认展示哪一平台的自建歌单：AUTO（首个登录平台）/ NETEASE / QQ。 */
    fun setSearchPlaylistSource(source: String) {
        if (!bothMusicAccountsLoggedIn) return
        val next = when (source.uppercase()) {
            "NETEASE" -> "NETEASE"
            "QQ" -> "QQ"
            else -> "AUTO"
        }
        if (config.searchPlaylistSource.equals(next, ignoreCase = true)) return
        config = config.copy(searchPlaylistSource = next)
        saveConfigNow()
        val targetDefault = defaultSearchPlaylistSource
        if (targetDefault != null && search.query.isBlank() && !search.searched && search.source != targetDefault) {
            search = search.copy(source = targetDefault)
        }
        if (config.showSearchUserPlaylists && page is Page.Search) {
            ensureSearchUserPlaylistsLoaded(search.source)
        }
    }

    private fun resolveFirstLoginAfterSignIn(signedIn: MusicSource): String {
        val cur = config.firstLoginSource.uppercase()
        val curValid = (cur == "NETEASE" && neteaseLoggedIn) || (cur == "QQ" && qqLoggedIn)
        return if (curValid) cur else signedIn.name
    }

    private fun resolveFirstLoginAfterLogout(loggedOut: MusicSource): String {
        val cur = config.firstLoginSource.uppercase()
        if (cur != loggedOut.name && ((cur == "NETEASE" && neteaseLoggedIn) || (cur == "QQ" && qqLoggedIn))) {
            return cur
        }
        return when {
            loggedOut != MusicSource.NETEASE && neteaseLoggedIn -> "NETEASE"
            loggedOut != MusicSource.QQ && qqLoggedIn -> "QQ"
            else -> ""
        }
    }

    private fun clearAllUserPlaylistsState() {
        userPlaylistsVersion++
        playlistJob?.cancel()
        playlistJob = null
        userPlaylistsBySource = emptyMap()
        userPlaylistsLoadingSource = null
        userPlaylistsErrorBySource = emptyMap()
        userPlaylistsLoadedSources = emptySet()
    }

    private fun clearUserPlaylistsState(source: MusicSource, purgeDisk: Boolean = false) {
        if (userPlaylistsLoadingSource == source) {
            userPlaylistsVersion++
            playlistJob?.cancel()
            playlistJob = null
            userPlaylistsLoadingSource = null
        }
        if (source in userPlaylistsBySource) {
            userPlaylistsBySource = userPlaylistsBySource - source
        }
        if (source in userPlaylistsErrorBySource) {
            userPlaylistsErrorBySource = userPlaylistsErrorBySource - source
        }
        userPlaylistsLoadedSources = userPlaylistsLoadedSources - source
        if (purgeDisk) {
            userPlaylistsCache.remove(source)
        }
    }

    private fun accountCacheKeyFor(source: MusicSource): String = when (source) {
        MusicSource.NETEASE -> netease.accountCacheKey()
        MusicSource.QQ -> qq.accountCacheKey()
    }

    private fun onUserPlaylistAuthChanged(changedSource: MusicSource? = null, signedIn: Boolean = false) {
        if (changedSource != null) {
            clearUserPlaylistsState(changedSource, purgeDisk = true)
        } else {
            clearAllUserPlaylistsState()
            userPlaylistsCache.remove(MusicSource.NETEASE)
            userPlaylistsCache.remove(MusicSource.QQ)
        }
        if (search.query.isBlank() && !search.searched) {
            val target = when {
                changedSource != null && signedIn && !isSourceLoggedIn(search.source) -> changedSource
                changedSource != null && !signedIn && search.source == changedSource -> defaultSearchPlaylistSource
                changedSource == null -> defaultSearchPlaylistSource
                else -> null
            }
            if (target != null && search.source != target) {
                search = search.copy(source = target)
            }
        }
        if (config.showSearchUserPlaylists && page is Page.Search) {
            ensureSearchUserPlaylistsLoaded(search.source)
        }
    }

    /** 仅在开启开关且进入搜索页展示区时按需加载指定平台的自建歌单：优先命中本地缓存，零流量秒出。 */
    fun ensureSearchUserPlaylistsLoaded(source: MusicSource = search.source) {
        if (!config.showSearchUserPlaylists) return
        if (!isSourceLoggedIn(source)) return
        if (userPlaylistsLoadingSource == source) return
        if (source in userPlaylistsLoadedSources && source !in userPlaylistsErrorBySource) return
        val accountKey = accountCacheKeyFor(source)
        val cached = if (accountKey.isNotBlank()) userPlaylistsCache.get(source, accountKey) else null
        if (!cached.isNullOrEmpty()) {
            userPlaylistsBySource = userPlaylistsBySource + (source to cached)
            userPlaylistsErrorBySource = userPlaylistsErrorBySource - source
            userPlaylistsLoadedSources = userPlaylistsLoadedSources + source
            return
        }
        refreshUserPlaylists(source = source, force = true)
    }

    fun refreshUserPlaylists(source: MusicSource = search.source, force: Boolean = false) {
        if (!config.showSearchUserPlaylists) {
            clearAllUserPlaylistsState()
            return
        }
        if (!isSourceLoggedIn(source)) {
            clearUserPlaylistsState(source)
            return
        }
        if (!force && page !is Page.Search) return
        playlistJob?.cancel()
        val version = ++userPlaylistsVersion
        val neteaseVer = neteaseSession
        val qqVer = qqSession
        val accountKeyAtStart = accountCacheKeyFor(source)
        userPlaylistsLoadingSource = source
        if (source in userPlaylistsErrorBySource) {
            userPlaylistsErrorBySource = userPlaylistsErrorBySource - source
        }
        playlistJob = scope.launch {
            val result = try {
                val list = when (source) {
                    MusicSource.NETEASE -> netease.userPlaylists()
                    MusicSource.QQ -> qq.userPlaylists()
                }
                Result.success(list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (!isActive || version != userPlaylistsVersion || !config.showSearchUserPlaylists) return@launch
            if (source == MusicSource.NETEASE && (neteaseVer != neteaseSession || !netease.loggedIn)) return@launch
            if (source == MusicSource.QQ && (qqVer != qqSession || !qq.loggedIn)) return@launch
            result.fold(
                onSuccess = { list ->
                    userPlaylistsBySource = userPlaylistsBySource + (source to list)
                    userPlaylistsErrorBySource = userPlaylistsErrorBySource - source
                    userPlaylistsLoadedSources = userPlaylistsLoadedSources + source
                    if (accountKeyAtStart.isNotBlank()) {
                        userPlaylistsCache.put(source, accountKeyAtStart, list, Platform.nowEpochMs())
                    }
                },
                onFailure = { e ->
                    userPlaylistsErrorBySource = userPlaylistsErrorBySource + (source to (e.message ?: "歌单加载失败，请稍后重试"))
                },
            )
            if (userPlaylistsLoadingSource == source) {
                userPlaylistsLoadingSource = null
            }
        }
    }

    // ---------------------------------------------------------------- 账号

    /**
     * 网易云登录态已经切换（扫码登录 / 导入 / 退出）。在路上的资料和歌单请求必须作废，
     * 否则旧请求晚到会把上一个账号的昵称、头像、歌单写回“未登录”的界面。
     */
    private fun resetNeteaseSession() {
        neteaseSession++
        neteaseProfileJob?.cancel()
        neteaseProfileJob = null
        clearUserPlaylistsState(MusicSource.NETEASE, purgeDisk = true)
    }

    /** 切换 QQ 账号时作废在途资料刷新与歌单请求。 */
    private fun resetQqProfileSync() {
        qqSession++
        qqProfileVersion++
        qqProfileJob?.cancel()
        qqProfileJob = null
        clearUserPlaylistsState(MusicSource.QQ, purgeDisk = true)
    }

    /** QQ 扫码登录的 musickey 约三天到期；启动后按留存凭证在后台续期。 */
    private fun startQqRenewal() {
        qqRenewJob?.cancel()
        qqRenewJob = null
        if (config.qqRenewal.isBlank()) return
        qqRenewJob = scope.launch {
            while (true) {
                if (qq.renewalDue()) {
                    val renewed = try {
                        qq.renew()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (renewed != null) {
                        // 续期期间用户可能刚好退出登录：不能再把旧账号写回去。
                        if (!isActive || !qq.loggedIn) return@launch
                        qq.applySession(renewed)
                        config = config.copy(
                            qqCookie = renewed.cookie,
                            qqNickname = renewed.nickname.ifBlank { config.qqNickname },
                            qqAvatar = renewed.avatarUrl.ifBlank { config.qqAvatar },
                            qqRenewal = qq.renewalJson(),
                        )
                        qqLoggedIn = qq.loggedIn
                        saveConfigNow()
                        Log.i("QQ login renewed")
                    }
                }
                delay(30 * 60 * 1000L)
            }
        }
    }

    private fun syncQqProfile() {
        if (!qq.loggedIn) return
        qqProfileJob?.cancel()
        val version = ++qqProfileVersion
        qqProfileJob = scope.launch {
            val ok = qq.refreshProfile()
            if (!ok || !isActive || version != qqProfileVersion || !qq.loggedIn) return@launch
            config = config.copy(
                qqNickname = qq.nickname.ifBlank { config.qqNickname },
                qqAvatar = qq.avatarUrl.ifBlank { config.qqAvatar },
            )
            saveConfigNow()
        }
    }

    private fun syncNeteaseAccount() {
        if (!netease.loggedIn) return
        neteaseProfileJob?.cancel()
        val session = neteaseSession
        neteaseProfileJob = scope.launch {
            val ok = netease.refreshAccount()
            if (!ok || !isActive || session != neteaseSession || !netease.loggedIn) return@launch
            config = config.copy(
                neteaseNickname = netease.nickname,
                neteaseAvatar = netease.avatarUrl,
            )
            saveConfigNow()
            if (config.showSearchUserPlaylists && page is Page.Search && search.source == MusicSource.NETEASE) {
                ensureSearchUserPlaylistsLoaded(MusicSource.NETEASE)
            }
        }
    }

    fun openLogin(tab: Int = 0) {
        loginTab = tab
        loginOpen = true
        if (tab == 0) {
            qqLogin.cancel()
            login.start()
        } else {
            login.cancel()
            qqLogin.start()
        }
    }

    /** 登录弹窗内切换平台：停掉另一边的二维码会话，避免两个通道同时占着。 */
    fun selectLoginTab(tab: Int) {
        if (loginTab == tab) return
        loginTab = tab
        if (tab == 0) {
            qqLogin.cancel()
            login.start()
        } else {
            login.cancel()
            qqLogin.start()
        }
    }

    fun closeLogin() {
        login.cancel()
        qqLogin.cancel()
        loginOpen = false
    }

    /** 移动端内置网页登录捕获到 MUSIC_U Cookie 后直接完成网易云登录并同步资料。 */
    fun signInNeteaseWithCookie(rawCookie: String): Boolean {
        val clean = rawCookie.trim()
        if (clean.isBlank()) return false
        resetNeteaseSession()
        player.forgetResolvedUrls(MusicSource.NETEASE)
        netease.setCookie(clean)
        if (!netease.loggedIn) {
            netease.setCookie("")
            return false
        }
        runCatching { storage.writeText("netease_cookie.txt", clean) }
            .onFailure { Log.e("netease_cookie.txt 写入失败", it) }
        val nextFirst = resolveFirstLoginAfterSignIn(MusicSource.NETEASE)
        config = config.copy(
            neteaseCookie = clean,
            firstLoginSource = nextFirst,
        )
        neteaseLoggedIn = true
        saveConfigNow()
        syncNeteaseAccount()
        onUserPlaylistAuthChanged(MusicSource.NETEASE, signedIn = true)
        closeLogin()
        toast("已登录网易云音乐", ToastKind.SUCCESS)
        return true
    }

    fun logoutNetease() {
        login.cancel()
        resetNeteaseSession()
        netease.setCookie("")
        player.forgetResolvedUrls(MusicSource.NETEASE)
        runCatching { storage.writeText("netease_cookie.txt", "") }
            .onFailure { Log.e("netease_cookie.txt 清空失败", it) }
        neteaseLoggedIn = false
        config = config.copy(
            neteaseCookie = "",
            neteaseNickname = "",
            neteaseAvatar = "",
            firstLoginSource = resolveFirstLoginAfterLogout(MusicSource.NETEASE),
        )
        saveConfigNow()
        onUserPlaylistAuthChanged(MusicSource.NETEASE, signedIn = false)
        Log.i("logout netease")
        toast("已退出网易云音乐", ToastKind.INFO)
    }

    fun logoutQq() {
        qqLogin.cancel()
        resetQqProfileSync()
        qqRenewJob?.cancel()
        qqRenewJob = null
        qq.setCookie("")
        player.forgetResolvedUrls(MusicSource.QQ)
        runCatching { storage.writeText("qq_cookie.txt", "") }
            .onFailure { Log.e("qq_cookie.txt 清空失败", it) }
        qqLoggedIn = false
        config = config.copy(
            qqCookie = "",
            qqNickname = "",
            qqAvatar = "",
            qqRenewal = "",
            firstLoginSource = resolveFirstLoginAfterLogout(MusicSource.QQ),
        )
        saveConfigNow()
        onUserPlaylistAuthChanged(MusicSource.QQ, signedIn = false)
        Log.i("logout qq")
        toast("已清除 QQ 音乐登录", ToastKind.INFO)
    }

    /** 把当前账号 Cookie 打包成一段 JSON，方便同一账号在另一台设备登录。 */
    fun exportAccountBundle(): String {
        val bundle = AccountBundle(
            neteaseCookie = config.neteaseCookie,
            neteaseNickname = config.neteaseNickname,
            neteaseAvatar = config.neteaseAvatar,
            qqCookie = config.qqCookie,
            qqNickname = config.qqNickname,
            qqAvatar = config.qqAvatar,
            qqRenewal = config.qqRenewal,
        )
        return Json { encodeDefaults = true }.encodeToString(AccountBundle.serializer(), bundle)
    }

    fun importAccountBundle(raw: String): Boolean {
        val bundle = runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString(AccountBundle.serializer(), raw.trim())
        }.getOrNull()
        if (bundle == null) {
            toast("登录状态格式不正确，请重新复制完整内容", ToastKind.ERROR)
            return false
        }
        if (bundle.neteaseCookie.isBlank() && bundle.qqCookie.isBlank()) {
            toast("这段内容里没有登录信息", ToastKind.ERROR)
            return false
        }
        val imported = mutableListOf<String>()
        if (bundle.neteaseCookie.isNotBlank()) {
            resetNeteaseSession()
            player.forgetResolvedUrls(MusicSource.NETEASE)
            netease.setCookie(bundle.neteaseCookie)
            neteaseLoggedIn = netease.loggedIn
            if (neteaseLoggedIn) {
                imported += "网易云音乐"
                runCatching { storage.writeText("netease_cookie.txt", bundle.neteaseCookie) }
                    .onFailure { Log.e("netease_cookie.txt 写入失败", it) }
                config = config.copy(
                    neteaseCookie = bundle.neteaseCookie,
                    neteaseNickname = bundle.neteaseNickname,
                    neteaseAvatar = bundle.neteaseAvatar,
                )
            } else {
                // 缺少 MUSIC_U 不算登录成功：Cookie 和旧账号资料一起丢掉，别留下“未登录但还显示头像”。
                netease.setCookie("")
                runCatching { storage.writeText("netease_cookie.txt", "") }
                config = config.copy(neteaseCookie = "", neteaseNickname = "", neteaseAvatar = "")
            }
        }
        if (bundle.qqCookie.isNotBlank()) {
            resetQqProfileSync()
            player.forgetResolvedUrls(MusicSource.QQ)
            qq.setCookie(bundle.qqCookie)
            qq.setRenewal(bundle.qqRenewal)
            qqLoggedIn = qq.loggedIn
            if (qqLoggedIn) {
                imported += "QQ 音乐"
                runCatching { storage.writeText("qq_cookie.txt", bundle.qqCookie) }
                    .onFailure { Log.e("qq_cookie.txt 写入失败", it) }
                config = config.copy(
                    qqCookie = bundle.qqCookie,
                    qqNickname = bundle.qqNickname.ifBlank { "QQ 用户" },
                    qqAvatar = bundle.qqAvatar,
                    qqRenewal = bundle.qqRenewal,
                )
                startQqRenewal()
                if (bundle.qqNickname.isBlank() || bundle.qqAvatar.isBlank()) syncQqProfile()
            } else {
                qq.setCookie("")
                runCatching { storage.writeText("qq_cookie.txt", "") }
                config = config.copy(qqCookie = "", qqNickname = "", qqAvatar = "", qqRenewal = "")
            }
        }
        val nextFirst = when {
            config.firstLoginSource.equals("NETEASE", ignoreCase = true) && neteaseLoggedIn -> "NETEASE"
            config.firstLoginSource.equals("QQ", ignoreCase = true) && qqLoggedIn -> "QQ"
            neteaseLoggedIn -> "NETEASE"
            qqLoggedIn -> "QQ"
            else -> ""
        }
        if (nextFirst != config.firstLoginSource) {
            config = config.copy(firstLoginSource = nextFirst)
        }
        saveConfigNow()
        onUserPlaylistAuthChanged()
        if (netease.loggedIn) syncNeteaseAccount()
        if (imported.isNotEmpty()) {
            toast("已导入 ${imported.joinToString("、")} 登录状态，可以开始播放了", ToastKind.SUCCESS)
        } else {
            toast("登录状态格式正确，但 Cookie 不完整，没有恢复登录", ToastKind.ERROR)
        }
        return true
    }

    // ---------------------------------------------------------------- 一起听

    fun generateRoomCode(): String = (100000..999999).random().toString()

    fun hostRoom(port: Int, nickname: String, code: String) {
        roomCard = RoomCard.QUEUE
        roomChatDraft = ""
        seenInteractionIds.clear()
        scope.launch {
            val result = party.host(port, nickname.ifBlank { config.nickname }, code)
            result.onSuccess { address ->
                toast("房间已创建：$address", ToastKind.SUCCESS)
            }.onFailure {
                toast(it.message ?: "创建房间失败", ToastKind.ERROR)
            }
        }
    }

    /**
     * 加入私人房间。totp 留空 = 普通成员；填写 6 位房主验证码 = 验证通过后以房主身份进入。
     * 房主权限只在进房这一关决定，房间内不提供中途提权。
     */
    fun joinRoom(address: String, nickname: String, code: String, totp: String = "") {
        val cleanTotp = totp.trim()
        if (cleanTotp.isNotEmpty() && cleanTotp.length != 6) {
            toast("请输入 6 位房主验证码，或留空以普通成员加入", ToastKind.INFO)
            return
        }
        roomCard = RoomCard.QUEUE
        roomChatDraft = ""
        seenInteractionIds.clear()
        scope.launch {
            val result = party.join(address, nickname.ifBlank { config.nickname }, code, cleanTotp)
            result.onSuccess {
                toast("已加入房间", ToastKind.SUCCESS)
            }.onFailure {
                toast(it.message ?: "加入房间失败", ToastKind.ERROR)
            }
        }
    }

    /** 进入公共房间：只需要昵称。 */
    fun joinPublicRoom(nickname: String) {
        roomCard = RoomCard.QUEUE
        roomChatDraft = ""
        seenInteractionIds.clear()
        scope.launch {
            val result = party.joinPublic(nickname.ifBlank { config.nickname })
            result.onSuccess {
                toast("已进入公共房间", ToastKind.SUCCESS)
            }.onFailure {
                toast(it.message ?: "进入公共房间失败", ToastKind.ERROR)
            }
        }
    }

    fun leaveRoom() {
        roomCard = RoomCard.QUEUE
        roomChatDraft = ""
        seenInteractionIds.clear()
        party.leave()
        toast("已离开房间", ToastKind.INFO)
    }

    // ---------------------------------------------------------------- 杂项

    fun toast(text: String, kind: ToastKind = ToastKind.INFO) {
        val message = ToastMessage(++toastSeq, text, kind)
        toasts.add(message)
        scope.launch {
            delay(3800)
            toasts.remove(message)
        }
    }

    fun clearCache() {
        runCatching { storage.clearCache() }
        cacheBytes = 0L
        toast("缓存已清理", ToastKind.SUCCESS)
    }

    fun refreshCacheSize() {
        cacheBytes = runCatching { storage.cacheSizeBytes() }.getOrDefault(0L)
    }

    fun openUrl(url: String) = Platform.openUrl(url)

    fun openSearch(query: String? = null, source: MusicSource? = null) {
        page = Page.Search
        if (source != null) search = search.copy(source = source)
        if (query != null) {
            search = search.copy(query = query)
            performSearch()
        }
    }
}
