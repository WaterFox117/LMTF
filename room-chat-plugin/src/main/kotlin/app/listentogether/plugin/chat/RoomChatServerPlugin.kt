package app.listentogether.plugin.chat

import app.listentogether.server.plugin.RoomChatEvent
import app.listentogether.server.plugin.RoomChatHandler
import app.listentogether.server.plugin.RoomChatMessage
import app.listentogether.server.plugin.RoomInfo
import app.listentogether.server.plugin.RoomMember
import app.listentogether.server.plugin.ServerPlugin
import app.listentogether.server.plugin.ServerPluginContext
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * 房间聊天插件的服务端一半。
 *
 * - 每个房间保留最近 [MAX_HISTORY] 条消息，新成员进房时由宿主补发；
 * - 进房 / 离房写入系统消息；
 * - 支持 `/help`、`/roll [最小 最大]`、`/clear`（仅房主）；
 * - 同一成员在同一个房间 300ms 内连发会被丢弃，避免刷屏。
 *
 * 历史只在内存里，服务端重启即清空；房间关闭 / 删除时由宿主回调 [onRoomClosed] 清掉。
 */
class RoomChatServerPlugin : ServerPlugin {
    override val id: String = "lmtf.room-chat"
    override val name: String = "房间聊天"
    override val version: String = "1.0.0"
    override val description: String = "房间聊天记录、进房/离房提示和聊天命令（服务端一半）。"

    override fun onLoad(context: ServerPluginContext) {
        context.log("启用房间聊天服务端扩展")
        context.registerRoomChat(RoomChatServer())
    }
}

private class RoomChatServer : RoomChatHandler {

    private val lock = Any()
    /** accessOrder = true：没被访问的旧房间先被淘汰，避免房间很小时历史无限涨。 */
    private val rooms = LinkedHashMap<String, ArrayDeque<RoomChatMessage>>(16, 0.75f, true)
    private val lastSentAt = HashMap<String, Long>()
    private val seq = AtomicLong()

    override fun onChat(event: RoomChatEvent): List<RoomChatMessage>? {
        val text = event.message.text.trim().take(MAX_LENGTH)
        if (text.isEmpty()) return null

        val now = System.currentTimeMillis()
        val rateKey = "${event.room.code}|${event.sender.id}"
        synchronized(lock) {
            val last = lastSentAt[rateKey] ?: 0L
            if (now - last < RATE_LIMIT_MS) return null
            lastSentAt[rateKey] = now
        }

        val userMessage = event.message.copy(text = text, system = false)

        if (text.startsWith("/")) {
            val parts = text.split(Regex("\\s+"))
            return when (parts[0].lowercase()) {
                "/help" -> {
                    val reply = systemMessage(event.room.code, HELP_TEXT)
                    record(event.room.code, listOf(userMessage, reply))
                    listOf(userMessage, reply)
                }
                "/roll" -> {
                    val reply = roll(event.room.code, parts.drop(1))
                    record(event.room.code, listOf(userMessage, reply))
                    listOf(userMessage, reply)
                }
                "/clear" -> {
                    if (!event.sender.isHost) {
                        val reply = systemMessage(event.room.code, "只有房主可以清空聊天记录")
                        record(event.room.code, listOf(userMessage, reply))
                        listOf(userMessage, reply)
                    } else {
                        clearRoom(event.room.code)
                        // 清空操作本身不进历史：新成员不该看到“清空”之前的旧消息。
                        listOf(userMessage, systemMessage(event.room.code, "聊天记录已清空"))
                    }
                }
                else -> {
                    val reply = systemMessage(event.room.code, "未知命令，输入 /help 查看可用命令")
                    record(event.room.code, listOf(userMessage, reply))
                    listOf(userMessage, reply)
                }
            }
        }

        record(event.room.code, listOf(userMessage))
        return listOf(userMessage)
    }

    override fun history(room: RoomInfo, member: RoomMember): List<RoomChatMessage> =
        synchronized(lock) { rooms[room.code]?.toList().orEmpty().takeLast(MAX_JOIN_HISTORY) }

