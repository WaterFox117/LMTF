package app.listentogether.party

import app.listentogether.core.Log
import app.listentogether.core.MusicSource
import app.listentogether.core.Storage
import app.listentogether.core.Track
import app.listentogether.core.party.ChatHistoryStore
import app.listentogether.core.party.CloudRequest
import app.listentogether.core.party.CloudState
import app.listentogether.core.party.PartyChatMessage
import app.listentogether.core.party.PartyCommand
import app.listentogether.core.party.PartyCommandKind
import app.listentogether.core.party.PartyDefaults
import app.listentogether.core.party.PartyInteractionEvent
import app.listentogether.core.party.PartyMember
import app.listentogether.core.party.PartyNotice
import app.listentogether.core.party.PartyNoticeMode
import app.listentogether.core.party.PartyPlayback
import app.listentogether.core.party.PartyService
import app.listentogether.core.party.PartySnapshot
import app.listentogether.core.party.PartyNoticeImage
import app.listentogether.core.party.PartyTrackResolver
import app.listentogether.core.party.PartyUiState
import app.listentogether.core.party.TrackRef
import app.listentogether.core.party.decodeTrackRefs
import app.listentogether.core.party.encodeTrackRefs
import app.listentogether.core.party.toCloudRequest
import app.listentogether.core.party.toCommand
import app.listentogether.core.party.toCloudState
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.intOrNull
import java.io.File
import kotlin.random.Random

/**
 * 自建服务器房间。
 *
 * 走一条 WebSocket，只传歌曲身份 + 播放位置，歌名封面由客户端自己查缓存或回源
 * （[CloudState] / [CloudRequest]）。
 *
 *  - `state.at` 由**服务端**盖时间戳，两端时钟不同步也不会漂；
 *  - 普通房间在服务端内存里，房主一走房间就关；
 *  - 服务端启动时创建的公共房间是常驻房间，第一个进入的成员成为房主，不需要口令。
 */
class ServerPartyService(private val storage: Storage) : PartyService {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    private val _state = MutableStateFlow(PartyUiState())
    override val state: StateFlow<PartyUiState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playback: PartyPlayback? = null
    private var resolver: PartyTrackResolver? = null
    private var connectJob: Job? = null
    private var socket: io.ktor.client.plugins.websocket.DefaultClientWebSocketSession? = null
    private var client: HttpClient? = null

    private var baseUrl = DEFAULT_SERVER
    private var uid = ""
    private var nickname = ""
    private var roomCode = ""
    private var isHost = false
    private var lastState: CloudState? = null
    private var queueRev = 0
    private var sentQueueRev = -1
    private var remoteQueue: List<Track> = emptyList()
    private var lastPingAt = 0L
    private val noticeDownloads = mutableSetOf<String>()
    private val totpVault = TotpVault(storage)
    private val chatHistory = ChatHistoryStore(storage)
    private var usedCachedSecret = false

    override fun attach(playback: PartyPlayback) {
        this.playback = playback
    }

    override fun setTrackResolver(resolver: PartyTrackResolver) {
        this.resolver = resolver
    }

    /** 服务端地址由设置页/AppState 注入；`ws://host:port` 或 `http(s)://host:port` 都接受。 */
    override fun updateServerConfig(url: String) {
        baseUrl = url.trim().ifBlank { DEFAULT_SERVER }
    }

    // ---------------------------------------------------------------- 进出房间

    override suspend fun host(port: Int, nickname: String, code: String): Result<String> = connect(
        role = "host",
        nickname = nickname,
        code = code,
    ).map { "$baseUrl/room/$code" }

    override suspend fun join(address: String, nickname: String, code: String, totp: String): Result<Unit> =
        connect(role = "guest", nickname = nickname, code = code, totp = totp).map { }

    override suspend fun joinPublic(nickname: String): Result<Unit> =
        connect(role = "guest", nickname = nickname, code = PartyDefaults.PUBLIC_ROOM_CODE).map { }

