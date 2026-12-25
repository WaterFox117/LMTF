package app.listentogether.core.source.qq

import app.listentogether.core.MusicException
import app.listentogether.core.net.Http
import app.listentogether.core.platform.Platform
import io.ktor.websocket.Frame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

internal data class QqQrEvent(val type: String, val payload: ByteArray)

/**
 * QQ 音乐 App 扫码的状态推送：MQTT 5 over WebSocket。
 *
 * 二维码由 CreateQRCode 申请，手机确认的结果不会轮询，而是从
 * `management.qrcode_login/<qrcodeID>` 这个 topic 推过来。这里只保留一次登录需要的
 * CONNECT / SUBSCRIBE / PUBLISH / PING 帧，逻辑参考 DangoMusic 的 QqAppChannel。
 */
internal class QqQrChannel(private val http: Http) {

    suspend fun listen(
        qrId: String,
        onReady: suspend () -> Unit,
        onEvent: suspend (QqQrEvent) -> Boolean,
    ) {
        require(qrId.matches(Regex("[A-Za-z0-9_-]{1,256}"))) { "QQ 登录二维码 ID 无效" }
        val topic = "management.qrcode_login/$qrId"
        var path = "/ws/handshake"
        for (attempt in 0..3) {
            var nextPath: String? = null
            http.webSocket("wss://mu.y.qq.com$path", websocketHeaders()) {
                val parser = MqttParser()
                var fragment: ByteArray? = null
                suspend fun readPacket(): MqttPacket? {
                    while (true) {
                        parser.next()?.let { return it }
                        val frame = incoming.receiveCatching().getOrNull() ?: return null
                        when (frame) {
                            is Frame.Binary -> {
                                if (frame.fin) {
                                    val bytes = fragment?.let { it + frame.data } ?: frame.data
                                    fragment = null
                                    parser.append(bytes)
                                } else {
                                    fragment = (fragment ?: ByteArray(0)) + frame.data
                                }
                            }
                            is Frame.Close -> return null
                            else -> {}
                        }
                    }
                }
                suspend fun sendPacket(header: Int, body: ByteArray) {
                    send(Frame.Binary(true, mqttPacket(header, body)))
                }

                sendPacket(0x10, connectBody(qrId))
                val ack = readPacket() ?: throw MusicException("QQ 登录通道连接超时，请刷新二维码重试")
                if (ack.header ushr 4 != 2) throw MusicException("QQ 登录通道握手失败，请刷新二维码重试")
                val connack = Cursor(ack.body)
                connack.byte()
                val reason = connack.byte()
                val server = connack.properties()
                if (reason == 0x9c || reason == 0x9d) {
                    val reference = server["server"] ?: throw MusicException("QQ 登录通道没有返回路由")
                    if (!reference.matches(Regex("[A-Za-z0-9_.:-]{1,128}"))) {
                        throw MusicException("QQ 登录通道路由无效")
                    }
                    if (attempt == 3) throw MusicException("QQ 登录通道连接失败，请重试")
                    nextPath = "/ws/handshake/$reference"
                    return@webSocket
                }
                if (reason != 0) throw MusicException("QQ 登录通道连接被拒绝")
                val pingInterval = server["keepalive"]?.toLongOrNull()
                    ?.let { (it * 500).coerceIn(1000, 20_000) } ?: 20_000L

                sendPacket(0x82, subscribeBody(topic))
                val subscribed = readPacket() ?: throw MusicException("QQ 登录通道订阅超时，请刷新二维码重试")
                if (subscribed.header ushr 4 != 9) throw MusicException("QQ 登录通道订阅失败")
                val sub = Cursor(subscribed.body)
                if (sub.u16() != 1) throw MusicException("QQ 登录通道订阅编号不匹配")
                sub.properties()
                if (sub.byte() >= 128) throw MusicException("QQ 登录通道订阅被拒绝")

                onReady()
                val pingJob = launch {
                    while (true) {
                        delay(pingInterval)
                        sendPacket(0xc0, ByteArray(0))
                    }
                }
                try {
                    while (true) {
                        val packet = readPacket() ?: return@webSocket
                        when (packet.header ushr 4) {
                            3 -> {
                                val cursor = Cursor(packet.body)
                                val incomingTopic = cursor.string()
                                val qos = (packet.header ushr 1) and 3
                                if (qos > 1) throw MusicException("QQ 登录通道消息格式不支持")
                                val id = if (qos == 1) cursor.u16() else 0
                                val properties = cursor.properties()
                                val payload = cursor.rest()
                                if (qos == 1) {
                                    sendPacket(0x40, byteArrayOf((id ushr 8).toByte(), id.toByte()))
                                }
                                if (incomingTopic == topic) {
                                    val keepGoing = onEvent(
                                        QqQrEvent(properties["type"].orEmpty(), payload),
                                    )
                                    if (!keepGoing) return@webSocket
                                }
                            }
                            13 -> Unit
                            14 -> throw MusicException("QQ 登录通道已断开，请刷新二维码重试")
                            else -> Unit
                        }
                    }
                } finally {
                    pingJob.cancel()
                }
            }
            if (nextPath != null) {
                path = nextPath
                continue
            }
            return
        }
        throw MusicException("QQ 登录通道连接失败，请重试")
    }

    private fun websocketHeaders(): Map<String, String> = mapOf(
        "Origin" to "https://y.qq.com",
        "Referer" to "https://y.qq.com/",
        "User-Agent" to "Mozilla/5.0",
        "Sec-WebSocket-Protocol" to "mqtt",
    )

