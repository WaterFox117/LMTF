package app.listentogether.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 歌曲元信息的本地缓存：歌名、歌手、专辑、封面、时长。
 *
 * 云房间（Firebase）只传 `source + id + mediaId` 这种“身份”，展示信息一律 **不进数据库**：
 * 发送端不传，接收端先查这里；查不到再按 ID 回源一次平台详情接口，回源结果也写回缓存。
 * 这样封面 URL 这种纯展示字段就不会变成每 5 秒同步一次的流量。
 *
 * 内存用 StateFlow 保存，跨线程读写是安全的；磁盘落在数据目录的 track_meta.json，
 * 退出时和累计写入 64 条后落盘一次，避免频繁写文件。
 */
object TrackMetaCache {
    private const val MAX_ENTRIES = 4000
    private const val FLUSH_EVERY = 64
    private const val FILE = "track_meta.json"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val entries = MutableStateFlow<Map<String, Track>>(emptyMap())
    private var storage: Storage? = null
    private var pending = 0

    fun attach(storage: Storage) {
        this.storage = storage
        val raw = runCatching { storage.readText(FILE) }.getOrNull() ?: return
        val list = runCatching {
            json.decodeFromString(ListSerializer(Track.serializer()), raw)
        }.getOrDefault(emptyList())
        if (list.isEmpty()) return
        entries.value = list.associateBy { it.key }
    }

    fun find(source: MusicSource, id: String): Track? =
        if (id.isBlank()) null else entries.value["${source.name}:$id"]

    fun remember(track: Track) = rememberAll(listOf(track))

    fun rememberAll(tracks: List<Track>) {
        val useful = tracks.filter { it.id.isNotBlank() && it.name.isNotBlank() }
        if (useful.isEmpty()) return
        entries.update { current ->
            val next = LinkedHashMap(current)
            useful.forEach { next[it.key] = it }
            while (next.size > MAX_ENTRIES) {
                val oldest = next.keys.firstOrNull() ?: break
                next.remove(oldest)
            }
            next
        }
        pending += useful.size
        if (pending >= FLUSH_EVERY) flush()
    }

    fun flush() {
        val target = storage ?: return
        if (pending == 0) return
        pending = 0
        runCatching {
            target.writeText(
                FILE,
                json.encodeToString(ListSerializer(Track.serializer()), entries.value.values.toList()),
            )
        }
    }
}
