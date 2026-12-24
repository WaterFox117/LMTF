package app.listentogether.server

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * 一起听 · 自建房间服务端。
 *
 * 设计取舍（和 Firebase 方案保持同一套「省带宽」原则）：
 *  - **只转发身份**：房间状态里只有歌曲身份（source/id/mediaId）、播放位置和 `at` 时间戳；
 *    歌名、封面、歌词一律由客户端自己查缓存 / 回源，服务器不理解歌曲内容。
 *  - **只转发、不落库**：普通房间在内存里，进程重启即清空；不做账号、不做历史。
 *    Web 控制台创建的常驻房间会写到 `rooms.json`，随服务端保留。
 *  - **状态按需广播**：房主发一次 state，服务器原样转给其他成员；新成员进来补发最后一份。
 *  - `state` / `req` / `queue` 对服务器都是不透明 JSON，协议升级不需要改服务端。
 *
 * Web 控制台：`http://<host>:<port>/`，可以查看、创建、删除常驻房间。
 * 协议见 docs/SERVER.md。
 */
private val log = LoggerFactory.getLogger("LMTF-Server")
private val rooms = ConcurrentHashMap<String, Room>()
private val roomsFile = File("rooms.json")

fun main(args: Array<String>) {
    val config = loadServerConfig()
    val port = args.getOrNull(0)?.toIntOrNull()
        ?: System.getenv("LMTF_PORT")?.toIntOrNull()
        ?: config["port"]?.toIntOrNull()
        ?: 8090
    val host = System.getenv("LMTF_HOST")?.takeIf { it.isNotBlank() }
        ?: config["host"]?.takeIf { it.isNotBlank() }
        ?: "0.0.0.0"
    loadPersistentRooms()
    log.info("Java {}（{}）", System.getProperty("java.version"), System.getProperty("java.home"))
    log.info("一起听房间服务启动：ws://{}:{}/ws  控制台 http://{}:{}/  （GET /health 自检）", host, port, host, port)
    embeddedServer(Netty, port = port, host = host) {
        installServer()
    }.start(wait = true)
}

/**
 * 读取 `server.conf`（`key=value`，`#` 开头是注释）。
 *
 * 查找顺序：`-Dlmtf.config=<路径>` > jar 同目录 > 当前工作目录。
 * 这样双击 `start.bat` / `start.sh` 和直接 `java -jar lmtf-server.jar`
 * 都能读到发布包里的同一份配置；Docker 镜像里没有这个文件，继续用环境变量。
 *
 * 端口 / 监听地址的优先级：命令行参数 > 环境变量 > 配置文件 > 默认值。
 * `java=` 和 `jvm_args=` 只由启动脚本使用，JVM 已经起来后改不了。
 */
private fun loadServerConfig(): Map<String, String> {
    val candidates = buildList {
        System.getProperty("lmtf.config")?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
        codeSourceDir()?.let { add(File(it, "server.conf")) }
        add(File("server.conf"))
    }
    val file = candidates.firstOrNull { it.isFile } ?: return emptyMap()
    return runCatching {
        log.info("读取配置文件：{}", file.absolutePath)
        file.readLines(Charsets.UTF_8).mapNotNull { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@mapNotNull null
            val eq = line.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val key = line.substring(0, eq).trim().lowercase()
            var value = line.substring(eq + 1).trim()
            if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) {
                value = value.substring(1, value.length - 1)
            }
            key to value
        }.toMap()
    }.onFailure {
        log.warn("配置文件读取失败：{}", it.message)
    }.getOrDefault(emptyMap())
}

/** 当前 class / jar 所在目录；拿不到就返回 null。 */
private fun codeSourceDir(): File? = runCatching {
    val location = object {}.javaClass.protectionDomain?.codeSource?.location ?: return@runCatching null
    Paths.get(location.toURI()).toFile().parentFile
}.getOrNull()

// ---------------------------------------------------------------- 常驻房间持久化 / Web 控制台

