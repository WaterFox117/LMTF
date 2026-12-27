package app.listentogether.core.party

import app.listentogether.core.Log
import app.listentogether.core.Storage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 房间聊天记录的客户端本地持久化。
 *
 * 按「服务器标识 + 房间口令」隔离保存在数据目录的 `chat_history.json` 里：
 * - 退出房间、断线重连或重启客户端后再次进入同一房间，仍可看到之前的聊天记录；
 * - 收到服务端补发的历史或实时广播时按消息 `id`（无 id 时按内容指纹）自动去重，避免重复刷屏；
 * - 仅依赖 `Storage` 和 `kotlinx.serialization`，桌面端与 Android 可直接共用。
 */
class ChatHistoryStore(private val storage: Storage) {

    @Serializable
    private data class StoredMessage(
        val id: String = "",
        val from: String = "",
        val text: String = "",
        val timeMs: Long = 0L,
        val system: Boolean = false,
        val fromId: String = "",
    )

    @Serializable
    private data class StoredRoom(
        val scope: String,
        val updatedAt: Long = 0L,
        val messages: List<StoredMessage> = emptyList(),
    )

    @Serializable
    private data class StoredArchive(
        val version: Int = 1,
        val rooms: List<StoredRoom> = emptyList(),
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val cache = MutableStateFlow<LinkedHashMap<String, List<PartyChatMessage>>?>(null)

    fun load(scope: String): List<PartyChatMessage> {
        if (scope.isBlank()) return emptyList()
        return ensureLoaded()[scope].orEmpty()
    }

    fun append(scope: String, message: PartyChatMessage): List<PartyChatMessage> {
        if (scope.isBlank()) return listOf(message)
        ensureLoaded()
        var result: List<PartyChatMessage> = emptyList()
        var changed = false
        cache.update { current ->
            val next = LinkedHashMap(current ?: linkedMapOf())
            val existing = next.remove(scope).orEmpty()
            val merged = mergeOne(existing, message)
            if (merged !== existing) changed = true
            next[scope] = merged
            while (next.size > MAX_ROOMS) {
                val oldest = next.keys.firstOrNull() ?: break
                next.remove(oldest)
                changed = true
            }
            result = merged
            next
        }
        if (changed) persist()
        return result
    }

    fun clear(scope: String) {
        if (scope.isBlank()) return
        ensureLoaded()
        var changed = false
        cache.update { current ->
            val next = LinkedHashMap(current ?: linkedMapOf())
            if (next.remove(scope) != null) changed = true
            next
        }
        if (changed) persist()
    }

    private fun ensureLoaded(): LinkedHashMap<String, List<PartyChatMessage>> {
        cache.value?.let { return it }
        val loaded = LinkedHashMap<String, List<PartyChatMessage>>()
        val raw = runCatching { storage.readText(FILE) }.getOrNull()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val archive = json.decodeFromString(StoredArchive.serializer(), raw)
                archive.rooms.forEach { room ->
                    if (room.scope.isBlank()) return@forEach
                    val list = room.messages
                        .map { it.toDomain() }
                        .takeLast(MAX_MESSAGES_PER_ROOM)
                    if (list.isNotEmpty()) loaded[room.scope] = list
                }
            }.onFailure { error ->
                Log.e("chat_history 读取失败，忽略损坏内容", error)
            }
        }
        cache.value = loaded
        return loaded
    }

    private fun persist() {
        val snapshot = cache.value ?: return
        val now = snapshot.values.asSequence().flatten().maxOfOrNull { it.timeMs } ?: 0L
        val archive = StoredArchive(
            rooms = snapshot.entries.map { (scope, messages) ->
                StoredRoom(
                    scope = scope,
                    updatedAt = messages.lastOrNull()?.timeMs ?: now,
                    messages = messages.map { it.toStored() },
                )
            },
        )
        runCatching {
            storage.writeText(FILE, json.encodeToString(StoredArchive.serializer(), archive))
        }.onFailure { error ->
            Log.e("chat_history 保存失败", error)
        }
    }

    private fun mergeOne(existing: List<PartyChatMessage>, incoming: PartyChatMessage): List<PartyChatMessage> {
        val incomingKey = dedupeKey(incoming)
        if (existing.any { dedupeKey(it) == incomingKey }) return existing

        val combined = ArrayList<PartyChatMessage>(existing.size + 1)
        combined.addAll(existing)
        val lastTime = existing.lastOrNull()?.timeMs ?: 0L
        if (incoming.timeMs > 0L && lastTime > 0L && incoming.timeMs < lastTime) {
            // 服务端补发历史里如果出现时间早于最新一条的漏网消息，按时间稳定插回原位。
            var insertAt = combined.size
            while (insertAt > 0 && combined[insertAt - 1].timeMs > incoming.timeMs) {
                insertAt--
            }
            combined.add(insertAt, incoming)
        } else {
            combined.add(incoming)
        }
        return if (combined.size > MAX_MESSAGES_PER_ROOM) {
            combined.subList(combined.size - MAX_MESSAGES_PER_ROOM, combined.size).toList()
        } else {
            combined
        }
    }

    private fun dedupeKey(message: PartyChatMessage): String =
        if (message.id.isNotBlank()) {
            "id:${message.id}"
        } else {
            "fp:${message.timeMs}|${message.system}|${message.fromId}|${message.from}|${message.text}"
        }

    private fun StoredMessage.toDomain(): PartyChatMessage = PartyChatMessage(
        id = id,
        from = from,
        text = text,
        timeMs = timeMs,
        system = system,
        fromId = fromId,
    )

    private fun PartyChatMessage.toStored(): StoredMessage = StoredMessage(
        id = id,
        from = from,
        text = text,
        timeMs = timeMs,
        system = system,
        fromId = fromId,
    )

    private companion object {
        const val FILE = "chat_history.json"
        const val MAX_MESSAGES_PER_ROOM = 500
        const val MAX_ROOMS = 60
    }
}