    private fun connectBody(qrId: String): ByteArray = ByteWriter().apply {
        utf8("MQTT")
        write(5)
        write(2)
        u16(45)
        val properties = ByteWriter().apply {
            write(0x15)
            utf8("pass")
            user("tmeAppID", "qqmusic")
            user("business", "management")
            user("hashTag", qrId)
            user("clientTag", "management.user")
            user("userID", qrId)
        }.toByteArray()
        varint(properties.size)
        write(properties)
        utf8("${Platform.nowEpochMs()}${Random.nextInt(1000, 10_000)}")
    }.toByteArray()

    private fun subscribeBody(topic: String): ByteArray = ByteWriter().apply {
        u16(1)
        val properties = ByteWriter().apply {
            user("authorization", "tmelogin")
            user("pubsub", "unicast")
        }.toByteArray()
        varint(properties.size)
        write(properties)
        utf8(topic)
        write(0)
    }.toByteArray()
}

private class MqttPacket(val header: Int, val body: ByteArray)

private class MqttParser {
    private var pending = ByteArray(0)

    fun append(bytes: ByteArray) {
        require(pending.size + bytes.size <= 1024 * 1024) { "QQ 登录通道消息过大" }
        pending += bytes
    }

    fun next(): MqttPacket? {
        if (pending.size < 2) return null
        var length = 0
        var multiplier = 1
        var end = 1
        while (end < pending.size && end <= 4) {
            val value = pending[end++].toInt() and 0xFF
            length += (value and 127) * multiplier
            require(length <= 1024 * 1024) { "QQ 登录通道消息过大" }
            if (value and 128 == 0) {
                if (pending.size >= end + length) {
                    val header = pending[0].toInt() and 0xFF
                    val body = pending.copyOfRange(end, end + length)
                    pending = pending.copyOfRange(end + length, pending.size)
                    return MqttPacket(header, body)
                }
                return null
            }
            multiplier *= 128
        }
        if (end > 4) throw MusicException("QQ 登录通道消息长度无效")
        return null
    }
}

private class Cursor(private val bytes: ByteArray) {
    private var position = 0

    fun byte(): Int {
        if (position >= bytes.size) throw MusicException("QQ 登录通道消息不完整")
        return bytes[position++].toInt() and 0xFF
    }

    fun u16(): Int = byte() * 256 + byte()

    fun variable(): Int {
        var result = 0
        var multiplier = 1
        repeat(4) {
            val digit = byte()
            result += (digit and 127) * multiplier
            if (digit and 128 == 0) return result
            multiplier *= 128
        }
        throw MusicException("QQ 登录通道属性长度无效")
    }

    fun string(): String {
        val size = u16()
        if (position + size > bytes.size) throw MusicException("QQ 登录通道字符串不完整")
        val value = bytes.decodeToString(position, position + size)
        position += size
        return value
    }

    fun rest(): ByteArray = bytes.copyOfRange(position, bytes.size)

    fun properties(): Map<String, String> {
        val size = variable()
        val end = position + size
        if (end > bytes.size) throw MusicException("QQ 登录通道属性不完整")
        val values = mutableMapOf<String, String>()
        while (position < end) {
            when (byte()) {
                0x26 -> {
                    val name = string()
                    values[name] = string()
                }
                0x1c -> values["server"] = string()
                0x13 -> values["keepalive"] = u16().toString()
                0x01, 0x17, 0x19, 0x24, 0x25, 0x28, 0x29, 0x2a -> byte()
                0x21, 0x22, 0x23 -> u16()
                0x02, 0x11, 0x18, 0x27 -> repeat(4) { byte() }
                0x0b -> variable()
                0x03, 0x08, 0x12, 0x15, 0x1a, 0x1f -> string()
                0x09, 0x16 -> {
                    val length = u16()
                    repeat(length) { byte() }
                }
                else -> throw MusicException("QQ 登录通道属性类型不支持")
            }
        }
        if (position != end) throw MusicException("QQ 登录通道属性长度不匹配")
        return values
    }
}

private class ByteWriter {
    private var buffer = ByteArray(64)
    private var size = 0

    fun write(value: Int) {
        ensure(1)
        buffer[size++] = value.toByte()
    }

    fun write(bytes: ByteArray) {
        ensure(bytes.size)
        bytes.copyInto(buffer, size)
        size += bytes.size
    }

    fun u16(value: Int) {
        write(value ushr 8)
        write(value and 0xFF)
    }

    fun utf8(value: String) {
        val bytes = value.encodeToByteArray()
        require(bytes.size <= 65_535)
        u16(bytes.size)
        write(bytes)
    }

    fun user(name: String, value: String) {
        write(0x26)
        utf8(name)
        utf8(value)
    }

    fun varint(value: Int) {
        require(value in 0..268_435_455)
        var remaining = value
        do {
            var digit = remaining % 128
            remaining /= 128
            if (remaining > 0) digit = digit or 128
            write(digit)
        } while (remaining > 0)
    }

    fun toByteArray(): ByteArray = buffer.copyOf(size)

    private fun ensure(extra: Int) {
        if (size + extra <= buffer.size) return
        var next = buffer.size
        while (next < size + extra) next *= 2
        buffer = buffer.copyOf(next)
    }
}

private fun mqttPacket(header: Int, body: ByteArray): ByteArray = ByteWriter().apply {
    write(header)
    varint(body.size)
    write(body)
}.toByteArray()
