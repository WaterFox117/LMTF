package app.listentogether.party

import app.listentogether.core.party.PartyChatMessage
import app.listentogether.core.party.PartyCommand
import app.listentogether.core.party.PartyCommandKind
import app.listentogether.core.party.PartyMember
import app.listentogether.core.party.PartyPlayback
import app.listentogether.core.party.PartyService
import app.listentogether.core.party.PartySnapshot
import app.listentogether.core.party.PartyUiState
import app.listentogether.core.Track
import app.listentogether.core.platform.Platform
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * 桌面端“一起听”：房主开一个 TCP 端口，成员输入地址 + 房间口令加入。
 * 同步的是“歌曲元数据 + 播放位置”，每个成员用自己的账号取流，所以不共享 Cookie / 音频。
 */
class DesktopPartyService : PartyService {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(PartyUiState())
    override val state: StateFlow<PartyUiState> = _state.asStateFlow()

    private var playback: PartyPlayback? = null

    private var server: ServerSocket? = null
    private var acceptJob: Job? = null
    private var tickerJob: Job? = null
    private var guestSocket: Socket? = null
    private var guestReaderJob: Job? = null
    private var pingJob: Job? = null

    private val clients = ConcurrentHashMap<String, ClientConn>()
    private var hostCode = ""
    private var hostName = ""
    private var allowGuest = true
    private var lastSnapshot: PartySnapshot? = null
    private val chats = ArrayDeque<PartyChatMessage>()
    private var clockOffset = 0L

    override fun attach(playback: PartyPlayback) {
        this.playback = playback
    }

    // ------------------------------------------------------------ 房主

