package app.listentogether.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.listentogether.core.net.Http
import app.listentogether.core.party.PartyMode
import app.listentogether.core.party.PartyService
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
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlin.random.Random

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
    private val cloudParty: PartyService,
    initialConfig: AppConfig,
    /** 第三方插件；桌面端启动时扫描 plugins 目录后传入。 */
    val plugins: app.listentogether.core.plugin.PluginManager = app.listentogether.core.plugin.PluginManager(),
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val netease = NeteaseApi(http)
    val qq = QqApi(http)
    private val configManager = ConfigManager(storage)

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
        plugins = plugins,
    )

    val login: NeteaseQrLogin

    /** 当前一起听后端：局域网 TCP 或 Firebase 云房间。 */
    var party by mutableStateOf<PartyService>(
        if (initialConfig.partyMode.equals("FIREBASE", ignoreCase = true)) cloudParty else serverParty,
    )
        private set

    val activePartyMode: PartyMode
        get() = if (party === cloudParty) PartyMode.FIREBASE else PartyMode.SERVER

    val firebaseConfigured: Boolean
        get() = config.firebaseDatabaseUrl.isNotBlank()

    var page by mutableStateOf<Page>(Page.Stage)
    var home by mutableStateOf(HomeUiState())
    var search by mutableStateOf(SearchUiState(source = initialConfig.sourceOrDefault()))
    var playlistUi by mutableStateOf(PlaylistUiState())
    var userPlaylists by mutableStateOf<List<Playlist>>(emptyList())
    var userPlaylistsLoading by mutableStateOf(false)

    var queueOpen by mutableStateOf(false)
    var nowPlayingOpen by mutableStateOf(false)
    var loginOpen by mutableStateOf(false)
    var loginTab by mutableStateOf(0) // 0 = 网易云扫码，1 = QQ Cookie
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

    init {
        TrackMetaCache.attach(storage)
        audio.setOutputDevice(initialConfig.audioDevice)
        loadFirebaseProperties()
        // 兼容单独的 Cookie 文件：config.json 写入失败或被清理时仍能保持登录。
        val savedNeteaseCookie = config.neteaseCookie.ifBlank { storage.readText("netease_cookie.txt").orEmpty() }
        if (savedNeteaseCookie.isNotBlank() && config.neteaseCookie.isBlank()) {
            config = config.copy(neteaseCookie = savedNeteaseCookie)
        }
        netease.setCookie(savedNeteaseCookie)
        qq.setCookie(config.qqCookie)
        neteaseLoggedIn = netease.loggedIn
        qqLoggedIn = qq.loggedIn
        Log.i("init appDir=${storage.appDir()} cookieLen=${savedNeteaseCookie.length} loggedIn=${netease.loggedIn} nickname=${config.nickname}")
        if (config.nickname.isBlank()) {
            config = config.copy(nickname = "听友" + Random.nextInt(1000, 9999))
            saveConfigNow()
        }

        login = NeteaseQrLogin(netease, qrRenderer, scope) { cookie, name ->
            runCatching { storage.writeText("netease_cookie.txt", cookie) }
                .onFailure { Log.e("netease_cookie.txt 写入失败", it) }
            Log.i("netease login success name=$name cookieLen=${cookie.length}")
            config = config.copy(
                neteaseCookie = cookie,
                neteaseNickname = name,
                neteaseAvatar = netease.avatarUrl,
            )
            saveConfigNow()
            neteaseLoggedIn = netease.loggedIn
            toast("已登录网易云音乐：$name", ToastKind.SUCCESS)
            refreshUserPlaylists()
            loginOpen = false
        }

        cloudParty.updateCloudConfig(config.firebaseApiKey, config.firebaseDatabaseUrl, config.firebaseRelayUrl)
        serverParty.updateServerConfig(config.serverUrl)
        // 云房间只传歌曲身份（source/id/mediaId）：展示信息先查本地缓存，
        // 缓存没有再按 ID 回源平台详情接口，回源结果同样写回缓存。封面 URL 不进数据库。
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
        cloudParty.setTrackResolver(trackResolver)
        serverParty.setTrackResolver(trackResolver)
        serverParty.attach(player)
        cloudParty.attach(player)
        party.attach(player)
        player.attachParty(party)

        cacheBytes = runCatching { storage.cacheSizeBytes() }.getOrDefault(0L)
        loadHome()
        refreshUserPlaylists()
        if (netease.loggedIn) syncNeteaseAccount()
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

    /** 兼容 DangoMusic 的 firebase.properties：放到数据目录即可导入 apiKey / databaseUrl / relayUrl。 */
    private fun loadFirebaseProperties() {
        val raw = storage.readText("firebase.properties") ?: return
        val values = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains('=') }
            .associate { line ->
                line.substringBefore('=').trim() to line.substringAfter('=').trim()
            }
        val next = config.copy(
            firebaseApiKey = config.firebaseApiKey.ifBlank { values["apiKey"].orEmpty() },
            firebaseDatabaseUrl = config.firebaseDatabaseUrl.ifBlank { values["databaseUrl"].orEmpty() },
            firebaseRelayUrl = config.firebaseRelayUrl.ifBlank { values["relayUrl"].orEmpty() },
        )
        if (next != config) {
            config = next
            saveConfigNow()
        }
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

    fun usePartyMode(mode: PartyMode) {
        if (party.state.value.inRoom) {
            toast("请先离开当前房间，再切换连接方式", ToastKind.INFO)
            return
        }
        if (mode == activePartyMode) return
        party = if (mode == PartyMode.FIREBASE) cloudParty else serverParty
        if (mode == PartyMode.SERVER) serverParty.updateServerConfig(config.serverUrl)
        player.attachParty(party)
        config = config.copy(partyMode = mode.name)
        saveConfigNow()
        toast("一起听方式：${mode.label}", ToastKind.SUCCESS)
    }

    /** 自建服务器地址；保存后立即用于下一次连接。 */
    fun setServerUrl(url: String) {
        val clean = url.trim()
        if (clean == config.serverUrl) return
        config = config.copy(serverUrl = clean)
        serverParty.updateServerConfig(clean)
        saveConfigNow()
        toast("服务器地址已保存", ToastKind.SUCCESS)
    }

    /** 设置页「测试连接」：自建服务器走 /health，Firebase 走原来的自检。 */
    /**
     * 设置页「房间服务器 → 测试连接」：**永远测自建服务器**，和当前房间模式无关。
     * 以前这里调的是 `party.testCloudConnection()`，模式停在 Firebase 时会误弹「Firebase 连接成功」。
     */
    fun testServerConnection(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) {
            toast("先填服务器地址，例如 ws://1.2.3.4:8090", ToastKind.ERROR)
            return
        }
        serverParty.updateServerConfig(clean)
        scope.launch {
            toast("正在测试 $clean …", ToastKind.INFO)
            serverParty.testCloudConnection()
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
        return serverParty.testCloudConnection()
    }

    /** 从「一起听」跳到 设置 → 一起听（「房间服务器」就在这一组）。 */
    fun openPartyServerSettings() {
        setSettingsSection(3)
        page = Page.Settings
    }

    private fun applyFirebaseConfig(apiKey: String, databaseUrl: String, relayUrl: String) {
        config = config.copy(
            firebaseApiKey = apiKey.trim(),
            firebaseDatabaseUrl = databaseUrl.trim(),
            firebaseRelayUrl = relayUrl.trim(),
        )
        cloudParty.updateCloudConfig(config.firebaseApiKey, config.firebaseDatabaseUrl, config.firebaseRelayUrl)
        saveConfigNow()
    }

    fun saveFirebaseConfig(apiKey: String, databaseUrl: String, relayUrl: String) {
        applyFirebaseConfig(apiKey, databaseUrl, relayUrl)
        toast(
            if (firebaseConfigured) "Firebase 配置已保存" else "Firebase 配置不完整",
            if (firebaseConfigured) ToastKind.SUCCESS else ToastKind.ERROR,
        )
    }

    fun testFirebaseConfig(apiKey: String, databaseUrl: String, relayUrl: String) {
        applyFirebaseConfig(apiKey, databaseUrl, relayUrl)
        if (!firebaseConfigured) {
            toast("请先填写 Firebase Database URL", ToastKind.ERROR)
            return
        }
        toast("正在测试 Firebase 连接…", ToastKind.INFO)
        scope.launch {
            cloudParty.testCloudConnection()
                .onSuccess { toast(it, ToastKind.SUCCESS) }
                .onFailure { toast(it.message ?: "Firebase 连接失败", ToastKind.ERROR) }
        }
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

    fun setQuality(quality: String) {
        config = config.copy(quality = quality)
        player.setQuality(quality)
        saveConfig()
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

    fun loadHome() {
        if (home.loading) return
        home = home.copy(loading = true, error = null)
        scope.launch {
            val result = runCatching {
                val recommended = netease.recommendPlaylists(12)
                val neteaseTops = netease.toplists().take(6)
                recommended to (neteaseTops + qq.toplists())
            }
            home = result.fold(
                onSuccess = { (rec, tops) ->
                    HomeUiState(
                        playlists = rec,
                        toplists = tops,
                        loading = false,
                        error = if (rec.isEmpty()) "推荐歌单加载失败，请检查网络后重试" else null,
                    )
                },
                onFailure = { e ->
                    HomeUiState(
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
        if (search.query.isNotBlank()) performSearch()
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
        if (playlistUi.playlist?.id == playlist.id && playlistUi.tracks.isNotEmpty()) {
            player.playTrack(playlistUi.tracks.first(), playlistUi.tracks)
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
                if (tracks.isNotEmpty()) player.playTrack(tracks.first(), tracks)
            }
        }
    }

    fun surpriseMe() {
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
            if (tracks.isNotEmpty()) player.playTrack(tracks.first(), tracks)
        }
    }

    fun refreshUserPlaylists() {
        if (!netease.loggedIn) {
            userPlaylists = emptyList()
            return
        }
        if (userPlaylistsLoading) return
        userPlaylistsLoading = true
        scope.launch {
            val result = runCatching { netease.userPlaylists() }
            userPlaylists = result.getOrDefault(emptyList())
            userPlaylistsLoading = false
        }
    }

    // ---------------------------------------------------------------- 账号

    private fun syncNeteaseAccount() {
        scope.launch {
            val ok = netease.refreshAccount()
            if (ok) {
                config = config.copy(
                    neteaseNickname = netease.nickname,
                    neteaseAvatar = netease.avatarUrl,
                )
                saveConfigNow()
                refreshUserPlaylists()
            }
        }
    }

    fun openLogin(tab: Int = 0) {
        loginTab = tab
        loginOpen = true
        if (tab == 0) login.start()
    }

    fun closeLogin() {
        login.cancel()
        loginOpen = false
    }

    fun logoutNetease() {
        netease.setCookie("")
        runCatching { storage.writeText("netease_cookie.txt", "") }
        config = config.copy(neteaseCookie = "", neteaseNickname = "", neteaseAvatar = "")
        neteaseLoggedIn = false
        saveConfigNow()
        userPlaylists = emptyList()
        toast("已退出网易云音乐", ToastKind.INFO)
    }

    /** 扫码异常时，允许直接粘贴浏览器里的 MUSIC_U / Cookie。 */
    fun saveNeteaseCookie(raw: String): Boolean {
        val input = raw.trim()
        if (input.isBlank()) {
            toast("网易云 Cookie 不能为空", ToastKind.ERROR)
            return false
        }
        val cookie = if (input.contains('=')) input else "MUSIC_U=$input"
        netease.setCookie(cookie)
        if (!netease.loggedIn) {
            toast("Cookie 里没有 MUSIC_U，请从 music.163.com 重新复制", ToastKind.ERROR)
            return false
        }
        scope.launch {
            if (!netease.refreshAccount()) {
                toast("网易云 Cookie 无效或已过期，请重新扫码 / 重新复制", ToastKind.ERROR)
                return@launch
            }
            runCatching { storage.writeText("netease_cookie.txt", netease.cookieExport()) }
            config = config.copy(
                neteaseCookie = netease.cookieExport(),
                neteaseNickname = netease.nickname,
                neteaseAvatar = netease.avatarUrl,
            )
            neteaseLoggedIn = netease.loggedIn
            saveConfigNow()
            refreshUserPlaylists()
            loginOpen = false
            toast("网易云登录成功：${netease.nickname.ifBlank { "已登录" }}", ToastKind.SUCCESS)
        }
        return true
    }

    fun saveQqCookie(raw: String): Boolean {        if (raw.isBlank()) {
            toast("Cookie 不能为空", ToastKind.ERROR)
            return false
        }
        qq.setCookie(raw)
        if (!qq.loggedIn) {
            toast("Cookie 缺少 uin 或 qqmusic_key，请从 y.qq.com 完整复制", ToastKind.ERROR)
            return false
        }
        val name = "QQ 用户"
        config = config.copy(qqCookie = raw, qqNickname = name)
        qqLoggedIn = qq.loggedIn
        saveConfigNow()
        toast("QQ 音乐 Cookie 已保存", ToastKind.SUCCESS)
        return true
    }

    fun logoutQq() {
        qq.setCookie("")
        config = config.copy(qqCookie = "", qqNickname = "")
        qqLoggedIn = false
        saveConfigNow()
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
        if (bundle.neteaseCookie.isNotBlank()) {
            netease.setCookie(bundle.neteaseCookie)
            config = config.copy(
                neteaseCookie = bundle.neteaseCookie,
                neteaseNickname = bundle.neteaseNickname,
                neteaseAvatar = bundle.neteaseAvatar,
            )
        }
        if (bundle.qqCookie.isNotBlank()) {
            qq.setCookie(bundle.qqCookie)
            config = config.copy(
                qqCookie = bundle.qqCookie,
                qqNickname = bundle.qqNickname.ifBlank { "QQ 用户" },
            )
        }
        saveConfigNow()
        refreshUserPlaylists()
        if (netease.loggedIn) syncNeteaseAccount()
        toast("登录状态已导入，多台设备可以同时使用同一账号", ToastKind.SUCCESS)
        return true
    }

    // ---------------------------------------------------------------- 一起听

    fun generateRoomCode(): String = (100000..999999).random().toString()

    fun hostRoom(port: Int, nickname: String, code: String) {
        cloudParty.updateCloudConfig(config.firebaseApiKey, config.firebaseDatabaseUrl, config.firebaseRelayUrl)
        scope.launch {
            val result = party.host(port, nickname.ifBlank { config.nickname }, code)
            result.onSuccess { address ->
                toast("房间已创建：$address", ToastKind.SUCCESS)
            }.onFailure {
                toast(it.message ?: "创建房间失败", ToastKind.ERROR)
            }
        }
    }

    fun joinRoom(address: String, nickname: String, code: String) {
        cloudParty.updateCloudConfig(config.firebaseApiKey, config.firebaseDatabaseUrl, config.firebaseRelayUrl)
        scope.launch {
            val result = party.join(address, nickname.ifBlank { config.nickname }, code)
            result.onSuccess {
                toast("已加入房间", ToastKind.SUCCESS)
            }.onFailure {
                toast(it.message ?: "加入房间失败", ToastKind.ERROR)
            }
        }
    }

    fun leaveRoom() {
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