    private suspend fun connect(role: String, nickname: String, code: String, totp: String = ""): Result<String> {
        if (code.isBlank()) return Result.failure(Exception("房间口令不能为空"))
        leave()
        this.nickname = nickname.ifBlank { "听友" }
        roomCode = code.trim()
        uid = localUid()
        val cachedSecret = totpVault.get(totpScope())
        val savedChats = chatHistory.load(chatScope())
        usedCachedSecret = totp.isBlank() && !cachedSecret.isNullOrBlank()
        val codeToSend = totp.trim().ifBlank {
            cachedSecret?.takeIf { it.isNotBlank() }?.let { totpCode(it) }.orEmpty()
        }
        _state.update {
            it.copy(
                inRoom = false,
                isHost = role == "host",
                isPublic = roomCode == PartyDefaults.PUBLIC_ROOM_CODE,
                roomCode = roomCode,
                address = baseUrl,
                myName = this.nickname,
                myId = uid,
                connecting = true,
                error = null,
                status = "正在连接服务器…",
                members = emptyList(),
                chats = savedChats,
                interactions = emptyList(),
                snapshot = null,
                notice = PartyNotice(),
            )
        }
        val totpQuery = if (codeToSend.isBlank()) "" else "&totp=" + enc(codeToSend)
        val url = wsBase() + "/ws?room=" + enc(roomCode) + "&uid=" + enc(uid) + "&name=" + enc(this.nickname) + "&role=" + role + totpQuery
        val latch = kotlinx.coroutines.CompletableDeferred<Result<String>>()
        connectJob = scope.launch {
            try {
                val http = client ?: HttpClient(CIO) {
                    install(WebSockets) { pingIntervalMillis = 20_000 }
                }.also { client = it }
                http.webSocket(urlString = url) {
                    socket = this
                    for (frame in incoming) {
                        if (frame is Frame.Text) {
                            handle(frame.readText())
                            // 只有收到 welcome 才算真正进房。
                            if (!latch.isCompleted && _state.value.inRoom) {
                                latch.complete(Result.success(roomCode))
                            }
                        }
                    }
                }
                // 正常关闭（比如服务端踢掉）
                if (!latch.isCompleted) latch.complete(Result.failure(Exception("服务器关闭了连接")))
                handleDisconnected("连接已断开")
            } catch (e: Exception) {
                if (!latch.isCompleted) latch.complete(Result.failure(e))
                handleDisconnected(e.message ?: "连接服务器失败")
            } finally {
                socket = null
            }
        }
        // 等握手成功或失败，最多 12 秒
        return kotlinx.coroutines.withTimeoutOrNull(12_000L) { latch.await() }
            ?: Result.failure(Exception("连接服务器超时，请确认地址和端口"))
    }

    override fun leave() {
        connectJob?.cancel()
        connectJob = null
        socket = null
        roomCode = ""
        isHost = false
        lastState = null
        queueRev = 0
        sentQueueRev = -1
        remoteQueue = emptyList()
        usedCachedSecret = false
        _state.update {
            PartyUiState(myName = nickname, address = baseUrl)
        }
    }

    override fun clearError() {
        if (_state.value.error != null) _state.update { it.copy(error = null) }
    }

    private fun handleDisconnected(reason: String) {
        val wasInRoom = _state.value.inRoom
        socket = null
        _state.update {
            it.copy(
                inRoom = false,
                connecting = false,
                status = "",
                error = if (wasInRoom) reason else it.error ?: reason,
            )
        }
    }

    private fun ensureHttpClient(): HttpClient =
        client ?: HttpClient(CIO) {
            install(WebSockets) { pingIntervalMillis = 20_000 }
        }.also { client = it }

