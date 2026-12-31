package app.listentogether.party

import app.listentogether.core.Log
import app.listentogether.core.MusicSource
import app.listentogether.core.QueueItem
import app.listentogether.core.RepeatMode
import app.listentogether.core.Storage
import app.listentogether.core.Track
import app.listentogether.core.TrackMetaCache
import app.listentogether.core.party.ChatHistoryStore
import app.listentogether.core.party.CloudPlaybackState
import app.listentogether.core.party.CloudQueueItem
import app.listentogether.core.party.PartyChatMessage
import app.listentogether.core.party.PartyDefaults
import app.listentogether.core.party.PartyInteractionEvent
import app.listentogether.core.party.PartyMember
import app.listentogether.core.party.PartyNotice
import app.listentogether.core.party.PartyNoticeImage
import app.listentogether.core.party.PartyNoticeMode
import app.listentogether.core.party.PartyPlayback
import app.listentogether.core.party.PartyService
import app.listentogether.core.party.PartySnapshot
import app.listentogether.core.party.PartyTrackResolver
import app.listentogether.core.party.PartyUiState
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import kotlin.random.Random

/**
 * 自建服务器房间客户端实现。
 *
 * 走一条 WebSocket，采用服务端权威队列模型：
 *  - 队列里的每首歌都是带全局唯一 `itemId` 的点歌实例，不去重；
 *  - 所有成员（包括房主）通过原子 `room_cmd` 向服务端发起点歌、插播、切歌、删歌等指令，
 *    由服务端统一校验权限并广播最新权威状态；
 *  - 协议只传歌曲身份（`source / id / mediaId`），歌名封面由客户端本地缓存或回源补齐。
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
    private var queueRev = 0
    private var remoteQueue: List<QueueItem> = emptyList()
    private var lastPlayback: CloudPlaybackState? = null
    private var enteredPlaybackRoom = false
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
                hostId = "",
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
                if (!latch.isCompleted) latch.complete(Result.failure(Exception("服务器关闭了连接")))
                handleDisconnected("连接已断开")
            } catch (e: Exception) {
                if (!latch.isCompleted) latch.complete(Result.failure(e))
                handleDisconnected(e.message ?: "连接服务器失败")
            } finally {
                socket = null
            }
        }
        return kotlinx.coroutines.withTimeoutOrNull(12_000L) { latch.await() }
            ?: Result.failure(Exception("连接服务器超时，请确认地址和端口"))
    }

    override fun leave() {
        connectJob?.cancel()
        connectJob = null
        socket = null
        val wasEntered = enteredPlaybackRoom
        enteredPlaybackRoom = false
        roomCode = ""
        isHost = false
        queueRev = 0
        remoteQueue = emptyList()
        lastPlayback = null
        usedCachedSecret = false
        _state.update {
            PartyUiState(myName = nickname, address = baseUrl)
        }
        if (wasEntered) playback?.onLeavePartyRoom()
    }

    override fun clearError() {
        if (_state.value.error != null) _state.update { it.copy(error = null) }
    }

    private fun handleDisconnected(reason: String) {
        val wasInRoom = _state.value.inRoom
        val wasEntered = enteredPlaybackRoom
        enteredPlaybackRoom = false
        socket = null
        remoteQueue = emptyList()
        lastPlayback = null
        _state.update {
            it.copy(
                inRoom = false,
                connecting = false,
                status = "",
                error = if (wasInRoom) reason else it.error ?: reason,
            )
        }
        if (wasEntered) playback?.onLeavePartyRoom()
    }

    private fun ensureHttpClient(): HttpClient =
        client ?: HttpClient(CIO) {
            install(WebSockets) { pingIntervalMillis = 20_000 }
        }.also { client = it }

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
            "notice" -> {
                val message = obj["message"]?.jsonPrimitive?.content.orEmpty()
                val isError = obj["level"]?.jsonPrimitive?.content != "info"
                if (message.isNotBlank()) playback?.onPartyNotice(message, isError)
            }
            "welcome" -> {
                isHost = obj["host"]?.jsonPrimitive?.content?.toBoolean() ?: false
                if (!isHost && usedCachedSecret) {
                    totpVault.remove(totpScope())
                }
                usedCachedSecret = false
                if (!enteredPlaybackRoom) {
                    enteredPlaybackRoom = true
                    playback?.onEnterPartyRoom()
                }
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
                queueRev = obj["queueRev"]?.jsonPrimitive?.intOrNull ?: 0
                val cloudItems = parseQueueItems(obj["queueItems"])
                remoteQueue = resolveQueueItems(cloudItems)
                val pb = parsePlayback(obj["playback"]) ?: CloudPlaybackState(queueRev = queueRev)
                applyRoomSnapshot(pb)
            }
            "members" -> updateMembers(obj)
            "queue_v2" -> {
                queueRev = obj["rev"]?.jsonPrimitive?.intOrNull ?: queueRev
                val cloudItems = parseQueueItems(obj["items"])
                remoteQueue = resolveQueueItems(cloudItems)
                val pb = parsePlayback(obj["playback"]) ?: lastPlayback ?: CloudPlaybackState(queueRev = queueRev)
                applyRoomSnapshot(pb)
            }
            "playback" -> {
                val pb = parsePlayback(obj["playback"]) ?: return
                applyRoomSnapshot(pb)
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

    private fun parseQueueItems(element: kotlinx.serialization.json.JsonElement?): List<CloudQueueItem> {
        if (element == null) return emptyList()
        return runCatching {
            json.decodeFromJsonElement(ListSerializer(CloudQueueItem.serializer()), element)
        }.getOrDefault(emptyList())
    }

    private fun parsePlayback(element: kotlinx.serialization.json.JsonElement?): CloudPlaybackState? {
        if (element == null) return null
        return runCatching {
            json.decodeFromJsonElement(CloudPlaybackState.serializer(), element)
        }.getOrNull()
    }

    private suspend fun resolveQueueItems(items: List<CloudQueueItem>): List<QueueItem> {
        if (items.isEmpty()) return emptyList()
        val resolvedTracks = resolver?.resolveMany(items.map { it.toTrackRef() }).orEmpty()
        return items.mapIndexed { index, raw ->
            val track = resolvedTracks.getOrNull(index) ?: Track(
                source = runCatching { MusicSource.valueOf(raw.source) }.getOrDefault(MusicSource.NETEASE),
                id = raw.id,
                name = "",
                artists = "",
                mediaId = raw.mediaId,
            )
            QueueItem(
                itemId = raw.itemId,
                track = track,
                addedById = raw.addedById,
                addedByName = raw.addedByName,
                addedAt = raw.addedAt,
            )
        }
    }

    private fun updateMembers(obj: JsonObject) {
        val allow = obj["memberControl"]?.jsonPrimitive?.content?.toBoolean() ?: true
        val allowAdd = obj["addControl"]?.jsonPrimitive?.content?.toBoolean() ?: true
        val allowPlayNow = obj["playNowControl"]?.jsonPrimitive?.content?.toBoolean() ?: false
        val hostId = obj["hostId"]?.jsonPrimitive?.content.orEmpty()
        val members = runCatching {
            json.parseToJsonElement(obj["members"].toString()).let { element ->
                (element as? JsonArray).orEmpty().mapNotNull { item ->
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
        members.firstOrNull { it.id == uid }?.let { isHost = it.isHost }
        _state.update {
            it.copy(
                members = members,
                hostId = hostId,
                allowGuestControl = allow,
                allowGuestAddToQueue = allowAdd,
                allowGuestPlayNow = allowPlayNow,
                isHost = isHost,
            )
        }
    }

    private fun applyRoomSnapshot(pb: CloudPlaybackState) {
        lastPlayback = pb
        val currentTrack = remoteQueue.firstOrNull { it.itemId == pb.currentItemId }?.track
        val snapshot = PartySnapshot(
            track = currentTrack,
            currentItemId = pb.currentItemId,
            playSeq = pb.playSeq,
            positionMs = pb.pos,
            playing = pb.playing,
            queue = remoteQueue,
            repeat = pb.repeatMode(),
            shuffle = pb.shuffle,
            atEpochMs = pb.at,
        )
        _state.update { it.copy(snapshot = snapshot) }
        playback?.applyRemoteSnapshot(snapshot)
    }

    // ---------------------------------------------------------------- 发消息（原子房间指令）

    private fun sendRoomCmd(op: String, build: JsonObjectBuilder.() -> Unit = {}) {
        val socket = socket ?: return
        scope.launch {
            runCatching {
                val payload = buildJsonObject {
                    put("type", "room_cmd")
                    put("op", op)
                    build()
                }
                socket.send(Frame.Text(payload.toString()))
            }.onFailure { Log.e("server party 指令发送失败 op=$op", it) }
        }
    }

    override fun roomAddToTail(track: Track) {
        TrackMetaCache.remember(track)
        sendRoomCmd("ADD_TAIL") {
            put("source", track.source.name)
            put("id", track.id)
            if (track.mediaId.isNotBlank()) put("mediaId", track.mediaId)
        }
    }

    override fun roomPlayNow(track: Track) {
        TrackMetaCache.remember(track)
        sendRoomCmd("PLAY_NOW") {
            put("source", track.source.name)
            put("id", track.id)
            if (track.mediaId.isNotBlank()) put("mediaId", track.mediaId)
        }
    }

    override fun roomPlayItem(itemId: String) {
        if (itemId.isBlank()) return
        sendRoomCmd("PLAY_ITEM") {
            put("itemId", itemId)
        }
    }

    override fun roomReplaceQueue(tracks: List<Track>, startIndex: Int, shuffle: Boolean?) {
        if (tracks.isEmpty()) return
        TrackMetaCache.rememberAll(tracks)
        sendRoomCmd("REPLACE_QUEUE") {
            put("startIndex", startIndex.coerceIn(0, tracks.lastIndex))
            shuffle?.let { put("shuffle", it) }
            put("tracks", buildJsonArray {
                tracks.forEach { t ->
                    add(
                        buildJsonObject {
                            put("source", t.source.name)
                            put("id", t.id)
                            if (t.mediaId.isNotBlank()) put("mediaId", t.mediaId)
                        },
                    )
                }
            })
        }
    }

    override fun roomRemoveItem(itemId: String) {
        if (itemId.isBlank()) return
        sendRoomCmd("REMOVE_ITEM") {
            put("itemId", itemId)
        }
    }

    override fun roomClearQueue(upcomingOnly: Boolean) {
        sendRoomCmd("CLEAR_QUEUE") {
            put("upcomingOnly", upcomingOnly)
        }
    }

    override fun roomToggle(playing: Boolean, positionMs: Long) {
        sendRoomCmd("TOGGLE") {
            put("playing", playing)
            put("pos", positionMs.coerceAtLeast(0L))
        }
    }

    override fun roomSeek(positionMs: Long) {
        sendRoomCmd("SEEK") {
            put("pos", positionMs.coerceAtLeast(0L))
        }
    }

    override fun roomNext(fromItemId: String, auto: Boolean) {
        sendRoomCmd("NEXT") {
            if (fromItemId.isNotBlank()) put("fromItemId", fromItemId)
            put("auto", auto)
        }
    }

    override fun roomPrevious() {
        sendRoomCmd("PREV")
    }

    override fun roomSetMode(repeat: RepeatMode?, shuffle: Boolean?) {
        sendRoomCmd("SET_MODE") {
            repeat?.let { put("repeat", it.name) }
            shuffle?.let { put("shuffle", it) }
        }
    }

    override fun roomHeartbeat(currentItemId: String, playing: Boolean, positionMs: Long) {
        if (!isHost || currentItemId.isBlank()) return
        sendRoomCmd("HEARTBEAT") {
            put("currentItemId", currentItemId)
            put("playing", playing)
            put("pos", positionMs.coerceAtLeast(0L))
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

    override fun setAllowGuestPlayNow(allow: Boolean) {
        val socket = socket ?: return
        if (!isHost) return
        _state.update { it.copy(allowGuestPlayNow = allow) }
        scope.launch {
            runCatching {
                socket.send(Frame.Text(buildJsonObject { put("type", "allowPlayNow"); put("value", allow) }.toString()))
            }
        }
    }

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
        val DEFAULT_SERVER = PartyDefaults.SERVER_URL
    }
}
