package app.listentogether.server

import app.listentogether.server.plugin.PluginHttpRequest
import app.listentogether.server.plugin.RoomChatEvent
import app.listentogether.server.plugin.RoomChatMessage
import app.listentogether.server.plugin.RoomInfo
import app.listentogether.server.plugin.RoomMember
import app.listentogether.server.plugin.RoomPluginHost
import app.listentogether.server.plugin.RoomPluginMessage
import app.listentogether.server.plugin.ServerPluginLoader
import app.listentogether.server.plugin.ServerPluginManager
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.header
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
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
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.imageio.ImageIO
import kotlin.time.Duration.Companion.seconds

/**
 * 同聆屿 · Resonant Fennec 自建房间服务端。
 *
 * 设计取舍：
 *  - **只转发身份**：房间状态里只有歌曲身份（source/id/mediaId）、播放位置和 `at` 时间戳；
 *    歌名、封面、歌词一律由客户端自己查缓存 / 回源，服务器不理解歌曲内容。
 *  - **只转发、不落库**：普通房间在内存里，进程重启即清空；不做账号、不做历史。
 *    Web 控制台创建的常驻房间会写到 `rooms.json`，随服务端保留。
 *  - **状态按需广播**：房主发一次 state，服务器原样转给其他成员；新成员进来补发最后一份。
 *  - `state` / `req` / `queue` 对服务器都是不透明 JSON，协议升级不需要改服务端。
 *  - 启动时自带一个**公共房间**：不需要口令，所有客户端默认加入；第一个进入的人成为房主，
 *    房主离开时下一位成员自动接管。
 *
 * Web 控制台：`http://<host>:<port>/`，可以查看、创建、删除常驻房间。
 * 协议见 docs/SERVER.md。
 */
private val log = LoggerFactory.getLogger("ResonantFennec-Server")
private val rooms = ConcurrentHashMap<String, Room>()
private val roomsFile = File("rooms.json")

/** 服务端插件：启动时扫描 plugins/，目前只开放房间聊天扩展点。 */
private val serverPlugins = ServerPluginManager()
private const val CHAT_MAX_LENGTH = 500
private const val CHAT_HISTORY_LIMIT = 200
private const val CHAT_EXPORT_LIMIT = 2000
private const val CHAT_REPLY_LIMIT = 20
private val chatSequence = AtomicLong()
private val chatTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())
private val exportFileTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault())

/** 公共房间口令；必须与客户端 `PartyDefaults.PUBLIC_ROOM_CODE` 保持一致。 */
private const val PUBLIC_ROOM_CODE = "public"
private const val PUBLIC_ROOM_NAME = "公共房间"

/** 房间右侧公告：默认文字公告，图片需要服主自己上传，服务端不内置任何图片。 */
private val noticeFile = File("notice.json")
private val noticeImageDir = File("notice-images")

private data class NoticeConfig(val mode: String = "text", val text: String = "")

@Volatile
private var notice = NoticeConfig()

/** 扫码绑定 TOTP 的临时会话：验证码确认前不真正创建 / 修改房间。 */
private data class PendingTotp(
    val token: String,
    val mode: String,
    val code: String,
    val name: String,
    val secret: String,
    val createdAt: Long,
)

private val pendingTotp = ConcurrentHashMap<String, PendingTotp>()
private const val PENDING_TOTP_TTL_MS = 10 * 60 * 1000L

fun main(args: Array<String>) {
    val config = loadServerConfig()
    val port = args.getOrNull(0)?.toIntOrNull()
        ?: System.getenv("RF_PORT")?.toIntOrNull()
        ?: System.getenv("LMTF_PORT")?.toIntOrNull()
        ?: config["port"]?.toIntOrNull()
        ?: 8848
    val host = System.getenv("RF_HOST")?.takeIf { it.isNotBlank() }
        ?: System.getenv("LMTF_HOST")?.takeIf { it.isNotBlank() }
        ?: config["host"]?.takeIf { it.isNotBlank() }
        ?: "0.0.0.0"
    loadPersistentRooms()
    loadNotice()
    ensurePublicRoom()
    loadServerPlugins()
    log.info("Java {}（{}）", System.getProperty("java.version"), System.getProperty("java.home"))
    log.info("同聆屿房间服务启动：ws://{}:{}/ws  控制台 http://{}:{}/  （GET /health 自检）", host, port, host, port)
    embeddedServer(Netty, port = port, host = host) {
        installServer()
    }.start(wait = true)
}

/**
 * 读取 `server.conf`（`key=value`，`#` 开头是注释）。
 *
 * 查找顺序：`-Drf.config=<路径>` > `-Dlmtf.config=<路径>` > jar 同目录 > 当前工作目录。
 * 这样双击 `start.bat` / `start.sh` 和直接 `java -jar resonant-fennec-server.jar`
 * 都能读到发布包里的同一份配置；Docker 镜像里没有这个文件，继续用环境变量。
 *
 * 端口 / 监听地址的优先级：命令行参数 > 环境变量 > 配置文件 > 默认值。
 * `java=` 和 `jvm_args=` 只由启动脚本使用，JVM 已经起来后改不了。
 */