    /**
     * 拉取服务器公告。只拿清单，不主动下载图片：
     * 文字模式不产生图片流量；图片模式也只把已经缓存过的图填进 path，没缓存的留给 UI 真正要显示时再拉。
     */
    private suspend fun refreshNotice(expectedRoom: String) {
        runCatching {
            val http = ensureHttpClient()
            val response = http.get(httpBase() + "/api/notice")
            if (!response.status.isSuccess()) return
            val root = json.parseToJsonElement(response.bodyAsText()).jsonObject
            val mode = if (root["mode"]?.jsonPrimitive?.content == "images") {
                PartyNoticeMode.IMAGES
            } else {
                PartyNoticeMode.TEXT
            }
            val text = root["text"]?.jsonPrimitive?.content.orEmpty()
            val images = mutableListOf<PartyNoticeImage>()
            if (mode == PartyNoticeMode.IMAGES) {
                val dir = noticeCacheDir()
                val array = root["images"] as? JsonArray
                if (array != null) {
                    for (element in array) {
                        val item = element.jsonObject
                        val name = item["name"]?.jsonPrimitive?.content.orEmpty()
                        val hash = item["hash"]?.jsonPrimitive?.content.orEmpty()
                        val url = item["url"]?.jsonPrimitive?.content.orEmpty()
                        if (hash.isBlank() || url.isBlank()) continue
                        val cached = File(dir, "$hash.img")
                        val path = if (cached.isFile && cached.length() > 0L) cached.absolutePath else ""
                        images += PartyNoticeImage(hash = hash, path = path, name = name, url = url)
                    }
                }
                if (images.isNotEmpty()) {
                    val keep = images.map { "${it.hash}.img" }.toSet()
                    dir.listFiles()?.forEach { file ->
                        if (file.isFile && file.extension == "img" && file.name !in keep) file.delete()
                    }
                }
            }
            if (roomCode == expectedRoom) {
                _state.update {
                    it.copy(notice = PartyNotice(mode = mode, text = text, images = images))
                }
            }
        }.onFailure { Log.e("notice 刷新失败", it) }
    }

    private fun noticeCacheDir(): File =
        File(storage.cachePath("notice_images/${serverCacheKey()}/.keep")).parentFile

    /** 轮播图懒加载：只有当前这一张真正要显示时，才按哈希下载并写回对应图片的本地路径。 */
    override fun ensureNoticeImage(hash: String) {
        if (hash.isBlank()) return
        val current = _state.value.notice
        if (current.mode != PartyNoticeMode.IMAGES) return
        val image = current.images.firstOrNull { it.hash == hash } ?: return
        if (image.path.isNotBlank()) return
        val target = File(noticeCacheDir(), "$hash.img")
        if (target.isFile && target.length() > 0L) {
            updateNoticeImagePath(hash, target.absolutePath)
            return
        }
        if (image.url.isBlank()) return
        val url = image.url
        val expectedRoom = roomCode
        val started = synchronized(noticeDownloads) { noticeDownloads.add(hash) }
        if (!started) return
        scope.launch {
            try {
                val http = ensureHttpClient()
                val response = http.get(httpBase() + url)
                if (!response.status.isSuccess()) return@launch
                val bytes = response.bodyAsBytes()
                if (bytes.isEmpty()) return@launch
                runCatching { target.writeBytes(bytes) }.onFailure {
                    Log.e("notice image 写入失败 name=${image.name}", it)
                    return@launch
                }
                if (roomCode == expectedRoom) updateNoticeImagePath(hash, target.absolutePath)
            } catch (e: Exception) {
                Log.e("notice image 下载失败 name=${image.name}", e)
            } finally {
                synchronized(noticeDownloads) { noticeDownloads.remove(hash) }
            }
        }
    }

    private fun updateNoticeImagePath(hash: String, path: String) {
        _state.update { state ->
            state.copy(
                notice = state.notice.copy(
                    images = state.notice.images.map { image ->
                        if (image.hash == hash) image.copy(path = path) else image
                    },
                ),
            )
        }
    }

    private fun totpScope(): String = "${serverCacheKey()}:$roomCode"

    private fun chatScope(): String = "${serverCacheKey()}:$roomCode"

    private fun serverCacheKey(): String {
        val authority = httpBase().substringAfter("://").trimEnd('/')
        return buildString {
            authority.forEach { ch ->
                append(if (ch.isLetterOrDigit() || ch == '.' || ch == '-' || ch == '_') ch else '_')
            }
        }
    }

