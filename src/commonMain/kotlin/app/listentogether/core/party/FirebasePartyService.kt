package app.listentogether.core.party

import app.listentogether.core.Log
import app.listentogether.core.MusicException
import app.listentogether.core.MusicSource
import app.listentogether.core.Track
import app.listentogether.core.TrackMetaCache
import app.listentogether.core.net.Http
import app.listentogether.core.net.str
import app.listentogether.core.platform.Platform
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlin.random.Random

@Serializable
data class FirebaseConfig(
    val apiKey: String = "",
    val databaseUrl: String = "",
    val relayUrl: String = "",
) {
    val valid: Boolean get() = databaseUrl.isNotBlank()

    fun baseUrl(): String {
        val raw = databaseUrl.trim().trimEnd('/')
        if (raw.isEmpty()) return ""
        return if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
    }

    fun relayBase(): String {
        val raw = relayUrl.trim().trimEnd('/')
        if (raw.isEmpty()) return ""
        return if (raw.startsWith("https://") || raw.startsWith("http://")) raw else "https://$raw"
    }
}

/**
 * 基于 Firebase Realtime Database REST API 的云房间。
 *
 * 目的：和 DangoMusic 的 Firebase 模式一样，不要求大家在同一个局域网 / 同一个服务器，
 * 只凭房间口令就能同步播放进度。这里用轮询而不是官方 SDK，避免把 Android/iOS
 * 的 Firebase SDK 绑进桌面端；REST 协议在 Android 上也能直接复用。
 *
 * 需要用户在设置里填自己的 Firebase 项目：
 * - 启用 Authentication → Anonymous
 * - 创建 Realtime Database
 * - 填入 Web API Key 与 databaseURL
 */