    override suspend fun host(port: Int, nickname: String, code: String): Result<String> =
        withContext(Dispatchers.IO) {
            if (_state.value.inRoom) leave()
            try {
                val socket = ServerSocket()
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(port))
                server = socket
                hostCode = code.ifBlank { "0000" }
                hostName = nickname.ifBlank { "房主" }
                allowGuest = true
                lastSnapshot = null
                chats.clear()
                val local = Platform.localIpAddress() ?: "127.0.0.1"
                val address = "$local:${socket.localPort}"
                _state.value = PartyUiState(
                    inRoom = true,
                    isHost = true,
                    roomCode = hostCode,
                    address = address,
                    myName = hostName,
                    members = listOf(PartyMember("host", hostName, isHost = true)),
                    allowGuestControl = true,
                    status = "等待好友加入…",
                )
                acceptJob = scope.launch { acceptLoop(socket) }
                startTicker()
                Result.success(address)
            } catch (e: Exception) {
                closeHost()
                Result.failure(Exception("无法在端口 $port 创建房间：${e.message ?: "端口被占用"}"))
            }
        }

    private suspend fun acceptLoop(socket: ServerSocket) {
        while (scope.isActive && !socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: Exception) {
                break
            }
            scope.launch { handleClient(client) }
        }
    }

    private fun handleClient(socket: Socket) {
        var conn: ClientConn? = null
        try {
            socket.tcpNoDelay = true
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
            val firstLine = reader.readLine() ?: return
            val hello = runCatching { json.decodeFromString<WireMessage>(firstLine) }.getOrNull() ?: return
            if (hello.t != "hello" || hello.code != hostCode) {
                send(writer, WireMessage(t = "error", error = "房间口令不正确"))
                return
            }
            val id = UUID.randomUUID().toString().take(8)
            val name = hello.name.take(24).ifBlank { "听友" }
            val newConn = ClientConn(id, name, socket, writer)
            conn = newConn
            clients[id] = newConn
            send(
                writer,
                WireMessage(
                    t = "welcome",
                    room = hostCode,
                    allow = allowGuest,
                    members = memberWire(),
                    snapshot = currentWireSnapshot(),
                    chats = chats.toList().map { it.toWire() },
                ),
            )
            broadcastMembers()
            addSystemChat("$name 加入了房间")
            _state.update { it.copy(status = "房间内有 ${clients.size + 1} 人") }

            while (true) {
                val line = reader.readLine() ?: break
                val msg = runCatching { json.decodeFromString<WireMessage>(line) }.getOrNull() ?: continue
                when (msg.t) {
                    "ping" -> send(writer, WireMessage(t = "pong", t0 = msg.t0, t1 = System.currentTimeMillis()))
                    "chat" -> {
                        val text = msg.chat?.text?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            val chat = PartyChatMessage(
                                id = UUID.randomUUID().toString(),
                                from = name,
                                text = text.take(200),
                                timeMs = System.currentTimeMillis(),
                            )
                            addChat(chat)
                        }
                    }
                    "command" -> {
                        val command = msg.command ?: continue
                        if (!allowGuest) {
                            send(writer, WireMessage(t = "notice", error = "房主还没有开放播放控制"))
                        } else {
                            playback?.handleRemoteCommand(command.toCommand())
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            conn?.let {
                clients.remove(it.id)
                runCatching { it.socket.close() }
                broadcastMembers()
                addSystemChat("${it.name} 离开了房间")
                _state.update { s -> s.copy(status = if (clients.isEmpty()) "等待好友加入…" else "房间内有 ${clients.size + 1} 人") }
            }
        }
    }

    override fun publish(snapshot: PartySnapshot) {
        if (!_state.value.inRoom || !_state.value.isHost) return
        lastSnapshot = snapshot
        _state.update { it.copy(snapshot = snapshot) }
        broadcast(WireMessage(t = "state", snapshot = snapshot.toWire()))
    }

    override fun setAllowGuestControl(allow: Boolean) {
        if (!_state.value.inRoom || !_state.value.isHost) return
        allowGuest = allow
        _state.update { it.copy(allowGuestControl = allow) }
        broadcast(WireMessage(t = "allow", allow = allow))
    }

    override fun sendChat(text: String) {
        val content = text.trim()
        if (content.isEmpty()) return
        val s = _state.value
        if (!s.inRoom) return
        if (s.isHost) {
            val chat = PartyChatMessage(
                id = UUID.randomUUID().toString(),
                from = s.myName,
                text = content.take(200),
                timeMs = System.currentTimeMillis(),
            )
            addChat(chat)
        } else {
            sendToHost(WireMessage(t = "chat", chat = WireChat(from = s.myName, text = content.take(200), at = System.currentTimeMillis())))
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive && _state.value.inRoom && _state.value.isHost) {
                delay(4000)
                val snap = lastSnapshot ?: continue
                val now = System.currentTimeMillis()
                val pos = if (snap.playing) snap.positionMs + (now - snap.atEpochMs).coerceAtLeast(0L) else snap.positionMs
                val refreshed = snap.copy(positionMs = pos, atEpochMs = now)
                _state.update { it.copy(snapshot = refreshed) }
                broadcast(WireMessage(t = "state", snapshot = refreshed.toWire()))
            }
        }
    }

    private fun broadcastMembers() {
        broadcast(WireMessage(t = "members", members = memberWire()))
        _state.update { it.copy(members = members()) }
    }

    private fun memberWire(): List<WireMember> = members().map { WireMember(it.id, it.name, it.isHost) }

    private fun members(): List<PartyMember> {
        if (!_state.value.inRoom) return emptyList()
        val list = ArrayList<PartyMember>()
        if (_state.value.isHost) {
            list += PartyMember("host", hostName.ifBlank { _state.value.myName }, isHost = true)
            clients.values.sortedBy { it.name }.forEach {
                list += PartyMember(it.id, it.name)
            }
        } else {
            list += _state.value.members
        }
        return list
    }

    private fun currentWireSnapshot(): WireSnapshot? {
        val snap = playback?.currentSnapshot() ?: lastSnapshot ?: return null
        val now = System.currentTimeMillis()
        val pos = if (snap.playing) snap.positionMs + (now - snap.atEpochMs).coerceAtLeast(0L) else snap.positionMs
        return snap.copy(positionMs = pos, atEpochMs = now).toWire()
    }

    private fun broadcast(message: WireMessage) {
        val data = json.encodeToString(message)
        clients.values.forEach { conn ->
            runCatching {
                synchronized(conn.writer) {
                    conn.writer.write(data)
                    conn.writer.newLine()
                    conn.writer.flush()
                }
            }
        }
    }

    private fun send(writer: BufferedWriter, message: WireMessage) {
        runCatching {
            synchronized(writer) {
                writer.write(json.encodeToString(message))
                writer.newLine()
                writer.flush()
            }
        }
    }

    private fun sendToHost(message: WireMessage) {
        val writer = guestWriter ?: return
        send(writer, message)
    }

    private fun addChat(chat: PartyChatMessage) {
        synchronized(chats) {
            chats.addLast(chat)
            while (chats.size > 150) chats.removeFirst()
        }
        _state.update { it.copy(chats = synchronized(chats) { chats.toList() }) }
        broadcast(WireMessage(t = "chat", chat = chat.toWire()))
    }

    private fun addSystemChat(text: String) {
        val chat = PartyChatMessage(
            id = UUID.randomUUID().toString(),
            from = "系统",
            text = text,
            timeMs = System.currentTimeMillis(),
            system = true,
        )
        synchronized(chats) {
            chats.addLast(chat)
            while (chats.size > 150) chats.removeFirst()
        }
        _state.update { it.copy(chats = synchronized(chats) { chats.toList() }) }
        broadcast(WireMessage(t = "chat", chat = chat.toWire()))
    }

    // ------------------------------------------------------------ 访客

    override suspend fun join(address: String, nickname: String, code: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (_state.value.inRoom) leave()
            try {
                val (host, port) = parseAddress(address)
                val socket = Socket()
                socket.connect(InetSocketAddress(host, port), 6000)
                socket.tcpNoDelay = true
                socket.soTimeout = 0
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
                val name = nickname.take(24).ifBlank { "听友" }
                send(writer, WireMessage(t = "hello", code = code, name = name))
                val firstLine = reader.readLine() ?: throw IllegalStateException("房主关闭了连接")
                val first = json.decodeFromString<WireMessage>(firstLine)
                if (first.t == "error") throw IllegalStateException(first.error.ifBlank { "无法加入房间" })
                if (first.t != "welcome") throw IllegalStateException("房主返回了未知的响应")

                guestSocket = socket
                guestWriter = writer
                clockOffset = 0L
                _state.value = PartyUiState(
                    inRoom = true,
                    isHost = false,
                    roomCode = code,
                    address = address,
                    myName = name,
                    members = first.members.map { it.toMember() },
                    chats = first.chats.map { it.toChat() },
                    allowGuestControl = first.allow,
                    status = "已连接",
                )
                first.snapshot?.let { wire ->
                    val snapshot = wire.toSnapshot()
                    _state.update { it.copy(snapshot = snapshot) }
                    playback?.applyRemoteSnapshot(normalize(snapshot))
                }
                guestReaderJob = scope.launch { guestReadLoop(reader) }
                startPing()
                Result.success(Unit)
            } catch (e: Exception) {
                runCatching { guestSocket?.close() }
                guestSocket = null
                guestWriter = null
                _state.value = PartyUiState(error = e.message ?: "加入房间失败")
                Result.failure(Exception(e.message ?: "加入房间失败"))
            }
        }

    private var guestWriter: BufferedWriter? = null

    private suspend fun guestReadLoop(reader: BufferedReader) {
        try {
            while (true) {
                val line = reader.readLine() ?: break
                val msg = runCatching { json.decodeFromString<WireMessage>(line) }.getOrNull() ?: continue
                when (msg.t) {
                    "state" -> msg.snapshot?.let { wire ->
                        val snapshot = normalize(wire.toSnapshot())
                        _state.update { it.copy(snapshot = snapshot) }
                        playback?.applyRemoteSnapshot(snapshot)
                    }
                    "members" -> _state.update { it.copy(members = msg.members.map { m -> m.toMember() }) }
                    "allow" -> _state.update { it.copy(allowGuestControl = msg.allow) }
                    "chat" -> msg.chat?.let { chat ->
                        _state.update { s ->
                            val list = (s.chats + chat.toChat()).takeLast(150)
                            s.copy(chats = list)
                        }
                    }
                    "notice" -> {
                        _state.update { it.copy(status = msg.error) }
                        if (msg.error.isNotBlank()) {
                            _state.update { s ->
                                val list = (s.chats + PartyChatMessage(
                                    UUID.randomUUID().toString(), "系统", msg.error, System.currentTimeMillis(), true,
                                )).takeLast(150)
                                s.copy(chats = list)
                            }
                        }
                    }
                    "pong" -> {
                        val now = System.currentTimeMillis()
                        val rtt = (now - msg.t0).coerceAtLeast(0L)
                        clockOffset = msg.t1 - (msg.t0 + rtt / 2)
                    }
                    "closed" -> throw IllegalStateException(msg.error.ifBlank { "房主已关闭房间" })
                }
            }
        } catch (_: Exception) {
        } finally {
            if (_state.value.inRoom && !_state.value.isHost) {
                _state.update {
                    it.copy(
                        inRoom = false,
                        members = emptyList(),
                        status = "",
                        error = "与房主的连接已断开",
                    )
                }
                playback?.applyRemoteSnapshot(PartySnapshot(track = null, positionMs = 0L, playing = false))
            }
        }
    }

    private fun startPing() {
        pingJob?.cancel()
        pingJob = scope.launch {
            while (isActive && _state.value.inRoom && !_state.value.isHost) {
                sendToHost(WireMessage(t = "ping", t0 = System.currentTimeMillis()))
                delay(5000)
            }
        }
    }

    private fun normalize(snapshot: PartySnapshot): PartySnapshot {
        if (!snapshot.playing) return snapshot
        val serverNow = System.currentTimeMillis() + clockOffset
        val pos = snapshot.positionMs + (serverNow - snapshot.atEpochMs).coerceAtLeast(0L)
        return snapshot.copy(positionMs = pos.coerceAtLeast(0L), atEpochMs = serverNow)
    }

    private fun parseAddress(raw: String): Pair<String, Int> {
        val text = raw.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        if (text.isBlank()) throw IllegalArgumentException("请输入房主地址，例如 192.168.1.8:25888")
        if (text.contains(':')) {
            val host = text.substringBeforeLast(':')
            val port = text.substringAfterLast(':').toIntOrNull()
                ?: throw IllegalArgumentException("端口格式不正确")
            if (host.isBlank() || port !in 1..65535) throw IllegalArgumentException("地址格式不正确")
            return host to port
        }
        return text to 25888
    }

    // ------------------------------------------------------------ 命令

    override fun requestPlayTrack(track: Track, queue: List<Track>) {
        sendCommand(PartyCommand(PartyCommandKind.PLAY_TRACK, track = track, queue = queue))
    }

    override fun requestToggle(playing: Boolean, positionMs: Long) {
        sendCommand(PartyCommand(PartyCommandKind.TOGGLE, playing = playing, positionMs = positionMs))
    }

    override fun requestSeek(positionMs: Long) {
        sendCommand(PartyCommand(PartyCommandKind.SEEK, positionMs = positionMs))
    }

    override fun requestNext() {
        sendCommand(PartyCommand(PartyCommandKind.NEXT))
    }

    override fun requestPrevious() {
        sendCommand(PartyCommand(PartyCommandKind.PREV))
    }

    private fun sendCommand(command: PartyCommand) {
        val s = _state.value
        if (!s.inRoom || s.isHost) return
        if (!s.allowGuestControl) {
            _state.update {
                it.copy(
                    chats = (it.chats + PartyChatMessage(
                        UUID.randomUUID().toString(), "系统", "房主还没有开放播放控制", System.currentTimeMillis(), true,
                    )).takeLast(150),
                )
            }
            return
        }
        sendToHost(WireMessage(t = "command", command = command.toWire()))
    }

    // ------------------------------------------------------------ 退出

    override fun leave() {
        val wasHost = _state.value.isHost
        if (wasHost) {
            broadcast(WireMessage(t = "closed", error = "房主已关闭房间"))
        }
        closeHost()
        closeGuest()
        lastSnapshot = null
        chats.clear()
        _state.value = PartyUiState()
    }

    private fun closeHost() {
        acceptJob?.cancel()
        acceptJob = null
        tickerJob?.cancel()
        tickerJob = null
        clients.values.forEach { runCatching { it.socket.close() } }
        clients.clear()
        runCatching { server?.close() }
        server = null
    }

    private fun closeGuest() {
        guestReaderJob?.cancel()
        guestReaderJob = null
        pingJob?.cancel()
        pingJob = null
        runCatching { guestSocket?.close() }
        guestSocket = null
        guestWriter = null
    }

    private class ClientConn(
        val id: String,
        val name: String,
        val socket: Socket,
        val writer: BufferedWriter,
    )
}

// ---------------------------------------------------------------- 传输结构

@Serializable
private data class WireMessage(
    val t: String,
    val room: String = "",
    val code: String = "",
    val name: String = "",
    val members: List<WireMember> = emptyList(),
    val snapshot: WireSnapshot? = null,
    val chats: List<WireChat> = emptyList(),
    val chat: WireChat? = null,
    val allow: Boolean = true,
    val t0: Long = 0,
    val t1: Long = 0,
    val error: String = "",
    val command: WireCommand? = null,
)

@Serializable
private data class WireMember(val id: String = "", val name: String = "", val host: Boolean = false)

@Serializable
private data class WireSnapshot(
    val track: Track? = null,
    val pos: Long = 0,
    val playing: Boolean = false,
    val queue: List<Track> = emptyList(),
    val at: Long = 0,
)

@Serializable
private data class WireChat(val from: String = "", val text: String = "", val at: Long = 0)

@Serializable
private data class WireCommand(
    val kind: String = "",
    val track: Track? = null,
    val queue: List<Track> = emptyList(),
    val pos: Long = 0,
    val playing: Boolean = false,
)

private fun WireMember.toMember(): PartyMember = PartyMember(id, name, host)

private fun PartyChatMessage.toWire(): WireChat = WireChat(from = from, text = text, at = timeMs)

private fun WireChat.toChat(): PartyChatMessage =
    PartyChatMessage(id = "$from-$at-${text.hashCode()}", from = from, text = text, timeMs = at)

private fun PartySnapshot.toWire(): WireSnapshot =
    WireSnapshot(track = track, pos = positionMs, playing = playing, queue = queue, at = atEpochMs)

private fun WireSnapshot.toSnapshot(): PartySnapshot =
    PartySnapshot(track = track, positionMs = pos, playing = playing, queue = queue, atEpochMs = at)

private fun PartyCommand.toWire(): WireCommand = WireCommand(
    kind = kind.name,
    track = track,
    queue = queue,
    pos = positionMs,
    playing = playing,
)

private fun WireCommand.toCommand(): PartyCommand = PartyCommand(
    kind = runCatching { PartyCommandKind.valueOf(kind) }.getOrDefault(PartyCommandKind.TOGGLE),
    track = track,
    queue = queue,
    positionMs = pos,
    playing = playing,
)