private fun loadServerConfig(): Map<String, String> {
    val candidates = buildList {
        System.getProperty("rf.config")?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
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

private fun serverVersion(): String = runCatching {
    ServerPluginLoader::class.java.`package`?.implementationVersion
}.getOrNull()?.takeIf { it.isNotBlank() } ?: "dev"

private fun loadServerPlugins() {
    val dir = ServerPluginLoader.pluginsDir()
    runCatching {
        val count = ServerPluginLoader.load(serverPlugins, dir, serverVersion())
        val chat = serverPlugins.roomChatPluginId?.let { "，房间聊天：$it" }.orEmpty()
        val exts = serverPlugins.roomExtensionIds.takeIf { it.isNotEmpty() }
            ?.joinToString(", ", prefix = "，房间扩展：").orEmpty()
        log.info("服务端插件目录：{}，已加载 {} 个{}{}", dir.absolutePath, count, chat, exts)
    }.onFailure { error ->
        log.warn("服务端插件扫描失败：{}", error.message)
    }
}

// ---------------------------------------------------------------- 常驻房间持久化 / Web 控制台

/**
 * 启动时创建公共房间。它不写入 `rooms.json`（每次启动都会重新创建），
 * 但沿用常驻房间的「第一个进入者成为房主」和房主离开后保留房间的规则。
 */
private fun ensurePublicRoom() {
    rooms[PUBLIC_ROOM_CODE] = Room(
        code = PUBLIC_ROOM_CODE,
        persistent = true,
        name = PUBLIC_ROOM_NAME,
        publicRoom = true,
    )
    log.info("公共房间已就绪：code={} name={}", PUBLIC_ROOM_CODE, PUBLIC_ROOM_NAME)
}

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
                totpSecret = obj["totpSecret"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotBlank() },
            )
            rooms[code] = room
        }
        log.info("已加载常驻房间 {} 个", rooms.size)
    }.onFailure { log.warn("rooms.json 读取失败：{}", it.message) }
}

