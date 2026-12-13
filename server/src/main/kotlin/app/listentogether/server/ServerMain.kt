package app.listentogether.server

import io.ktor.http.ContentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.channels.consumeEach
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * 一起听 · 自建房间服务端。
 *
 * 设计取舍（和 Firebase 方案保持同一套「省带宽」原则）：
 *  - **只转发身份**：房间状态里只有歌曲身份（source/id/mediaId）、播放位置和 `at` 时间戳；
 *    歌名、封面、歌词一律由客户端自己查缓存 / 回源，服务器不理解歌曲内容。
 *  - **只转发、不落库**：房间在内存里，进程重启即清空；不做账号、不做历史。
 *  - **状态按需广播**：房主发一次 state，服务器原样转给其他成员；新成员进来补发最后一份。
 *  - `state` / `req` / `queue` 对服务器都是不透明 JSON，协议升级不需要改服务端。
 *
 * 协议见 docs/SERVER.md。
 */
private val log = LoggerFactory.getLogger("LMTF-Server")
private val rooms = ConcurrentHashMap<String, Room>()

fun main(args: Array<String>) {
    val port = args.getOrNull(0)?.toIntOrNull()
        ?: System.getenv("LMTF_PORT")?.toIntOrNull()
        ?: 8090
    val host = System.getenv("LMTF_HOST") ?: "0.0.0.0"
    log.info("一起听房间服务启动：ws://{}:{}/ws  （GET /health 自检）", host, port)
    embeddedServer(Netty, port = port, host = host) {
        installServer()
    }.start(wait = true)
}

private fun Application.installServer() {
    install(ContentNegotiation) { json() }
    install(WebSockets) {
        maxFrameSize = 1L shl 20
        masking = false
    }
    routing {
        get("/health") {
            call.respondText(
                """{"ok":true,"rooms":${rooms.size}}""",
                ContentType.Application.Json,
            )
        }
        get("/room/{code}") {
            val code = call.parameters["code"].orEmpty()
            val room = rooms[code]
            call.respondText(
                if (room == null) """{"exists":false}"""
                else """{"exists":true,"members":${room.members.size},"host":"${room.hostName}"}""",
                ContentType.Application.Json,
            )
        }
        webSocket("/ws") { handleSession() }
    }
}

private class Member(
    val id: String,
    val name: String,
    val session: io.ktor.server.websocket.DefaultWebSocketServerSession,
    var isHost: Boolean,
)

private class Room(val code: String) {
    var hostId: String = ""
    var hostName: String = ""
    var memberControl: Boolean = true
    var stateJson: String? = null
    var queueRev: Int = 0
    var queue: String = ""
    val members = LinkedHashMap<String, Member>()
}