/** 从 `rooms.json` 恢复 Web 控制台创建的常驻房间；房间里的成员、当前播放不跨重启保留。 */
private fun loadPersistentRooms() {
    if (!roomsFile.isFile) return
    runCatching {
        val root = Json.parseToJsonElement(roomsFile.readText(Charsets.UTF_8)).jsonObject
        root["rooms"]?.jsonArray?.forEach { element ->
            val obj = element.jsonObject
            val code = obj["code"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (!code.matches(Regex("\\d{4,8}"))) return@forEach
            val room = Room(
                code = code,
                persistent = true,
                name = obj["name"]?.jsonPrimitive?.content?.trim().orEmpty().ifBlank { "常驻房间" },
                createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
            )
            rooms[code] = room
        }
        log.info("已加载常驻房间 {} 个", rooms.size)
    }.onFailure { log.warn("rooms.json 读取失败：{}", it.message) }
}

@Synchronized
private fun savePersistentRooms() {
    runCatching {
        val list = rooms.values.filter { it.persistent }.sortedBy { it.createdAt }
        val root = buildJsonObject {
            put("rooms", buildJsonArray {
                list.forEach { room ->
                    add(buildJsonObject {
                        put("code", room.code)
                        put("name", room.name)
                        put("createdAt", room.createdAt)
                    })
                }
            })
        }
        val tmp = File(roomsFile.absoluteFile.parentFile, "${roomsFile.name}.tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        Files.move(tmp.toPath(), roomsFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }.onFailure { log.warn("rooms.json 写入失败：{}", it.message) }
}

private fun roomSummary(room: Room): JsonObject {
    val statePlaying = room.stateJson?.let { raw ->
        runCatching {
            Json.parseToJsonElement(raw).jsonObject["state"]?.jsonObject?.get("playing")?.jsonPrimitive?.content?.toBooleanStrictOrNull()
        }.getOrNull()
    } ?: false
    val (hostOnline, members) = synchronized(room) {
        val online = room.hostId.isNotBlank() && room.members.containsKey(room.hostId)
        online to room.members.values.map { it.name to it.isHost }
    }
    return buildJsonObject {
        put("code", room.code)
        put("name", room.name)
        put("persistent", room.persistent)
        put("createdAt", room.createdAt)
        put("host", room.hostName)
        put("hostOnline", hostOnline)
        put("memberCount", members.size)
        put("members", buildJsonArray {
            members.forEach { (name, isHost) ->
                add(buildJsonObject {
                    put("name", name)
                    put("host", isHost)
                })
            }
        })
        put("queueCount", room.queue.lineSequence().count { it.isNotBlank() })
        put("playing", statePlaying)
    }
}

private val webHtml: String by lazy {
    runCatching {
        object {}.javaClass.getResourceAsStream("/web/index.html")?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
    }.getOrNull() ?: "<h1>一起听房间服务端</h1><p>Web 控制台资源缺失。</p>"
}

private fun Application.installServer() {
    install(ContentNegotiation) { json() }
    install(WebSockets) {
        maxFrameSize = 1L shl 20
        masking = false
    }
    routing {
        get("/") {
            call.respondText(webHtml, ContentType.Text.Html)
        }
        get("/favicon.ico") {
            call.respondText("", ContentType.Text.Plain)
        }
        get("/health") {
            call.respondText(
                """{"ok":true,"rooms":${rooms.size}}""",
                ContentType.Application.Json,
            )
        }
        get("/api/rooms") {
            val payload = buildJsonObject {
                put("rooms", buildJsonArray {
                    rooms.values.sortedByDescending { it.createdAt }.forEach { add(roomSummary(it)) }
                })
            }
            call.respondText(payload.toString(), ContentType.Application.Json)
        }
        post("/api/rooms") {
            val body = runCatching {
                Json.parseToJsonElement(call.receiveText()).jsonObject
            }.getOrNull()
            val code = body?.get("code")?.jsonPrimitive?.content?.trim().orEmpty()
            val name = body?.get("name")?.jsonPrimitive?.content?.trim().orEmpty().take(40)
            if (!code.matches(Regex("\\d{4,8}"))) {
                call.respondText(
                    """{"ok":false,"error":"房间口令需要 4-8 位数字"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.BadRequest,
                )
                return@post
            }
            if (rooms.containsKey(code)) {
                call.respondText(
                    """{"ok":false,"error":"房间口令已存在"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.Conflict,
                )
                return@post
            }
            val room = Room(
                code = code,
                persistent = true,
                name = name.ifBlank { "常驻房间" },
                createdAt = System.currentTimeMillis(),
            )
            rooms[code] = room
            savePersistentRooms()
            log.info("web create persistent room={} name={}", code, room.name)
            call.respondText(roomSummary(room).toString(), ContentType.Application.Json, HttpStatusCode.Created)
        }
        delete("/api/rooms/{code}") {
            val code = call.parameters["code"].orEmpty()
            val room = rooms.remove(code)
            if (room == null) {
                call.respondText(
                    """{"ok":false,"error":"房间不存在"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.NotFound,
                )
                return@delete
            }
            runCatching { broadcast(room, """{"type":"closed","reason":"房间已被服务端删除"}""", except = null) }
            val targets = synchronized(room) { room.members.values.toList() }
            for (member in targets) {
                runCatching { member.session.close(CloseReason(CloseReason.Codes.NORMAL, "房间已被服务端删除")) }
            }
            savePersistentRooms()
            log.info("web delete room={}", code)
            call.respondText("""{"ok":true}""", ContentType.Application.Json)
        }
        get("/room/{code}") {
            val code = call.parameters["code"].orEmpty()
            val room = rooms[code]
            val payload = if (room == null) {
                buildJsonObject { put("exists", false) }
            } else {
                buildJsonObject {
                    put("exists", true)
                    put("persistent", room.persistent)
                    put("name", room.name)
                    put("members", synchronized(room) { room.members.size })
                    put("host", room.hostName)
                }
            }
            call.respondText(payload.toString(), ContentType.Application.Json)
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

private class Room(
    val code: String,
    val persistent: Boolean = false,
    val name: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    var hostId: String = ""
    var hostName: String = ""
    var memberControl: Boolean = true
    var addControl: Boolean = true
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
            else -> {
                // 常驻房间由服务端创建；第一个进来的成员自动成为房主，开始主持播放。
                if (room.persistent && room.hostId.isBlank()) {
                    room.hostId = uid
                    room.hostName = name
                    isHost = true
                }
            }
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
                    val op = obj["req"]?.jsonObject?.get("op")?.jsonPrimitive?.content
                    val allowed = if (op == "ADD_TRACK") room.addControl else room.memberControl
                    if (!allowed) return@consumeEach
                    // 请求只转给房主；其他成员不需要看到 / 处理别人的控制请求。
                    val host = synchronized(room) { room.members[room.hostId] }
                    if (host != null) runCatching { host.session.send(text) }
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
                "allowAdd" -> {
                    if (!room.members[uid]?.isHost.orFalse()) return@consumeEach
                    room.addControl = obj["value"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true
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
            if (room.persistent) {
                if (rooms[code] === room) {
                    room.hostId = ""
                    room.hostName = ""
                    room.stateJson = null
                    room.queue = ""
                    room.queueRev = 0
                    broadcast(room, """{"type":"closed","reason":"房主已离开，房间仍保留"}""", except = null)
                    val targets = synchronized(room) { room.members.values.toList() }
                    for (member in targets) {
                        runCatching { member.session.close(CloseReason(CloseReason.Codes.NORMAL, "房主已离开")) }
                    }
                }
            } else {
                broadcast(room, """{"type":"closed","reason":"房主已经离开房间"}""", except = null)
                if (rooms[code] === room) rooms.remove(code)
            }
        } else if (rooms[code] === room) {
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
    put("addControl", room.addControl)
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
        put("addControl", room.addControl)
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