@Synchronized
private fun savePersistentRooms() {
    runCatching {
        val list = rooms.values.filter { it.persistent && !it.publicRoom }.sortedBy { it.createdAt }
        val root = buildJsonObject {
            put("rooms", buildJsonArray {
                list.forEach { room ->
                    add(buildJsonObject {
                        put("code", room.code)
                        put("name", room.name)
                        put("createdAt", room.createdAt)
                        room.totpSecret?.let { put("totpSecret", it) }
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
        put("public", room.publicRoom)
        put("totp", room.requiresTotp)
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
        put("chatCount", roomChatMessagesForExport(room).size)
        put("playing", statePlaying)
    }
}

private fun totpProvisioningUri(roomCode: String, secret: String): String {
    val label = java.net.URLEncoder.encode("ResonantFennec:$roomCode", "UTF-8").replace("+", "%20")
    return "otpauth://totp/$label?secret=$secret&issuer=ResonantFennec&algorithm=SHA1&digits=6&period=30"
}

private fun totpQrDataUrl(text: String): String? = runCatching {
    val hints = mapOf(
        EncodeHintType.MARGIN to 1,
        EncodeHintType.CHARACTER_SET to "UTF-8",
    )
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 280, 280, hints)
    val image = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until matrix.height) {
        for (x in 0 until matrix.width) {
            image.setRGB(x, y, if (matrix.get(x, y)) 0xFF111111.toInt() else 0xFFFFFFFF.toInt())
        }
    }
    val out = ByteArrayOutputStream()
    ImageIO.write(image, "png", out)
    "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray())
}.getOrNull()

private fun cleanupPendingTotp() {
    val now = System.currentTimeMillis()
    pendingTotp.entries.forEach { entry ->
        if (now - entry.value.createdAt > PENDING_TOTP_TTL_MS) pendingTotp.remove(entry.key, entry.value)
    }
}

private fun beginTotpBinding(mode: String, code: String, name: String, secret: String): JsonObject {
    cleanupPendingTotp()
    val token = java.util.UUID.randomUUID().toString().replace("-", "")
    pendingTotp[token] = PendingTotp(
        token = token,
        mode = mode,
        code = code,
        name = name,
        secret = secret,
        createdAt = System.currentTimeMillis(),
    )
    val uri = totpProvisioningUri(code, secret)
    return buildJsonObject {
        put("ok", true)
        put("token", token)
        put("mode", mode)
        put("code", code)
        put("name", name)
        put("totpSecret", secret)
        put("otpauth", uri)
        totpQrDataUrl(uri)?.let { put("qr", it) }
    }
}

private val webHtml: String by lazy {
    runCatching {
        object {}.javaClass.getResourceAsStream("/web/index.html")?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
    }.getOrNull() ?: "<h1>同聆屿 · 房间服务端</h1><p>Web 控制台资源缺失。</p>"
}

// ---------------------------------------------------------------- 服务器公告（文字 / 服主上传的图片）

private val NOTICE_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif")
private const val NOTICE_MAX_IMAGE_BYTES = 8 * 1024 * 1024
private const val NOTICE_MAX_IMAGES = 24

private data class NoticeImage(
    val name: String,
    val hash: String,
    val file: File,
)

private fun loadNotice() {
    if (!noticeFile.isFile) return
    runCatching {
        val obj = Json.parseToJsonElement(noticeFile.readText(Charsets.UTF_8)).jsonObject
        val mode = obj["mode"]?.jsonPrimitive?.content?.takeIf { it == "images" } ?: "text"
        val text = obj["text"]?.jsonPrimitive?.content.orEmpty().take(4000)
        notice = NoticeConfig(mode = mode, text = text)
        log.info("已加载公告：mode={} textLen={}", notice.mode, notice.text.length)
    }.onFailure { log.warn("notice.json 读取失败：{}", it.message) }
}

@Synchronized
private fun saveNotice() {
    runCatching {
        val root = buildJsonObject {
            put("mode", notice.mode)
            put("text", notice.text)
        }
        val tmp = File(noticeFile.absoluteFile.parentFile, "${noticeFile.name}.tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        Files.move(tmp.toPath(), noticeFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }.onFailure { log.warn("notice.json 写入失败：{}", it.message) }
}

private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private fun noticeImageFile(name: String): File? {
    val safeName = name.trim()
    if (safeName.isBlank() || safeName != File(safeName).name) return null
    if (safeName.substringAfterLast('.', "").lowercase() !in NOTICE_IMAGE_EXTENSIONS) return null
    return File(noticeImageDir, safeName)
}

/** 只扫描服主上传到 `notice-images/` 的图片；没有就是空列表，不再内置任何默认图。 */
private fun currentNoticeImages(): List<NoticeImage> {
    if (!noticeImageDir.isDirectory) return emptyList()
    return runCatching {
        noticeImageDir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in NOTICE_IMAGE_EXTENSIONS }
            ?.sortedBy { it.name }
            ?.take(NOTICE_MAX_IMAGES)
            ?.mapNotNull { file ->
                val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@mapNotNull null
                if (bytes.isEmpty() || bytes.size > NOTICE_MAX_IMAGE_BYTES) return@mapNotNull null
                NoticeImage(name = file.name, hash = sha256Hex(bytes), file = file)
            }
    }.getOrNull().orEmpty()
}

private fun noticeImageUrl(image: NoticeImage): String =
    "/api/notice/image?name=" +
        java.net.URLEncoder.encode(image.name, "UTF-8").replace("+", "%20") +
        "&v=" + image.hash

private fun noticePayload(): JsonObject {
    val images = currentNoticeImages()
    return buildJsonObject {
        put("mode", notice.mode)
        put("text", notice.text)
        put("images", buildJsonArray {
            images.forEach { image ->
                add(buildJsonObject {
                    put("name", image.name)
                    put("hash", image.hash)
                    put("url", noticeImageUrl(image))
                })
            }
        })
    }
}

private fun noticeImageContentType(name: String): ContentType =
    when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> ContentType.Image.JPEG
        "gif" -> ContentType.Image.GIF
        "webp" -> ContentType.parse("image/webp")
        else -> ContentType.Image.PNG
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
        get("/api/notice") {
            call.respondText(noticePayload().toString(), ContentType.Application.Json)
        }
        post("/api/notice") {
            val body = runCatching {
                Json.parseToJsonElement(call.receiveText()).jsonObject
            }.getOrNull()
            val mode = body?.get("mode")?.jsonPrimitive?.content?.takeIf { it == "images" } ?: "text"
            val text = body?.get("text")?.jsonPrimitive?.content.orEmpty().take(4000)
            notice = NoticeConfig(mode = mode, text = text)
            saveNotice()
            log.info("公告已更新：mode={} textLen={}", notice.mode, notice.text.length)
            call.respondText(noticePayload().toString(), ContentType.Application.Json)
        }
        get("/api/notice/image") {
            val name = call.request.queryParameters["name"].orEmpty()
            val image = currentNoticeImages().firstOrNull { it.name == name }
            val bytes = image?.file?.let { file -> runCatching { file.readBytes() }.getOrNull() }
            if (image == null || bytes == null) {
                call.respondText(
                    """{"ok":false,"error":"图片不存在"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.NotFound,
                )
                return@get
            }
            call.respondBytes(bytes, noticeImageContentType(image.name))
        }
        post("/api/notice/images") {
            val body = runCatching {
                Json.parseToJsonElement(call.receiveText()).jsonObject
            }.getOrNull()
            val name = body?.get("name")?.jsonPrimitive?.content.orEmpty()
            val data = body?.get("data")?.jsonPrimitive?.content.orEmpty()
            val file = noticeImageFile(name)
            if (file == null) {
                call.respondText(
                    """{"ok":false,"error":"只支持 png / jpg / jpeg / webp / gif，文件名不能带路径"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.BadRequest,
                )
                return@post
            }
            val bytes = runCatching { Base64.getDecoder().decode(data.substringAfter(',', data)) }.getOrNull()
            if (bytes == null || bytes.isEmpty() || bytes.size > NOTICE_MAX_IMAGE_BYTES) {
                call.respondText(
                    """{"ok":false,"error":"图片为空或超过 8MB"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.BadRequest,
                )
                return@post
            }
            val written = runCatching {
                noticeImageDir.mkdirs()
                file.writeBytes(bytes)
            }.isSuccess
            if (!written) {
                call.respondText(
                    """{"ok":false,"error":"图片保存失败"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.InternalServerError,
                )
                return@post
            }
            log.info("公告图片已上传：{} ({} bytes)", file.name, bytes.size)
            call.respondText(noticePayload().toString(), ContentType.Application.Json)
        }
        delete("/api/notice/images/{name}") {
            val file = noticeImageFile(call.parameters["name"].orEmpty())
            if (file == null || !file.isFile || !file.delete()) {
                call.respondText(
                    """{"ok":false,"error":"图片不存在"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.NotFound,
                )
                return@delete
            }
            log.info("公告图片已删除：{}", file.name)
            call.respondText(noticePayload().toString(), ContentType.Application.Json)
        }
        get("/api/rooms") {
            val payload = buildJsonObject {
                put("rooms", buildJsonArray {
                    rooms.values.sortedByDescending { it.createdAt }.forEach { add(roomSummary(it)) }
                })
            }
            call.respondText(payload.toString(), ContentType.Application.Json)
        }
        post("/api/rooms/begin") {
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
            cleanupPendingTotp()
            val secret = generateTotpSecret()
            val payload = beginTotpBinding("create", code, name.ifBlank { "常驻房间" }, secret)
            log.info("web begin create room={} name={}", code, name)
            call.respondText(payload.toString(), ContentType.Application.Json)
        }
        post("/api/rooms/{code}/totp/begin") {
            val code = call.parameters["code"].orEmpty()
            val room = rooms[code]
            if (room == null || !room.persistent || room.publicRoom) {
                call.respondText(
                    """{"ok":false,"error":"常驻私人房间不存在"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.NotFound,
                )
                return@post
            }
            if (room.totpSecret != null) {
                call.respondText(
                    """{"ok":false,"error":"该房间已经绑定验证器"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.Conflict,
                )
                return@post
            }
            cleanupPendingTotp()
            val secret = generateTotpSecret()
            val payload = beginTotpBinding("bind", code, room.name, secret)
            log.info("web begin bind totp room={}", code)
            call.respondText(payload.toString(), ContentType.Application.Json)
        }
        post("/api/totp/confirm") {
            val body = runCatching {
                Json.parseToJsonElement(call.receiveText()).jsonObject
            }.getOrNull()
            val token = body?.get("token")?.jsonPrimitive?.content.orEmpty()
            val code = body?.get("code")?.jsonPrimitive?.content?.trim().orEmpty()
            cleanupPendingTotp()
            val pending = pendingTotp[token]
            if (pending == null) {
                call.respondText(
                    """{"ok":false,"error":"验证会话已过期，请重新生成二维码"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.NotFound,
                )
                return@post
            }
            if (!verifyTotp(pending.secret, code)) {
                call.respondText(
                    """{"ok":false,"error":"验证码不正确，请重新输入"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.BadRequest,
                )
                return@post
            }
            val payload = if (pending.mode == "create") {
                if (rooms.containsKey(pending.code)) {
                    pendingTotp.remove(token)
                    call.respondText(
                        """{"ok":false,"error":"房间口令已被占用"}""",
                        ContentType.Application.Json,
                        HttpStatusCode.Conflict,
                    )
                    return@post
                }
                val room = Room(
                    code = pending.code,
                    persistent = true,
                    name = pending.name,
                    createdAt = System.currentTimeMillis(),
                    totpSecret = pending.secret,
                )
                rooms[room.code] = room
                savePersistentRooms()
                log.info("web confirm create persistent room={} name={}", room.code, room.name)
                buildJsonObject {
                    roomSummary(room).forEach { (key, value) -> put(key, value) }
                    put("ok", true)
                    put("created", true)
                }
            } else {
                val room = rooms[pending.code]
                if (room == null || !room.persistent || room.publicRoom) {
                    pendingTotp.remove(token)
                    call.respondText(
                        """{"ok":false,"error":"房间已不存在"}""",
                        ContentType.Application.Json,
                        HttpStatusCode.NotFound,
                    )
                    return@post
                }
                room.totpSecret = pending.secret
                savePersistentRooms()
                log.info("web confirm bind totp room={}", room.code)
                buildJsonObject {
                    roomSummary(room).forEach { (key, value) -> put(key, value) }
                    put("ok", true)
                    put("created", false)
                }
            }
            pendingTotp.remove(token)
            call.respondText(payload.toString(), ContentType.Application.Json)
        }
        delete("/api/rooms/{code}") {
            val code = call.parameters["code"].orEmpty()
            if (rooms[code]?.publicRoom == true) {
                call.respondText(
                    """{"ok":false,"error":"公共房间不能删除"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.Forbidden,
                )
                return@delete
            }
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
            notifyChatRoomClosed(room)
            savePersistentRooms()
            log.info("web delete room={}", code)
            call.respondText("""{"ok":true}""", ContentType.Application.Json)
        }
        get("/api/rooms/{code}/chat/export") {
            val code = call.parameters["code"].orEmpty().trim()
            val room = rooms[code]
            if (room == null) {
                call.respondText(
                    """{"ok":false,"error":"房间不存在"}""",
                    ContentType.Application.Json,
                    HttpStatusCode.NotFound,
                )
                return@get
            }
            val messages = roomChatMessagesForExport(room)
            val txt = formatChatExportTxt(room, messages)
            val safeCode = room.code.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "room" }
            val stamp = exportFileTimeFormatter.format(Instant.now())
            val fileName = "resonant-fennec-chat-$safeCode-$stamp.txt"
            call.response.header(
                HttpHeaders.ContentDisposition,
                ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, fileName).toString(),
            )
            // 带 UTF-8 BOM，确保 Windows 记事本双击打开中文不会乱码。
            val bytes = ("\uFEFF" + txt).toByteArray(Charsets.UTF_8)
            call.respondBytes(bytes, ContentType.Text.Plain.withParameter("charset", "utf-8"))
        }
        // 通用插件 HTTP 路由：插件自行注册 /api/plugin/<pluginId>/...，无需改动服务端主程序。
        route("/api/plugin/{pluginId}/{path...}") {
            val dispatchPluginHttp: suspend io.ktor.server.routing.RoutingContext.() -> Unit = {
                val pluginId = call.parameters["pluginId"].orEmpty().trim()
                val subPath = "/" + call.parameters.getAll("path").orEmpty().joinToString("/")
                val query = call.request.queryParameters.names().associateWith { key ->
                    call.request.queryParameters[key].orEmpty()
                }
                val method = call.request.local.method.value
                val body = if (method == "POST" || method == "PUT" || method == "PATCH") {
                    runCatching { call.receiveText() }.getOrDefault("")
                } else {
                    ""
                }
                val response = serverPlugins.handleHttp(
                    pluginId = pluginId,
                    request = PluginHttpRequest(method = method, path = subPath, query = query, body = body),
                    hostFactory = ::pluginHostFor,
                )
                if (response == null) {
                    call.respondText(
                        """{"ok":false,"error":"插件路由不存在"}""",
                        ContentType.Application.Json,
                        HttpStatusCode.NotFound,
                    )
                } else {
                    response.headers.forEach { (k, v) -> call.response.header(k, v) }
                    val contentType = runCatching { ContentType.parse(response.contentType) }
                        .getOrDefault(ContentType.Application.OctetStream)
                    call.respondBytes(response.body, contentType, HttpStatusCode.fromValue(response.status))
                }
            }
            get { dispatchPluginHttp() }
            post { dispatchPluginHttp() }
            delete { dispatchPluginHttp() }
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
                    put("totp", room.requiresTotp)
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
    val publicRoom: Boolean = false,
    val name: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    var totpSecret: String? = null,
) {
    /** 常驻私人房间绑定了 TOTP 后，必须验证成功才能成为房主；公共房间不启用。 */
    val requiresTotp: Boolean
        get() = persistent && !publicRoom && !totpSecret.isNullOrBlank()

    var hostId: String = ""
    var hostName: String = ""
    var memberControl: Boolean = true
    var addControl: Boolean = true
    var stateJson: String? = null
    var queueRev: Int = 0
    var queue: String = ""
    val members = LinkedHashMap<String, Member>()
    /** 内置聊天记录缓冲（无聊天插件或插件未实现导出时使用）。 */
    val chatLog = ArrayDeque<RoomChatMessage>()
}

// ---------------------------------------------------------------- 房间聊天（内置转发 + 服务端插件）

private fun Room.toChatRoomInfo(): RoomInfo = synchronized(this) {
    RoomInfo(
        code = code,
        name = name.ifBlank { if (publicRoom) PUBLIC_ROOM_NAME else code },
        isPublic = publicRoom,
        isPersistent = persistent,
        requiresTotp = requiresTotp,
        memberCount = members.size,
    )
}

private fun Member.toChatMember(): RoomMember = RoomMember(id = id, name = name, isHost = isHost)

private fun newChatId(prefix: String): String =
    "$prefix-${System.currentTimeMillis()}-${chatSequence.incrementAndGet()}"

/** 插件返回的消息统一裁剪 / 去空 / 补 id 与时间。 */
private fun normalizeChatMessages(messages: List<RoomChatMessage>?, prefix: String): List<RoomChatMessage> {
    if (messages.isNullOrEmpty()) return emptyList()
    val now = System.currentTimeMillis()
    return messages.filterNotNull().mapNotNull { raw ->
        val text = raw.text.trim().take(CHAT_MAX_LENGTH)
        if (text.isEmpty()) return@mapNotNull null
        raw.copy(
            id = raw.id.ifBlank { newChatId(prefix) },
            from = raw.from.ifBlank { if (raw.system) "系统" else "听友" },
            fromId = raw.fromId.take(64),
            text = text,
            at = if (raw.at > 0L) raw.at else now,
        )
    }
}

private fun chatPayload(message: RoomChatMessage): String = buildJsonObject {
    put("type", "chat")
    put("id", message.id)
    if (message.fromId.isNotBlank()) put("fromId", message.fromId)
    put("from", message.from)
    put("text", message.text)
    put("at", message.at)
    if (message.system) put("system", true)
}.toString()

/** 通用插件信封：服务端只负责封包路由，不关心插件业务字段。 */
private fun pluginPayload(pluginId: String, action: String, dataJson: String): String {
    val dataElement = runCatching { Json.parseToJsonElement(dataJson) }.getOrNull() ?: JsonObject(emptyMap())
    return buildJsonObject {
        put("type", "plugin")
        put("plugin", pluginId)
        put("action", action)
        put("data", dataElement)
    }.toString()
}

private fun pluginHostFor(pluginId: String): RoomPluginHost = object : RoomPluginHost {
    override suspend fun broadcast(roomCode: String, action: String, dataJson: String, exceptMemberId: String?) {
        val room = rooms[roomCode] ?: return
        broadcast(room, pluginPayload(pluginId, action, dataJson), except = exceptMemberId)
    }

    override suspend fun sendTo(roomCode: String, memberId: String, action: String, dataJson: String) {
        val room = rooms[roomCode] ?: return
        val target = synchronized(room) { room.members[memberId] } ?: return
        runCatching { target.session.send(pluginPayload(pluginId, action, dataJson)) }
    }

    override fun roomInfo(roomCode: String): RoomInfo? = rooms[roomCode]?.toChatRoomInfo()

    override fun members(roomCode: String): List<RoomMember> {
        val room = rooms[roomCode] ?: return emptyList()
        return synchronized(room) { room.members.values.map { it.toChatMember() } }
    }
}

private suspend fun sendChatHistory(room: Room, member: Member) {
    if (!serverPlugins.hasRoomChat) return
    val messages = normalizeChatMessages(
        serverPlugins.history(room.toChatRoomInfo(), member.toChatMember()),
        "history",
    ).takeLast(CHAT_HISTORY_LIMIT)
    for (message in messages) runCatching { member.session.send(chatPayload(message)) }
}

private suspend fun notifyChatJoin(room: Room, member: Member) {
    if (!serverPlugins.hasRoomChat) return
    val messages = normalizeChatMessages(
        serverPlugins.onJoin(room.toChatRoomInfo(), member.toChatMember()),
        "join",
    ).takeLast(CHAT_REPLY_LIMIT)
    recordRoomChat(room, messages)
    for (message in messages) broadcast(room, chatPayload(message), except = null)
}

private suspend fun notifyChatLeave(room: Room, member: Member) {
    if (!serverPlugins.hasRoomChat) return
    val messages = normalizeChatMessages(
        serverPlugins.onLeave(room.toChatRoomInfo(), member.toChatMember()),
        "leave",
    ).takeLast(CHAT_REPLY_LIMIT)
    recordRoomChat(room, messages)
    for (message in messages) broadcast(room, chatPayload(message), except = null)
}

private fun notifyChatRoomClosed(room: Room) {
    synchronized(room) { room.chatLog.clear() }
    serverPlugins.onRoomClosed(room.toChatRoomInfo())
}

private fun recordRoomChat(room: Room, messages: List<RoomChatMessage>) {
    if (messages.isEmpty()) return
    synchronized(room) {
        for (message in messages) {
            room.chatLog.addLast(message)
            while (room.chatLog.size > CHAT_EXPORT_LIMIT) room.chatLog.removeFirst()
        }
    }
}

private fun roomChatMessagesForExport(room: Room): List<RoomChatMessage> {
    if (serverPlugins.hasRoomChat) {
        val fromPlugin = serverPlugins.exportHistory(room.toChatRoomInfo())
        if (fromPlugin != null) {
            return normalizeChatMessages(fromPlugin, "export").takeLast(CHAT_EXPORT_LIMIT)
        }
    }
    return synchronized(room) { room.chatLog.toList() }
}

private fun formatChatExportTxt(room: Room, messages: List<RoomChatMessage>): String {
    val displayName = room.name.ifBlank { if (room.publicRoom) PUBLIC_ROOM_NAME else "房间 ${room.code}" }
    val exportedAt = chatTimeFormatter.format(Instant.now())
    return buildString {
        appendLine("========================================")
        appendLine("同聆屿 Resonant Fennec · 房间聊天记录")
        appendLine("房间名称：$displayName")
        appendLine("房间口令：${if (room.publicRoom) "公共房间（public）" else room.code}")
        appendLine("导出时间：$exportedAt")
        appendLine("消息总数：${messages.size}")
        appendLine("========================================")
        appendLine()
        if (messages.isEmpty()) {
            appendLine("（暂无聊天记录）")
        } else {
            for (message in messages) {
                val ts = if (message.at > 0L) {
                    chatTimeFormatter.format(Instant.ofEpochMilli(message.at))
                } else {
                    "未知时间"
                }
                if (message.system) {
                    appendLine("[$ts] [系统] ${message.text}")
                } else {
                    val sender = message.from.ifBlank { "听友" }
                    appendLine("[$ts] $sender: ${message.text}")
                }
            }
        }
    }
}

private suspend fun io.ktor.server.websocket.DefaultWebSocketServerSession.handleSession() {
    val code = call.request.queryParameters["room"].orEmpty().trim()
    val uid = call.request.queryParameters["uid"].orEmpty().trim()
    val name = call.request.queryParameters["name"].orEmpty().trim().ifBlank { "听友" }
    val role = call.request.queryParameters["role"].orEmpty().ifBlank { "guest" }
    val totp = call.request.queryParameters["totp"].orEmpty().trim()
    if (code.isBlank() || uid.isBlank()) {
        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "room/uid 不能为空"))
        return
    }

    val room = rooms.computeIfAbsent(code) { Room(code) }
    var isHost = false
    var rejectMessage: String? = null
    var hostSecret: String? = null
    var selfMember: Member? = null
    synchronized(room) {
        if (room.requiresTotp) {
            // TOTP 房间：不填验证码也能进（普通成员，无房主权限）；
            // 只有加入时带上正确的 6 位码才会成为房主。房主权限只在进房这一关决定。
            if (totp.isNotBlank()) {
                if (verifyTotp(room.totpSecret.orEmpty(), totp)) {
                    isHost = true
                    hostSecret = room.totpSecret
                    if (room.hostId.isBlank() || !room.members.containsKey(room.hostId)) {
                        room.hostId = uid
                        room.hostName = name
                    }
                } else {
                    rejectMessage = "房主验证码不正确"
                }
            }
        } else {
            val hostOnline = room.hostId.isNotBlank() && room.members.containsKey(room.hostId)
            when (role) {
                "host" -> {
                    if (hostOnline && room.hostId != uid) {
                        isHost = false
                    } else {
                        room.hostId = uid
                        room.hostName = name
                        isHost = true
                    }
                }
                else -> {
                    // 公共房间 / 没绑 TOTP 的常驻房间：第一个进来的成员自动成为房主。
                    if (room.persistent && !hostOnline) {
                        room.hostId = uid
                        room.hostName = name
                        isHost = true
                    }
                }
            }
        }
        if (rejectMessage == null) {
            val member = Member(uid, name, this, isHost)
            room.members[uid] = member
            selfMember = member
        }
    }
    if (rejectMessage != null) {
        val message = rejectMessage ?: "房主验证码不正确"
        runCatching {
            send(
                buildJsonObject {
                    put("type", "error")
                    put("code", "TOTP_INVALID")
                    put("message", message)
                }.toString(),
            )
        }
        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, message))
        return
    }
    if (!room.requiresTotp && role == "host" && !isHost) {
        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "房间已有人在主持"))
        return
    }
    val member = selfMember
    if (member == null) {
        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "没有成功进入房间"))
        return
    }
    log.info("join room={} uid={} name={} host={} members={}", code, uid, name, isHost, room.members.size)
    send(welcomeMessage(room, uid, isHost, hostSecret))
    // 聊天插件：先补发历史（只给新成员），再通知其他人他进来了。
    sendChatHistory(room, member)
    broadcastMembers(room)
    notifyChatJoin(room, member)
    serverPlugins.dispatchExtensionJoin(room.toChatRoomInfo(), member.toChatMember(), ::pluginHostFor)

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
                    // 请求只转给一位房主；其他成员不需要看到 / 处理别人的控制请求。
                    val host = synchronized(room) { room.members.values.firstOrNull { it.isHost } }
                    if (host != null) runCatching { host.session.send(text) }
                }
                "chat" -> {
                    val sender = room.members[uid] ?: return@consumeEach
                    val rawText = obj["text"]?.jsonPrimitive?.content.orEmpty().trim()
                    if (rawText.isEmpty()) return@consumeEach
                    val candidate = RoomChatMessage(
                        id = newChatId(uid.take(6)),
                        fromId = uid,
                        from = sender.name,
                        text = rawText.take(CHAT_MAX_LENGTH),
                        at = System.currentTimeMillis(),
                    )
                    val event = RoomChatEvent(
                        room = room.toChatRoomInfo(),
                        sender = sender.toChatMember(),
                        message = candidate,
                    )
                    val messages = normalizeChatMessages(serverPlugins.handleChat(event), "chat")
                        .takeLast(CHAT_REPLY_LIMIT)
                    recordRoomChat(room, messages)
                    for (message in messages) {
                        broadcast(room, chatPayload(message), except = null)
                    }
                }
                "plugin" -> {
                    val sender = synchronized(room) { room.members[uid] } ?: return@consumeEach
                    val pluginId = obj["plugin"]?.jsonPrimitive?.content.orEmpty().trim().take(80)
                    val action = obj["action"]?.jsonPrimitive?.content.orEmpty().trim().take(80)
                    if (pluginId.isEmpty() || action.isEmpty()) return@consumeEach
                    val dataJson = obj["data"]?.toString()?.take(16_384) ?: "{}"
                    val handled = serverPlugins.dispatchPluginMessage(
                        pluginId = pluginId,
                        message = RoomPluginMessage(
                            room = room.toChatRoomInfo(),
                            sender = sender.toChatMember(),
                            action = action,
                            dataJson = dataJson,
                            at = System.currentTimeMillis(),
                        ),
                        hostFactory = ::pluginHostFor,
                    )
                    if (!handled) {
                        // 服务端未安装对应插件时，作为纯透明中继原样转发给同房间成员（补上发送者身份），
                        // 让纯客户端小插件也能开箱即用，无需改动或重启服务端。
                        val relay = buildJsonObject {
                            put("type", "plugin")
                            put("plugin", pluginId)
                            put("action", action)
                            put("fromId", sender.id)
                            put("fromName", sender.name)
                            put("at", System.currentTimeMillis())
                            put("data", obj["data"] ?: JsonObject(emptyMap()))
                        }.toString()
                        broadcast(room, relay, except = null)
                    }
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
        val removed = synchronized(room) { room.members.remove(uid) }
        val hostGone = room.hostId == uid
        if (hostGone) {
            if (room.requiresTotp && rooms[code] === room) {
                // TOTP 房间允许多个房主：主房主离开时交给下一位已验证成员；
                // 一个房主都不在时也只清空播放状态，普通成员可以继续留在房间里。
                val nextHost = synchronized(room) {
                    val remaining = room.members.values.firstOrNull { it.isHost }
                    if (remaining != null) {
                        room.hostId = remaining.id
                        room.hostName = remaining.name
                    } else {
                        room.hostId = ""
                        room.hostName = ""
                        room.stateJson = null
                        room.queue = ""
                        room.queueRev = 0
                    }
                    remaining
                }
                if (nextHost == null) {
                    log.info("TOTP 房间暂无房主，普通成员继续留在房间 room={} members={}", code, room.members.size)
                } else {
                    log.info("TOTP 房间房主移交：{} -> {} ({})", uid, nextHost.id, nextHost.name)
                }
                broadcastMembers(room)
            } else if (room.publicRoom && rooms[code] === room) {
                // 公共房间不关闭：把房主交给下一位成员，播放状态和队列原样保留。
                val next = synchronized(room) {
                    room.members.values.forEach { it.isHost = false }
                    room.members.values.firstOrNull()?.also { candidate ->
                        candidate.isHost = true
                        room.hostId = candidate.id
                        room.hostName = candidate.name
                    }
                }
                if (next == null) {
                    room.hostId = ""
                    room.hostName = ""
                    room.stateJson = null
                    room.queue = ""
                    room.queueRev = 0
                } else {
                    log.info("公共房间房主移交：{} -> {} ({})", uid, next.id, next.name)
                }
                broadcastMembers(room)
            } else if (room.persistent) {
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
                if (rooms.remove(code, room)) notifyChatRoomClosed(room)
            }
        } else if (rooms[code] === room) {
            broadcastMembers(room)
        }
        if (removed != null && rooms[code] === room) {
            notifyChatLeave(room, removed)
            serverPlugins.dispatchExtensionLeave(room.toChatRoomInfo(), removed.toChatMember(), ::pluginHostFor)
        }
        log.info("leave room={} uid={} hostGone={} members={}", code, uid, hostGone, room.members.size)
    }
}

private fun welcomeMessage(room: Room, uid: String, isHost: Boolean, hostSecret: String? = null): String = buildJsonObject {
    put("type", "welcome")
    put("room", room.code)
    put("uid", uid)
    put("host", isHost)
    put("totp", room.requiresTotp)
    put("memberControl", room.memberControl)
    put("addControl", room.addControl)
    put("members", memberArray(room))
    hostSecret?.takeIf { isHost }?.let { put("hostSecret", it) }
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
        put("totp", room.requiresTotp)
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
