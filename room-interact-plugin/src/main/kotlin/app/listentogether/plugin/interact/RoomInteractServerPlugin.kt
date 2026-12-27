package app.listentogether.plugin.interact

import app.listentogether.server.plugin.RoomPluginHost
import app.listentogether.server.plugin.RoomPluginMessage
import app.listentogether.server.plugin.ServerPlugin
import app.listentogether.server.plugin.ServerPluginContext
import app.listentogether.server.plugin.ServerRoomExtension
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * 房间互动插件的服务端一半（基于服务端通用插件通道 `ServerRoomExtension` 实现）。
 *
 * 服务端核心完全不需要了解「送爱心 / 点赞 / 泼墨水」这些业务，只透传 `plugin` 信封；
 * 这里负责动作校验、500ms 防刷限流，以及向全房间广播标准互动载荷。
 */
class RoomInteractServerPlugin : ServerPlugin {
    override val id: String = "lmtf.room-interact"
    override val name: String = "房间互动"
    override val version: String = "1.0.0"
    override val description: String = "房间送爱心、点赞与泼墨水互动广播（基于通用插件通道）。"

    override fun onLoad(context: ServerPluginContext) {
        context.log("启用房间互动服务端扩展")
        context.registerRoomExtension(RoomInteractExtension())
    }
}

private class RoomInteractExtension : ServerRoomExtension {

    private data class ActionSpec(
        val id: String,
        val emoji: String,
        val label: String,
        val template: (from: String) -> String,
    )

    private val specs = mapOf(
        "heart" to ActionSpec("heart", "❤️", "送爱心") { from -> "$from 向房间撒了一把爱心 ❤️" },
        "like" to ActionSpec("like", "👍", "点赞") { from -> "$from 给房间点了个赞 👍" },
        "ink" to ActionSpec("ink", "🖋️", "泼墨水") { from -> "$from 向房间泼了一滩墨水！" },
    )

    private val lastSent = ConcurrentHashMap<String, Long>()
    private val seq = AtomicLong()

    override suspend fun onMessage(message: RoomPluginMessage, host: RoomPluginHost) {
        if (message.action != "trigger") return
        val actionId = extractJsonString(message.dataJson, "action") ?: return
        val spec = specs[actionId] ?: return

        val now = if (message.at > 0L) message.at else System.currentTimeMillis()
        val rateKey = "${message.room.code}|${message.sender.id}"
        val prev = lastSent[rateKey] ?: 0L
        if (now - prev < RATE_LIMIT_MS) return
        lastSent[rateKey] = now
        if (lastSent.size > 2048) {
            lastSent.entries.removeIf { now - it.value > 60_000L }
        }

        val fromName = message.sender.name.ifBlank { "听友" }
        val id = "act-${message.room.code.take(8)}-$now-${seq.incrementAndGet()}"
        val text = spec.template(fromName)
        val payload = buildString {
            append('{')
            append("\"id\":\"").append(escapeJson(id)).append("\",")
            append("\"action\":\"").append(escapeJson(spec.id)).append("\",")
            append("\"fromId\":\"").append(escapeJson(message.sender.id)).append("\",")
            append("\"fromName\":\"").append(escapeJson(fromName)).append("\",")
            append("\"emoji\":\"").append(escapeJson(spec.emoji)).append("\",")
            append("\"label\":\"").append(escapeJson(spec.label)).append("\",")
            append("\"text\":\"").append(escapeJson(text)).append("\",")
            append("\"at\":").append(now)
            append('}')
        }
        host.broadcast(message.room.code, "trigger", payload)
    }

    private fun extractJsonString(json: String, key: String): String? {
        val regex = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
        val raw = regex.find(json)?.groupValues?.getOrNull(1) ?: return null
        return raw.replace("\\\"", "\"").replace("\\\\", "\\")
    }

    private fun escapeJson(value: String): String = buildString(value.length + 8) {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private companion object {
        const val RATE_LIMIT_MS = 500L
    }
}