    override fun exportHistory(room: RoomInfo): List<RoomChatMessage> =
        synchronized(lock) { rooms[room.code]?.toList().orEmpty() }

    override fun onJoin(room: RoomInfo, member: RoomMember): List<RoomChatMessage> {
        val messages = mutableListOf(systemMessage(room.code, "${member.name} 加入了房间"))
        if (room.memberCount <= 1) {
            messages += systemMessage(room.code, "输入 /help 查看聊天命令")
        }
        record(room.code, messages)
        return messages
    }

    override fun onLeave(room: RoomInfo, member: RoomMember): List<RoomChatMessage> {
        val message = systemMessage(room.code, "${member.name} 离开了房间")
        if (room.memberCount <= 0) {
            // 公共 / 常驻房间在没人时仍保留，保留聊天记录供下次进房查看与服务端导出；
            // 临时私人房间在房主离开后会由宿主调用 onRoomClosed 清理。
            if (room.isPublic || room.isPersistent) {
                record(room.code, listOf(message))
            } else {
                clearRoom(room.code)
            }
            return emptyList()
        }
        record(room.code, listOf(message))
        return listOf(message)
    }

    override fun onRoomClosed(room: RoomInfo) {
        clearRoom(room.code)
    }

    private fun roll(roomCode: String, args: List<String>): RoomChatMessage {
        val numbers = args.mapNotNull { it.toIntOrNull() }
        val (from, to) = when {
            args.isEmpty() -> 1 to 100
            args.size == 1 && numbers.size == 1 -> 1 to numbers[0].coerceIn(1, MAX_ROLL)
            args.size == 2 && numbers.size == 2 -> {
                val a = numbers[0].coerceIn(1, MAX_ROLL)
                val b = numbers[1].coerceIn(1, MAX_ROLL)
                minOf(a, b) to maxOf(a, b)
            }
            else -> return systemMessage(roomCode, "用法：/roll [最小 最大]，例如 /roll 1 100")
        }
        val value = Random.nextInt(from, to + 1)
        return systemMessage(roomCode, "🎲 掷出了 $value（$from-$to）")
    }

    private fun systemMessage(roomCode: String, text: String): RoomChatMessage = RoomChatMessage(
        id = nextId(roomCode, "sys"),
        from = BOT_NAME,
        text = text.take(MAX_LENGTH),
        at = System.currentTimeMillis(),
        system = true,
    )

    private fun nextId(roomCode: String, kind: String): String =
        "chat-${roomCode.take(8)}-$kind-${System.currentTimeMillis()}-${seq.incrementAndGet()}"

    private fun record(roomCode: String, messages: List<RoomChatMessage>) {
        if (messages.isEmpty()) return
        synchronized(lock) {
            val queue = rooms[roomCode] ?: ArrayDeque<RoomChatMessage>().also { rooms[roomCode] = it }
            for (message in messages) {
                queue.addLast(message)
                while (queue.size > MAX_HISTORY) queue.removeFirst()
            }
            while (rooms.size > MAX_ROOMS) {
                val oldest = rooms.keys.firstOrNull() ?: break
                rooms.remove(oldest)
                lastSentAt.keys.removeAll { it.startsWith("$oldest|") }
            }
        }
    }

    private fun clearRoom(roomCode: String) {
        synchronized(lock) {
            rooms.remove(roomCode)
            lastSentAt.keys.removeAll { it.startsWith("$roomCode|") }
        }
    }

    private companion object {
        const val MAX_LENGTH = 500
        const val MAX_JOIN_HISTORY = 80
        const val MAX_HISTORY = 1000
        const val MAX_ROOMS = 200
        const val MAX_ROLL = 1_000_000
        const val RATE_LIMIT_MS = 300L
        const val BOT_NAME = "房间助手"
        const val HELP_TEXT = "可用命令：/roll [最小 最大]（掷骰子，默认 1-100）、/clear（仅房主，清空聊天记录）、/help"
    }
}