class FirebasePartyService(
    private val http: Http,
    private val storage: app.listentogether.core.Storage? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : PartyService {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val _state = MutableStateFlow(PartyUiState(mode = PartyMode.FIREBASE))
    override val state: StateFlow<PartyUiState> = _state.asStateFlow()

    private var playback: PartyPlayback? = null
    private var config = FirebaseConfig()

    private var idToken: String? = null
    private var refreshToken: String? = null
    private var tokenExpiresAt: Long = 0L
    private var uid: String = ""
    private val authMutex = Mutex()

    private var roomCode: String = ""
    private var myName: String = ""
    private var isHost: Boolean = false
    private var pollJob: Job? = null
    private var requestSeq: Long = 0L
    private var lastStateSignature: String = ""
    private var serverOffset: Long = 0L
    private var lastDeniedNoticeAt: Long = 0L
    private var lastChatDeniedAt: Long = 0L
    /** 数据库规则是否支持 queue / queueRev；旧规则下自动退回只同步当前歌曲。 */
    private var queueSyncSupported: Boolean = true
    private var sseJob: Job? = null
    private var sseActive: Boolean = false
    private var lastSseEventAt: Long = 0L
    private var queueRev: Int = 0
    private var lastPublishedQueue: List<String> = emptyList()
    private var lastFetchedQueueRev: Int = -1
    private var remoteQueue: List<Track> = emptyList()

    /** 房间消息只有身份，展示信息由这个解析器查本地缓存/平台接口。 */
    private var trackResolver: PartyTrackResolver? = null

    override fun attach(playback: PartyPlayback) {
        this.playback = playback
    }

    override fun setTrackResolver(resolver: PartyTrackResolver) {
        this.trackResolver = resolver
    }

    init {
        loadSavedAuth()
    }

    override fun updateCloudConfig(apiKey: String, databaseUrl: String, relayUrl: String) {
        if (_state.value.inRoom) return
        val next = FirebaseConfig(apiKey.trim(), databaseUrl.trim(), relayUrl.trim())
        if (next == config) return
        val keyChanged = next.apiKey != config.apiKey
        config = next
        if (keyChanged) {
            idToken = null
            refreshToken = null
            tokenExpiresAt = 0L
            uid = ""
        }
    }

    override suspend fun testCloudConnection(): Result<String> = runCatching {
        requireConfig()
        val auth = ensureAuth()
        // 读一个不存在的房间：能正常拿到 null 就说明认证和数据库规则都通过。
        getRoom("000000", auth)
        "Firebase 连接成功"
    }.recoverCatching { throw Exception(friendly(it)) }

    // ------------------------------------------------------------ 房间

    override suspend fun host(port: Int, nickname: String, code: String): Result<String> = runCatching {
        requireConfig()
        val auth = ensureAuth()
        refreshServerOffset(auth)
        val room = code.trim().ifBlank { (100000..999999).random().toString() }
        if (!room.matches(Regex("\\d{4,8}"))) throw MusicException("房间口令需要 4-8 位数字")
        if (getRoom(room, auth) != null) throw MusicException("这个口令已被占用，请换一个")

        roomCode = room
        myName = nickname.trim().ifBlank { "房主" }
        isHost = true
        lastStateSignature = ""
        val now = Platform.nowEpochMs()
        // 只写规则允许的字段（DangoMusic 规则对根节点有 $other: false）。
        val roomJson = buildJsonObject {
            put("host", auth.uid)
            put("hostName", myName)
            put("protocol", 1)
            put("memberControl", true)
            put("createdAt", now)
            put("members", buildJsonObject {
                put(auth.uid, buildJsonObject {
                    put("name", myName)
                    put("lastSeen", now)
                })
            })
        }
        put("rooms/$roomCode", roomJson.toString(), auth)
        _state.value = PartyUiState(
            inRoom = true,
            isHost = true,
            mode = PartyMode.FIREBASE,
            roomCode = roomCode,
            address = "Firebase 云房间",
            myName = myName,
            members = listOf(PartyMember(auth.uid, myName, isHost = true)),
            allowGuestControl = true,
            allowGuestAddToQueue = true,
            status = "云端房间已创建",
        )
        startHostLoop()
        startEventStream()
        "Firebase 云房间 · 口令 $roomCode"
    }.recoverCatching { throw Exception(friendly(it)) }

    override suspend fun join(address: String, nickname: String, code: String): Result<Unit> = runCatching {
        requireConfig()
        val auth = ensureAuth()
        refreshServerOffset(auth)
        val room = code.trim()
        if (!room.matches(Regex("\\d{4,8}"))) throw MusicException("房间口令需要 4-8 位数字")
        val cloud = getRoom(room, auth) ?: throw MusicException("房间不存在或房主已关闭")
        roomCode = room
        myName = nickname.trim().ifBlank { "听友" }
        isHost = false
        lastStateSignature = ""
        val now = Platform.nowEpochMs()
        put(
            "rooms/$roomCode/members/${auth.uid}",
            json.encodeToString(CloudMember.serializer(), CloudMember(myName, now)),
            auth,
        )
        _state.value = PartyUiState(
            inRoom = true,
            isHost = false,
            mode = PartyMode.FIREBASE,
            roomCode = roomCode,
            address = "Firebase 云房间",
            myName = myName,
            members = membersOf(cloud),
            chats = emptyList(),
            allowGuestControl = cloud.memberControl,
            allowGuestAddToQueue = cloud.addControl,
            status = "已连接 · 云端",
        )
        cloud.state?.let { applyCloudState(it, auth) }
        startGuestLoop()
        startEventStream()
    }.recoverCatching { throw Exception(friendly(it)) }

    override fun leave() {
        val host = isHost
        val code = roomCode
        val wasInRoom = _state.value.inRoom
        pollJob?.cancel()
        pollJob = null
        sseJob?.cancel()
        sseJob = null
        sseActive = false
        if (wasInRoom && code.isNotBlank()) {
            scope.launch {
                runCatching {
                    val auth = ensureAuth()
                    if (host) {
                        delete("rooms/$code", auth)
                    } else {
                        delete("rooms/$code/members/${auth.uid}", auth)
                    }
                }
            }
        }
        roomCode = ""
        myName = ""
        isHost = false
        _state.value = PartyUiState(mode = PartyMode.FIREBASE)
    }

    override fun publish(snapshot: PartySnapshot) {
        if (!isHost || !_state.value.inRoom) return
        _state.update { it.copy(snapshot = snapshot) }
        val queueKeys = snapshot.queue.map { it.key }
        val queueChanged = queueKeys != lastPublishedQueue
        if (queueChanged) {
            lastPublishedQueue = queueKeys
            queueRev += 1
        }
        val rev = queueRev
        scope.launch {
            val auth = runCatching { ensureAuth() }.getOrElse { error ->
                Log.e("firebase auth 失败", error)
                return@launch
            }
            // 先写 queue、再写 state：state 里的 queueRev 一旦发出去，队列节点必须已经是新的，
            // 否则访客可能按新 rev 拉到旧队列。队列只在变化时写，内容是身份三元组（1000 首约 25KB）。
            if (queueChanged && queueSyncSupported) {
                val queueRefs = encodeTrackRefs(snapshot.queue)
                runCatching { put("rooms/$roomCode/queue", JsonPrimitive(queueRefs).toString(), auth) }
                    .onFailure {
                        queueSyncSupported = false
                        Log.e("firebase 写队列失败（规则未包含 queue 节点）", it)
                    }
            }
            val base = snapshot.copy(atEpochMs = Platform.nowEpochMs() + serverOffset).toCloudState()
            // 队列能同步时才带 queueRev；旧规则不认这个字段，会 401，此时退回「只同步当前歌曲」。
            val withRev = if (queueSyncSupported && rev > 0) base.copy(queueRev = rev) else base.copy(queueRev = null)
            val first = runCatching { put("rooms/$roomCode/state", json.encodeToString(CloudState.serializer(), withRev), auth) }
            if (first.isFailure && withRev.queueRev != null) {
                queueSyncSupported = false
                Log.e("firebase 规则不支持 queueRev，退回只同步当前歌曲", first.exceptionOrNull())
                runCatching { put("rooms/$roomCode/state", json.encodeToString(CloudState.serializer(), base), auth) }
                    .onFailure { notifyDenied() }
            } else {
                first.onFailure { notifyDenied() }
            }
        }
    }

    private fun notifyDenied() {
        if (Platform.nowEpochMs() - lastDeniedNoticeAt > 15_000L) {
            lastDeniedNoticeAt = Platform.nowEpochMs()
            appendSystemChat("同步被 Firebase 规则拒绝：设置 → Firebase 云房间 → 复制规则，粘贴到控制台后发布")
        }
    }

    override fun setAllowGuestControl(allow: Boolean) {
        if (!isHost || !_state.value.inRoom) return
        _state.update { it.copy(allowGuestControl = allow) }
        scope.launch {
            runCatching {
                val auth = ensureAuth()
                http.patchJson(roomUrl("rooms/$roomCode", auth), """{"memberControl":$allow}""")
            }
        }
    }

    override fun setAllowGuestAddToQueue(allow: Boolean) {
        if (!isHost || !_state.value.inRoom) return
        _state.update { it.copy(allowGuestAddToQueue = allow) }
        scope.launch {
            runCatching {
                val auth = ensureAuth()
                http.patchJson(roomUrl("rooms/$roomCode", auth), """{"addControl":$allow}""")
            }.onFailure {
                // 旧规则没有 addControl 字段会被 401；退回本地显示，并提醒房主更新规则。
                _state.update { it.copy(allowGuestAddToQueue = !allow) }
                appendSystemChat("当前 Firebase 规则不支持独立的加歌权限，请更新设置里的数据库规则")
            }
        }
    }

    override fun sendChat(text: String) {
        val content = text.trim()
        if (content.isEmpty() || !_state.value.inRoom) return
        val now = Platform.nowEpochMs()
        // 本地先回显，云端能写就写（DangoMusic 规则没有 chats 节点，写会被拒绝）。
        _state.update {
            it.copy(
                chats = (it.chats + PartyChatMessage(
                    id = "local-${now}-${content.hashCode()}",
                    from = myName.ifBlank { "我" },
                    text = content.take(200),
                    timeMs = now,
                )).takeLast(120),
            )
        }
        scope.launch {
            val auth = ensureAuth()
            val chat = CloudChat(from = myName, text = content.take(200), at = now)
            val result = runCatching {
                http.postJson(
                    roomUrl("rooms/$roomCode/chats", auth),
                    json.encodeToString(CloudChat.serializer(), chat),
                )
            }
            if (result.isFailure && now - lastChatDeniedAt > 60_000L) {
                lastChatDeniedAt = now
                appendSystemChat("当前数据库规则没有 chats 节点：聊天只在本机显示。需要跨设备聊天可在规则里补一个 chats 节点")
            }
        }
    }

    // ------------------------------------------------------------ 命令

    override fun requestPlayTrack(track: Track, queue: List<Track>) {
        sendRequest(PartyCommandKind.PLAY_TRACK, track = track, queue = queue)
    }

    override fun requestAddToQueue(track: Track) {
        sendRequest(PartyCommandKind.ADD_TRACK, track = track)
    }

    override fun requestToggle(playing: Boolean, positionMs: Long) {
        sendRequest(PartyCommandKind.TOGGLE, positionMs = positionMs, playing = playing)
    }

    override fun requestSeek(positionMs: Long) {
        sendRequest(PartyCommandKind.SEEK, positionMs = positionMs)
    }

    override fun requestNext() {
        sendRequest(PartyCommandKind.NEXT)
    }

    override fun requestPrevious() {
        sendRequest(PartyCommandKind.PREV)
    }

    private fun sendRequest(
        kind: PartyCommandKind,
        track: Track? = null,
        queue: List<Track> = emptyList(),
        positionMs: Long = 0L,
        playing: Boolean = false,
    ) {
        if (isHost || !_state.value.inRoom) return
        val isAdd = kind == PartyCommandKind.ADD_TRACK
        val allowed = if (isAdd) _state.value.allowGuestAddToQueue else _state.value.allowGuestControl
        if (!allowed) {
            appendSystemChat(if (isAdd) "房主还没有开放成员添加歌曲" else "房主还没有开放播放控制")
            return
        }
        scope.launch {
            runCatching {
                val auth = ensureAuth()
                val request = PartyCommand(
                    kind = kind,
                    track = track,
                    queue = queue,
                    positionMs = positionMs,
                    playing = playing,
                ).toCloudRequest(
                    id = "${auth.uid}-${++requestSeq}",
                    by = auth.uid,
                    byName = myName,
                    now = Platform.nowEpochMs(),
                )
                put("rooms/$roomCode/req", json.encodeToString(CloudRequest.serializer(), request), auth)
            }.onFailure { appendSystemChat(friendly(it)) }
        }
    }

    // ------------------------------------------------------------ 轮询

    private fun startHostLoop() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var tick = 0
            while (isActive) {
                delay(1000)
                try {
                    val auth = ensureAuth()
                    // 每 5 秒只读成员 / 控制开关 / 房主：不把整间房的 queue 一起拉下来
                    if (tick % 5 == 0) {
                        val cloud = getRoomMeta(auth)
                        if (cloud != null) {
                            updateMembers(cloud)
                            if (cloud.memberControl != _state.value.allowGuestControl) {
                                _state.update { it.copy(allowGuestControl = cloud.memberControl) }
                            }
                            if (cloud.addControl != _state.value.allowGuestAddToQueue) {
                                _state.update { it.copy(allowGuestAddToQueue = cloud.addControl) }
                            }
                            val now = Platform.nowEpochMs()
                            val stale = cloud.members.filter {
                                it.key != auth.uid && now - it.value.lastSeen > 45_000
                            }.keys
                            for (id in stale) runCatching { delete("rooms/$roomCode/members/$id", auth) }
                        }
                        heartbeat(auth)
                        refreshServerOffset(auth)
                    }
                    if (sseActive && Platform.nowEpochMs() - lastSseEventAt > 45_000L) {
                        sseActive = false
                        Log.i("firebase SSE 静默超时，回退轮询")
                    }
                    // SSE 没连上时才轮询 req 这个小节点
                    if (!sseActive) {
                        val request = getRequest(auth)
                        if (request != null && request.by.isNotBlank() && request.by != auth.uid) {
                            val allowed = if (request.op == "ADD_TRACK") {
                                _state.value.allowGuestAddToQueue
                            } else {
                                _state.value.allowGuestControl
                            }
                            if (allowed) {
                                playback?.handleRemoteCommand(
                                    request.toCommand(
                                        { source, id, mediaId -> resolveOne(source, id, mediaId) },
                                        { refs -> resolveMany(refs) },
                                    ),
                                )
                            }
                            runCatching { delete("rooms/$roomCode/req", auth) }
                        }
                    }
                    tick++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("firebase poll 异常", e)
                }
            }
        }
    }

    private fun startGuestLoop() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var tick = 0
            while (isActive) {
                delay(1000)
                try {
                    val auth = ensureAuth()
                    // 每 5 秒只读成员 / 控制开关 / 房主；state 走 SSE，queue 只在 rev 变化时拉
                    if (tick % 5 == 0) {
                        val cloud = getRoomMeta(auth)
                        if (cloud == null) {
                            _state.update {
                                it.copy(
                                    inRoom = false,
                                    members = emptyList(),
                                    error = "房主已关闭房间",
                                    status = "",
                                )
                            }
                            playback?.applyRemoteSnapshot(PartySnapshot(track = null, playing = false))
                            break
                        }
                        updateMembers(cloud)
                        if (cloud.memberControl != _state.value.allowGuestControl) {
                            _state.update { it.copy(allowGuestControl = cloud.memberControl) }
                        }
                        if (cloud.addControl != _state.value.allowGuestAddToQueue) {
                            _state.update { it.copy(allowGuestAddToQueue = cloud.addControl) }
                        }
                        heartbeat(auth)
                        refreshServerOffset(auth)
                    }
                    if (sseActive && Platform.nowEpochMs() - lastSseEventAt > 45_000L) {
                        sseActive = false
                        Log.i("firebase SSE 静默超时，回退轮询")
                    }
                    // SSE 没连上时才轮询 state 小节点（约 300 字节）
                    if (!sseActive) {
                        val state = getState(auth)
                        if (state != null) {
                            lastStateSignature = "${state.nativeId}|${state.playing}|${state.pos}|${state.at}"
                            applyCloudState(state, auth)
                        }
                    }
                    tick++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("firebase poll 异常", e)
                }
            }
        }
    }

    private suspend fun getState(auth: Auth): CloudState? {
        val text = http.getText(roomUrl("rooms/$roomCode/state", auth)).trim()
        if (text.isBlank() || text == "null") return null
        return runCatching { json.decodeFromString(CloudState.serializer(), text) }.getOrNull()
    }

    private suspend fun getRequest(auth: Auth): CloudRequest? {
        val text = http.getText(roomUrl("rooms/$roomCode/req", auth)).trim()
        if (text.isBlank() || text == "null") return null
        return runCatching { json.decodeFromString(CloudRequest.serializer(), text) }.getOrNull()
    }
    // ------------------------------------------------------------ SSE 实时推送

    /**
     * 用 Firebase REST 的流式接口订阅节点：
     * 房主订阅 req（客人一按下就收到），客人订阅 state（房主一播就收到）。
     * 连接失败连续 5 次就放弃流式，退回每秒轮询（功能不受影响，只是延迟回到 1 秒）。
     */
    private fun startEventStream() {
        sseJob?.cancel()
        sseActive = false
        val target = if (isHost) "req" else "state"
        sseJob = scope.launch {
            var failures = 0
            while (isActive && _state.value.inRoom) {
                try {
                    val auth = ensureAuth()
                    http.streamSse(roomUrl("rooms/$roomCode/$target", auth)) { event, data ->
                        lastSseEventAt = Platform.nowEpochMs()
                        if (event == "keep-alive" || data.isNullOrBlank()) return@streamSse
                        if (!sseActive) Log.i("firebase SSE 已连接 path=$target")
                        sseActive = true
                        if (isHost) handleRequestEvent(data, auth) else handleStateEvent(data, auth)
                    }
                    sseActive = false
                    failures++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    sseActive = false
                    failures++
                    if (failures <= 2) Log.e("firebase SSE 断开，准备重连", e)
                }
                if (failures >= 5) {
                    Log.i("firebase SSE 连续失败 $failures 次，改用轮询")
                    break
                }
                delay(2000)
            }
        }
    }

    private suspend fun handleStateEvent(data: String, auth: Auth) {
        val node = extractDataNode(data) ?: return
        val state = runCatching { json.decodeFromJsonElement(CloudState.serializer(), node) }.getOrNull() ?: return
        lastStateSignature = "${state.nativeId}|${state.playing}|${state.pos}|${state.at}"
        applyCloudState(state, auth)
    }

    private suspend fun handleRequestEvent(data: String, auth: Auth) {
        val node = extractDataNode(data) ?: return
        val request = runCatching { json.decodeFromJsonElement(CloudRequest.serializer(), node) }.getOrNull() ?: return
        if (request.by.isBlank() || request.by == auth.uid) return
        val allowed = if (request.op == "ADD_TRACK") {
            _state.value.allowGuestAddToQueue
        } else {
            _state.value.allowGuestControl
        }
        if (allowed) {
            playback?.handleRemoteCommand(
                request.toCommand(
                    { source, id, mediaId -> resolveOne(source, id, mediaId) },
                    { refs -> resolveMany(refs) },
                ),
            )
        }
        runCatching { delete("rooms/$roomCode/req", auth) }
    }

    /** Firebase 流式事件的 data 是 {"path":"/","data":{...}}；节点被删除时 data 为 null。 */
    private fun extractDataNode(data: String): kotlinx.serialization.json.JsonElement? {
        val root = runCatching { Json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return null
        val node = root["data"] ?: return null
        if (node is kotlinx.serialization.json.JsonNull) return null
        return node
    }
    /** 写一个 Firebase 服务器时间戳再读回来，算出本机与服务器时差（同 DangoMusic 的做法）。 */
    private suspend fun refreshServerOffset(auth: Auth) {
        runCatching {
            val before = Platform.nowEpochMs()
            val text = http.putJson(roomUrl("clock/${auth.uid}", auth), """{".sv":"timestamp"}""").trim()
            val after = Platform.nowEpochMs()
            text.toLongOrNull()?.let { serverOffset = it - (before + after) / 2 }
        }
    }

    private suspend fun applyCloudState(state: CloudState, auth: Auth) {
        val serverNow = Platform.nowEpochMs() + serverOffset
        val target = if (state.playing) {
            (state.pos + (serverNow - state.at).coerceAtLeast(0L)).coerceAtLeast(0L)
        } else {
            state.pos
        }
        var snapshot = state.toSnapshot { source, id, mediaId -> resolveOne(source, id, mediaId) }
            .copy(positionMs = target, atEpochMs = serverNow)
        // 队列版本变了才去拉 queue 节点；平时只轮询 state，省流量。
        val rev = state.queueRev
        if (rev == null) {
            // 规则不支持 queueRev（或还没有过队列变更）：不要沿用上一轮的旧队列，
            // 否则换歌单后会一直显示过期的待播放列表。
            remoteQueue = emptyList()
        } else if (rev != lastFetchedQueueRev) {
            lastFetchedQueueRev = rev
            runCatching { fetchQueue(auth) }.onSuccess { remoteQueue = it }
        }
        if (remoteQueue.isNotEmpty()) {
            snapshot = snapshot.copy(queue = remoteQueue)
        }
        _state.update { it.copy(snapshot = snapshot) }
        playback?.applyRemoteSnapshot(snapshot)
    }

    /** 单首解析：本地缓存优先，没有再回源平台详情接口。加超时，避免网络卡住把房间状态一起拖死。 */
    private suspend fun resolveOne(source: MusicSource, id: String, mediaId: String): Track? {
        if (id.isBlank()) return null
        TrackMetaCache.find(source, id)?.let { return it }
        val resolved = withTimeoutOrNull(6_000L) {
            runCatching { trackResolver?.resolveOne(source, id, mediaId) }.getOrNull()
        } ?: return null
        TrackMetaCache.remember(resolved)
        return resolved
    }

    /** 批量解析队列身份；解析器按顺序返回，缺的用空元信息占位，避免整条队列丢掉。 */
    private suspend fun resolveMany(refs: List<TrackRef>): List<Track> {
        if (refs.isEmpty()) return emptyList()
        val resolved = withTimeoutOrNull(10_000L) {
            runCatching { trackResolver?.resolveMany(refs) }.getOrNull()
        }.orEmpty()
        val byKey = resolved.associateBy { it.key }
        return refs.map { ref ->
            byKey["${ref.source}:${ref.id}"] ?: Track(
                source = runCatching { MusicSource.valueOf(ref.source) }.getOrDefault(MusicSource.NETEASE),
                id = ref.id,
                name = "",
                artists = "",
                mediaId = ref.mediaId,
            )
        }
    }

    /** queue 节点存的是身份行格式（旧数据可能是完整 Track JSON），解出后按需回查元信息。 */
    private suspend fun fetchQueue(auth: Auth): List<Track> {
        val text = http.getText(roomUrl("rooms/$roomCode/queue", auth)).trim()
        if (text.isBlank() || text == "null") return emptyList()
        val raw = runCatching { Json.parseToJsonElement(text).jsonPrimitive.content }.getOrNull() ?: return emptyList()
        val decoded = decodeTrackRefs(raw)
        if (decoded.legacy.isNotEmpty()) {
            TrackMetaCache.rememberAll(decoded.legacy)
            return decoded.legacy
        }
        return resolveMany(decoded.refs)
    }

    private suspend fun heartbeat(auth: Auth) {
        put(
            "rooms/$roomCode/members/${auth.uid}",
            json.encodeToString(CloudMember.serializer(), CloudMember(myName, Platform.nowEpochMs())),
            auth,
        )
    }

    private fun updateMembers(cloud: CloudRoom) {
        val members = membersOf(cloud)
        _state.update { if (it.members != members) it.copy(members = members) else it }
    }

    private fun membersOf(cloud: CloudRoom): List<PartyMember> {
        val now = Platform.nowEpochMs()
        val list = cloud.members.entries
            .filter { (id, member) -> id == cloud.host || now - member.lastSeen < 30_000L }
            .map { (id, member) -> PartyMember(id, member.name.ifBlank { "听友" }, isHost = id == cloud.host) }
            .sortedWith(compareByDescending<PartyMember> { it.isHost }.thenBy { it.name })
            .toMutableList()
        if (list.none { it.isHost } && cloud.host.isNotBlank()) {
            list.add(0, PartyMember(cloud.host, cloud.hostName.ifBlank { "房主" }, isHost = true))
        }
        return list
    }

    private fun appendSystemChat(text: String) {
        if (text.isBlank()) return
        val chat = PartyChatMessage(
            id = "system-${Platform.nowEpochMs()}-${text.hashCode()}",
            from = "系统",
            text = text,
            timeMs = Platform.nowEpochMs(),
            system = true,
        )
        _state.update { it.copy(chats = (it.chats + chat).takeLast(120)) }
    }

    // ------------------------------------------------------------ Firebase REST / Auth

    private fun requireConfig() {
        if (!config.valid) {
            throw MusicException("请先在「设置 → Firebase 云房间」填写 Firebase Database URL")
        }
    }

    private fun roomUrl(path: String, auth: Auth): String {
        val relay = config.relayBase()
        val base = if (relay.isNotEmpty()) {
            "$relay/db/${path.trimStart('/')}.json"
        } else {
            "${config.baseUrl()}/${path.trimStart('/')}.json"
        }
        return if (auth.token.isBlank()) base else "$base?auth=${auth.token.encodeURLParameter()}"
    }

    private suspend fun getRoom(code: String, auth: Auth): CloudRoom? {
        val text = http.getText(roomUrl("rooms/$code", auth))
        if (text.isBlank() || text == "null") return null
        return json.decodeFromString(CloudRoom.serializer(), text)
    }

    private suspend fun getHost(auth: Auth): String? {
        val text = http.getText(roomUrl("rooms/$roomCode/host", auth)).trim()
        if (text.isBlank() || text == "null") return null
        return runCatching { Json.parseToJsonElement(text).jsonPrimitive.content }.getOrNull()
    }

    private suspend fun getMembers(auth: Auth): Map<String, CloudMember>? {
        val text = http.getText(roomUrl("rooms/$roomCode/members", auth)).trim()
        if (text.isBlank() || text == "null") return null
        return runCatching {
            json.decodeFromString(MapSerializer(String.serializer(), CloudMember.serializer()), text)
        }.getOrNull()
    }

    private suspend fun getMemberControl(auth: Auth): Boolean? {
        val text = http.getText(roomUrl("rooms/$roomCode/memberControl", auth)).trim()
        if (text.isBlank() || text == "null") return null
        return text.toBooleanStrictOrNull()
    }

    private suspend fun getAddControl(auth: Auth): Boolean? {
        val text = http.getText(roomUrl("rooms/$roomCode/addControl", auth)).trim()
        if (text.isBlank() || text == "null") return null
        return text.toBooleanStrictOrNull()
    }

    /**
     * 5 秒心跳只读“房间元信息”：房主、成员、控制开关。
     * 不读 state / queue / req —— 否则“播放全部”的大歌单（哪怕压缩后几十 KB）会被每 5 秒下载一遍。
     * 返回 null 只在房主节点不存在时发生（房间被删 / 尚未建好），网络异常会直接抛给轮询循环。
     */
    private suspend fun getRoomMeta(auth: Auth): CloudRoom? {
        val host = getHost(auth) ?: return null
        val members = getMembers(auth) ?: emptyMap()
        val control = getMemberControl(auth) ?: true
        val addControl = getAddControl(auth) ?: true
        return CloudRoom(host = host, memberControl = control, addControl = addControl, members = members)
    }

    /** 仅诊断用：用当前账号向任意路径写一段 JSON。 */
    suspend fun debugPut(path: String, body: String): String = runCatching {
        put(path, body, ensureAuth())
        "ok"
    }.getOrElse { e -> (e.message ?: "fail").lineSequence().first().take(80) }
    private suspend fun put(path: String, body: String, auth: Auth) {
        try {
            http.putJson(roomUrl(path, auth), body)
            Log.i("firebase put ok path=$path len=${body.length}")
        } catch (e: Exception) {
            Log.e("firebase put 失败 path=$path len=${body.length}", e)
            throw e
        }
    }

    private suspend fun delete(path: String, auth: Auth) {
        http.delete(roomUrl(path, auth))
    }

    private data class Auth(val token: String, val uid: String)

    private fun loadSavedAuth() {
        val text = storage?.readText("firebase_auth.json") ?: return
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        refreshToken = root.str("refreshToken").ifBlank { "" }
        uid = root.str("uid").ifBlank { "" }
    }

    private fun saveAuth() {
        val target = storage ?: return
        val text = """{"uid":${JsonPrimitive(uid)},"refreshToken":${JsonPrimitive(refreshToken)}}"""
        runCatching { target.writeText("firebase_auth.json", text) }
    }

    private suspend fun ensureAuth(): Auth {
        // API Key 留空 = 不使用 Google 匿名登录，直接访问公开规则的数据库（国内网络更友好）。
        if (config.apiKey.isBlank()) {
            if (uid.isBlank()) uid = "local-" + Random.nextLong(0, Long.MAX_VALUE).toString(16)
            return Auth("", uid)
        }
        val now = Platform.nowEpochMs()
        val cached = idToken
        if (!cached.isNullOrBlank() && uid.isNotBlank() && now < tokenExpiresAt - 60_000L) {
            return Auth(cached, uid)
        }
        return authMutex.withLock {
            val current = idToken
            if (!current.isNullOrBlank() && uid.isNotBlank() &&
                Platform.nowEpochMs() < tokenExpiresAt - 60_000L
            ) {
                return@withLock Auth(current, uid)
            }
            val refresh = refreshToken
            if (!refresh.isNullOrBlank()) {
                val refreshed = runCatching { refreshAuth(refresh) }.getOrNull()
                if (refreshed != null) return@withLock refreshed
            }
            signUpAnonymous()
        }
    }

    private fun signUpUrl(): String {
        val relay = config.relayBase()
        return if (relay.isNotEmpty()) {
            "$relay/id/v1/accounts:signUp"
        } else {
            "https://identitytoolkit.googleapis.com/v1/accounts:signUp"
        }
    }

    private fun refreshUrl(): String {
        val relay = config.relayBase()
        return if (relay.isNotEmpty()) {
            "$relay/token/v1/token"
        } else {
            "https://securetoken.googleapis.com/v1/token"
        }
    }

    private suspend fun signUpAnonymous(): Auth {
        val key = config.apiKey.encodeURLParameter()
        val text = http.postJson(
            "${signUpUrl()}?key=$key",
            """{"returnSecureToken":true}""",
        )
        val root = Json.parseToJsonElement(text).jsonObject
        val token = root.str("idToken")
        val localId = root.str("localId")
        if (token.isBlank() || localId.isBlank()) {
            throw MusicException("Firebase 匿名登录失败，请检查 API Key 和匿名登录是否开启")
        }
        val refresh = root.str("refreshToken")
        val expires = root.str("expiresIn").toLongOrNull() ?: 3600L
        idToken = token
        refreshToken = refresh
        tokenExpiresAt = Platform.nowEpochMs() + expires * 1000L
        uid = localId
        saveAuth()
        return Auth(token, localId)
    }

    private suspend fun refreshAuth(refresh: String): Auth {
        val key = config.apiKey.encodeURLParameter()
        val body = "grant_type=refresh_token&refresh_token=${refresh.encodeURLParameter()}"
        val text = http.postForm("${refreshUrl()}?key=$key", body)
        val root = Json.parseToJsonElement(text).jsonObject
        val token = root.str("access_token")
        val localId = root.str("user_id")
        if (token.isBlank() || localId.isBlank()) {
            throw MusicException("Firebase 登录状态已过期，请重新创建 / 加入房间")
        }
        val newRefresh = root.str("refresh_token").ifBlank { refresh }
        val expires = root.str("expires_in").toLongOrNull() ?: 3600L
        idToken = token
        refreshToken = newRefresh
        tokenExpiresAt = Platform.nowEpochMs() + expires * 1000L
        uid = localId
        saveAuth()
        return Auth(token, localId)
    }

    private fun friendly(error: Throwable): String {
        val message = error.message.orEmpty()
        return when {
            message.contains("API key not valid", ignoreCase = true) ->
                "Firebase API Key 无效，请从 Firebase 项目设置里复制 Web API Key"
            message.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                message.contains("ADMIN_ONLY_OPERATION", ignoreCase = true) ->
                "Firebase 项目未开启匿名登录：Authentication → Sign-in method → Anonymous"
            message.contains("Permission denied", ignoreCase = true) ||
                message.contains("PERMISSION_DENIED", ignoreCase = true) ->
                "Firebase 数据库规则拒绝了同步：设置 → Firebase 云房间 → 复制规则，粘贴到控制台后发布"
            message.contains("Failed to resolve", ignoreCase = true) ||
                message.contains("Unable to resolve host", ignoreCase = true) ||
                message.contains("Network", ignoreCase = true) ->
                "无法连接 Firebase，请检查 Database URL 和网络"
            message.isBlank() -> "Firebase 请求失败，请稍后重试"
            else -> message
        }
    }
}