private suspend fun io.ktor.server.websocket.DefaultWebSocketServerSession.handleSession() {
    val code = call.request.queryParameters["room"].orEmpty().trim()
    val uid = call.request.queryParameters["uid"].orEmpty().trim()
    val name = call.request.queryParameters["name"].orEmpty().trim().ifBlank { "听友" }
    val role = call.request.queryParameters["role"].orEmpty().ifBlank { "guest" }
    if (code.isBlank() || uid.isBlank()) {
        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "room/uid 不能为空"))
        return
    }

    val room = rooms.computeIfAbsent(code) { Room(code) }
    var isHost = false
    synchronized(room) {
        when (role) {
            "host" -> {
                if (room.hostId.isNotBlank() && room.hostId != uid && room.members.containsKey(room.hostId)) {
                    isHost = false
                } else {
                    room.hostId = uid
                    room.hostName = name
                    isHost = true
                }
            }
            else -> Unit
        }
        room.members[uid] = Member(uid, name, this, isHost)
    }
    if (role == "host" && !isHost) {
        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "房间已有人在主持"))
        return
    }
    log.info("join room={} uid={} name={} host={} members={}", code, uid, name, isHost, room.members.size)
    send(welcomeMessage(room, uid, isHost))
    broadcastMembers(room)

    try {
        incoming.consumeEach { frame ->
            if (frame !is Frame.Text) return@consumeEach
            val text = frame.readText()
            val obj = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return@consumeEach
            when (obj["type"]?.jsonPrimitive?.content) {
                "state" -> {
                    if (!room.members[uid]?.isHost.orFalse()) return@consumeEach
                    room.stateJson = text
                    broadcast(room, text, except = uid)
                }
                "queue" -> {
                    if (!room.members[uid]?.isHost.orFalse()) return@consumeEach
                    room.queueRev = obj["rev"]?.jsonPrimitive?.content?.toIntOrNull() ?: (room.queueRev + 1)
                    room.queue = obj["tracks"]?.jsonPrimitive?.content.orEmpty()
                    broadcast(room, text, except = uid)
                }
                "req" -> {
                    val member = room.members[uid] ?: return@consumeEach
                    if (member.isHost) return@consumeEach
                    if (!room.memberControl) return@consumeEach
                    broadcast(room, text, except = uid)
                }
                "chat" -> {
                    val message = buildJsonObject {
                        put("type", "chat")
                        put("id", "${uid.take(6)}-${System.nanoTime()}")
                        put("from", name)
                        put("text", obj["text"]?.jsonPrimitive?.content.orEmpty().take(500))
                        put("at", System.currentTimeMillis())
                    }.toString()
                    broadcast(room, message, except = null)
                }
                "allow" -> {
                    if (!room.members[uid]?.isHost.orFalse()) return@consumeEach
                    room.memberControl = obj["value"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true
                    broadcastMembers(room)
                }
                "ping" -> send("""{"type":"pong","t":${obj["t"]?.jsonPrimitive?.content ?: "0"}}""")
            }
        }
    } catch (e: Exception) {
        log.debug("session end room={} uid={} -> {}", code, uid, e.message)
    } finally {
        synchronized(room) { room.members.remove(uid) }
        val hostGone = room.hostId == uid
        if (hostGone) {
            broadcast(room, """{"type":"closed","reason":"房主已经离开房间"}""", except = null)
            rooms.remove(code)
        } else {
            broadcastMembers(room)
        }
        log.info("leave room={} uid={} hostGone={} members={}", code, uid, hostGone, room.members.size)
    }
}

private fun welcomeMessage(room: Room, uid: String, isHost: Boolean): String = buildJsonObject {
    put("type", "welcome")
    put("room", room.code)
    put("uid", uid)
    put("host", isHost)
    put("memberControl", room.memberControl)
    put("members", memberArray(room))
    room.stateJson?.let { raw -> Json.parseToJsonElement(raw).jsonObject["state"]?.let { el -> put("state", el) } }
    put("queueRev", room.queueRev)
    if (room.queue.isNotEmpty()) put("queue", room.queue)
}.toString()

private fun memberArray(room: Room) = buildJsonArray {
    room.members.values.forEach { member ->
        add(
            buildJsonObject {
                put("id", member.id)
                put("name", member.name)
                put("host", member.isHost)
            },
        )
    }
}

private suspend fun broadcastMembers(room: Room) {
    val payload = buildJsonObject {
        put("type", "members")
        put("memberControl", room.memberControl)
        put("hostId", room.hostId)
        put("members", memberArray(room))
    }.toString()
    broadcast(room, payload, except = null)
}

private suspend fun broadcast(room: Room, text: String, except: String?) {
    val targets = synchronized(room) { room.members.values.toList() }
    for (member in targets) {
        if (member.id == except) continue
        runCatching { member.session.send(text) }
    }
}

private fun Boolean?.orFalse(): Boolean = this == true

@Suppress("unused")
private fun Member.toJson(): JsonObject = buildJsonObject {
    put("id", id)
    put("name", JsonPrimitive(name))
    put("host", JsonPrimitive(isHost))
}