    // ---------------------------------------------------------------- 收消息

    private suspend fun handle(text: String) {
        val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        when (obj["type"]?.jsonPrimitive?.content) {
            "error" -> {
                val errorCode = obj["code"]?.jsonPrimitive?.content.orEmpty()
                val message = obj["message"]?.jsonPrimitive?.content.orEmpty()
                if (errorCode == "TOTP_INVALID") totpVault.remove(totpScope())
                _state.update { it.copy(error = message.ifBlank { "服务器拒绝了连接" }) }
            }
            "welcome" -> {
                isHost = obj["host"]?.jsonPrimitive?.content?.toBoolean() ?: false
                if (!isHost && usedCachedSecret) {
                    // 本地缓存的密钥已经对不上了：清掉，下次加入需要重新填验证码。
                    totpVault.remove(totpScope())
                }
                usedCachedSecret = false
                _state.update {
                    it.copy(
                        inRoom = true,
                        isHost = isHost,
                        connecting = false,
                        status = "已连接",
                        error = null,
                    )
                }
                obj["hostSecret"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let { secret ->
                    totpVault.put(totpScope(), secret)
                }
                updateMembers(obj)
                val expectedRoom = roomCode
                scope.launch { refreshNotice(expectedRoom) }
                obj["queue"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let { raw ->
                    remoteQueue = resolveQueue(decodeTrackRefs(raw).refs)
                }
                obj["state"]?.let { element ->
                    runCatching { json.decodeFromJsonElement(CloudState.serializer(), element) }
                        .getOrNull()?.let { applyState(it) }
                }
            }
            "members" -> updateMembers(obj)
            "state" -> {
                obj["state"]?.let { element ->
                    runCatching { json.decodeFromJsonElement(CloudState.serializer(), element) }
                        .getOrNull()?.let { applyState(it) }
                }
            }
            "queue" -> {
                queueRev = obj["rev"]?.jsonPrimitive?.content?.toIntOrNull() ?: queueRev
                val refs = decodeTrackRefs(obj["tracks"]?.jsonPrimitive?.content.orEmpty()).refs
                remoteQueue = resolveQueue(refs)
                pushSnapshot()
            }
            "req" -> {
                obj["req"]?.let { element ->
                    runCatching { json.decodeFromJsonElement(CloudRequest.serializer(), element) }.getOrNull()
                        ?.takeIf {
                            it.by != uid && isHost && if (it.op == "ADD_TRACK") {
                                _state.value.allowGuestAddToQueue
                            } else {
                                _state.value.allowGuestControl
                            }
                        }
                        ?.let { request ->
                            val command = request.toCommand(
                                resolveOne = { source, id, mediaId -> resolveTrack(source, id, mediaId) },
                                resolveQueue = { refs -> resolveQueue(refs) },
                            )
                            playback?.handleRemoteCommand(command)
                        }
                }
            }
            "chat" -> {
                val message = PartyChatMessage(
                    id = obj["id"]?.jsonPrimitive?.content.orEmpty(),
                    fromId = obj["fromId"]?.jsonPrimitive?.content.orEmpty(),
                    from = obj["from"]?.jsonPrimitive?.content.orEmpty(),
                    text = obj["text"]?.jsonPrimitive?.content.orEmpty(),
                    timeMs = obj["at"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
                    system = obj["system"]?.jsonPrimitive?.content?.toBoolean() ?: false,
                )
                val merged = chatHistory.append(chatScope(), message)
                _state.update { it.copy(chats = merged) }
            }
            "plugin" -> {
                val pluginId = obj["plugin"]?.jsonPrimitive?.content.orEmpty()
                val action = obj["action"]?.jsonPrimitive?.content.orEmpty()
                val dataObj = obj["data"] as? JsonObject
                if (pluginId == "lmtf.room-interact" && action == "trigger") {
                    val actionId = dataObj?.get("action")?.jsonPrimitive?.content.orEmpty()
                    if (actionId.isNotBlank()) {
                        val event = PartyInteractionEvent(
                            id = dataObj?.get("id")?.jsonPrimitive?.content.orEmpty()
                                .ifBlank { "act-${System.currentTimeMillis()}-${Random.nextInt(1000, 9999)}" },
                            actionId = actionId,
                            fromId = dataObj?.get("fromId")?.jsonPrimitive?.content.orEmpty()
                                .ifBlank { obj["fromId"]?.jsonPrimitive?.content.orEmpty() },
                            fromName = dataObj?.get("fromName")?.jsonPrimitive?.content.orEmpty()
                                .ifBlank { obj["fromName"]?.jsonPrimitive?.content.orEmpty() },
                            emoji = dataObj?.get("emoji")?.jsonPrimitive?.content.orEmpty(),
                            label = dataObj?.get("label")?.jsonPrimitive?.content.orEmpty(),
                            text = dataObj?.get("text")?.jsonPrimitive?.content.orEmpty(),
                            timeMs = dataObj?.get("at")?.jsonPrimitive?.longOrNull
                                ?: obj["at"]?.jsonPrimitive?.longOrNull
                                ?: System.currentTimeMillis(),
                        )
                        _state.update { it.copy(interactions = (it.interactions + event).takeLast(20)) }
                    }
                }
            }
            "pong" -> {
                val sent = obj["t"]?.jsonPrimitive?.longOrNull ?: 0L
                if (sent > 0) {
                    val rtt = (System.currentTimeMillis() - sent).coerceIn(0L, 9999L)
                    _state.update { it.copy(members = it.members.map { m -> if (m.id == uid) m.copy(latencyMs = rtt.toInt()) else m }) }
                }
            }
            "closed" -> {
                handleDisconnected(obj["reason"]?.jsonPrimitive?.content ?: "房间已关闭")
            }
        }
    }

    private fun updateMembers(obj: JsonObject) {
        val allow = obj["memberControl"]?.jsonPrimitive?.content?.toBoolean() ?: true
        val allowAdd = obj["addControl"]?.jsonPrimitive?.content?.toBoolean() ?: true
        val hostId = obj["hostId"]?.jsonPrimitive?.content.orEmpty()
        val members = runCatching {
            json.parseToJsonElement(obj["members"].toString()).let { element ->
                (element as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { item ->
                    val m = item.jsonObject
                    val id = m["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    PartyMember(
                        id = id,
                        name = m["name"]?.jsonPrimitive?.content.orEmpty(),
                        isHost = m["host"]?.jsonPrimitive?.content?.toBoolean() ?: (id == hostId),
                    )
                }
            }
        }.getOrDefault(emptyList())
        // TOTP 房间允许多个房主：自己的权限看成员列表里自己的 host 标记，不再只看单一 hostId。
        members.firstOrNull { it.id == uid }?.let { isHost = it.isHost }
        _state.update {
            it.copy(
                members = members,
                allowGuestControl = allow,
                allowGuestAddToQueue = allowAdd,
                isHost = isHost,
            )
        }
    }

    private suspend fun applyState(state: CloudState) {
        lastState = state
        val track = resolveStateTrack(state) ?: return
        // 服务端已经给 at 盖了时间戳，这里的 pos 就是「服务端收到那一刻」的位置，
        // 网络往返只有几十毫秒，不需要再按本地时钟补偿。
        val snapshot = PartySnapshot(
            track = track,
            positionMs = state.pos,
            playing = state.playing,
            queue = remoteQueue.ifEmpty { listOf(track) },
            atEpochMs = state.at,
        )
        _state.update { it.copy(snapshot = snapshot) }
        playback?.applyRemoteSnapshot(snapshot)
    }

    /** 队列拉取成功后把最新快照推给播放器（换歌单时用）。 */
    private fun pushSnapshot() {
        val st = _state.value.snapshot ?: return
        val track = st.track ?: return
        val merged = st.copy(queue = remoteQueue.ifEmpty { listOf(track) })
        _state.update { it.copy(snapshot = merged) }
        playback?.applyRemoteSnapshot(merged)
    }

    private suspend fun resolveStateTrack(state: CloudState): Track? {
        val source = runCatching { MusicSource.valueOf(state.source) }.getOrDefault(MusicSource.NETEASE)
        val id = state.nativeId.ifBlank { state.trackId.takeIf { it > 0 }?.toString().orEmpty() }
        if (id.isBlank()) return null
        return resolveTrack(source, id, state.mediaId)
    }

    private suspend fun resolveTrack(source: MusicSource, id: String, mediaId: String): Track? =
        resolver?.resolveOne(source, id, mediaId)

    private suspend fun resolveQueue(refs: List<TrackRef>): List<Track> =
        resolver?.resolveMany(refs).orEmpty()

    // ---------------------------------------------------------------- 发消息

    override fun publish(snapshot: PartySnapshot) {
        val socket = socket ?: return
        if (!isHost) return
        scope.launch {
            runCatching {
                val state = snapshot.copy(atEpochMs = System.currentTimeMillis()).toCloudState()
                lastState = state
                val message = buildJsonObject {
                    put("type", "state")
                    put("state", json.encodeToJsonElement(CloudState.serializer(), state))
                }
                socket.send(Frame.Text(message.toString()))
                // 队列只在变化时发一次，避免每几秒重复几 KB
                val refs = snapshot.queue
                if (refs.isNotEmpty() && refs.hashCode() != sentQueueRev) {
                    sentQueueRev = refs.hashCode()
                    val queueMessage = buildJsonObject {
                        put("type", "queue")
                        put("rev", ++queueRev)
                        put("tracks", encodeTrackRefs(refs))
                    }
                    socket.send(Frame.Text(queueMessage.toString()))
                }
            }.onFailure { Log.e("server party publish 失败", it) }
        }
    }

    override fun requestPlayTrack(track: Track, queue: List<Track>) {
        sendCommand(PartyCommand(PartyCommandKind.PLAY_TRACK, track = track, queue = queue))
    }

    override fun requestAddToQueue(track: Track) {
        sendCommand(PartyCommand(PartyCommandKind.ADD_TRACK, track = track))
    }

    override fun requestToggle(playing: Boolean, positionMs: Long) {
        sendCommand(PartyCommand(PartyCommandKind.TOGGLE, positionMs = positionMs, playing = playing))
    }

    override fun requestSeek(positionMs: Long) {
        sendCommand(PartyCommand(PartyCommandKind.SEEK, positionMs = positionMs))
    }

    override fun requestNext() = sendCommand(PartyCommand(PartyCommandKind.NEXT))

    override fun requestPrevious() = sendCommand(PartyCommand(PartyCommandKind.PREV))

    private fun sendCommand(command: PartyCommand) {
        val socket = socket ?: return
        if (isHost) return
        val allowed = if (command.kind == PartyCommandKind.ADD_TRACK) {
            _state.value.allowGuestAddToQueue
        } else {
            _state.value.allowGuestControl
        }
        if (!allowed) return
        scope.launch {
            runCatching {
                val request = command.toCloudRequest(
                    id = "$uid-${System.nanoTime()}",
                    by = uid,
                    byName = nickname,
                    now = System.currentTimeMillis(),
                )
                val message = buildJsonObject {
                    put("type", "req")
                    put("req", json.encodeToJsonElement(CloudRequest.serializer(), request))
                }
                socket.send(Frame.Text(message.toString()))
            }.onFailure { Log.e("server party 指令发送失败", it) }
        }
    }

    override fun sendChat(text: String) {
        val clean = text.trim().take(500)
        if (clean.isEmpty()) return
        val socket = socket ?: return
        scope.launch {
            runCatching {
                socket.send(Frame.Text(buildJsonObject { put("type", "chat"); put("text", clean) }.toString()))
            }
        }
    }

    override fun clearChatHistory() {
        val scopeKey = chatScope()
        if (roomCode.isNotBlank()) chatHistory.clear(scopeKey)
        _state.update { it.copy(chats = emptyList()) }
    }

    override fun sendRoomInteraction(actionId: String) {
        val cleanAction = actionId.trim().take(40)
        if (cleanAction.isEmpty()) return
        val data = buildJsonObject { put("action", cleanAction) }.toString()
        sendPluginMessage("lmtf.room-interact", "trigger", data)
    }

    override fun sendPluginMessage(pluginId: String, action: String, dataJson: String) {
        val cleanPlugin = pluginId.trim().take(80)
        val cleanAction = action.trim().take(80)
        if (cleanPlugin.isEmpty() || cleanAction.isEmpty()) return
        val socket = socket ?: return
        scope.launch {
            runCatching {
                val dataElement = runCatching { json.parseToJsonElement(dataJson) }.getOrNull() ?: JsonObject(emptyMap())
                val payload = buildJsonObject {
                    put("type", "plugin")
                    put("plugin", cleanPlugin)
                    put("action", cleanAction)
                    put("data", dataElement)
                }
                socket.send(Frame.Text(payload.toString()))
            }
        }
    }

    override fun setAllowGuestControl(allow: Boolean) {
        val socket = socket ?: return
        if (!isHost) return
        _state.update { it.copy(allowGuestControl = allow) }
        scope.launch {
            runCatching {
                socket.send(Frame.Text(buildJsonObject { put("type", "allow"); put("value", allow) }.toString()))
            }
        }
    }

    override fun setAllowGuestAddToQueue(allow: Boolean) {
        val socket = socket ?: return
        if (!isHost) return
        _state.update { it.copy(allowGuestAddToQueue = allow) }
        scope.launch {
            runCatching {
                socket.send(Frame.Text(buildJsonObject { put("type", "allowAdd"); put("value", allow) }.toString()))
            }
        }
    }

    /** 只测房间服务器（`/health`）。 */
    override suspend fun testConnection(): Result<String> {
        val url = baseUrl
        if (url.isBlank()) return Result.failure(Exception("还没有填服务器地址"))
        val attempt = kotlinx.coroutines.withTimeoutOrNull(6_000L) {
            runCatching {
                val http = client ?: HttpClient(CIO) { install(WebSockets) { pingIntervalMillis = 20_000 } }.also { client = it }
                val response = http.get("${httpBase()}/health")
                val code = response.status.value
                if (code !in 200..299) throw Exception("服务器返回 HTTP $code")
                "服务器可用：$url"
            }
        }
        return attempt ?: Result.failure(Exception("连接超时（6 秒没响应），检查地址、端口和防火墙"))
    }

    // ---------------------------------------------------------------- 工具

    private fun wsBase(): String {
        val raw = baseUrl.trim().trimEnd('/')
        val scheme = when {
            raw.startsWith("wss://") -> "wss://"
            raw.startsWith("ws://") -> "ws://"
            raw.startsWith("https://") -> "wss://"
            else -> "ws://"
        }
        val rest = raw.substringAfter("://", raw)
        return scheme + rest
    }

    private fun httpBase(): String {
        val raw = baseUrl.trim().trimEnd('/')
        val scheme = when {
            raw.startsWith("wss://") -> "https://"
            raw.startsWith("ws://") -> "http://"
            raw.startsWith("https://") -> "https://"
            raw.startsWith("http://") -> "http://"
            else -> "http://"
        }
        val rest = raw.substringAfter("://", raw)
        return scheme + rest
    }

    private fun localUid(): String {
        val existing = storage.readText("party_uid.txt")?.trim().orEmpty()
        if (existing.isNotBlank()) return existing
        val fresh = "u" + Random.nextLong(1_000_000_000_000L, 9_999_999_999_999L)
        runCatching { storage.writeText("party_uid.txt", fresh) }
        return fresh
    }

    private fun enc(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")

    private companion object {
        /** 所有客户端共用的默认服务端，定义在 commonMain 的 PartyDefaults 里。 */
        val DEFAULT_SERVER = app.listentogether.core.party.PartyDefaults.SERVER_URL
    }
}
