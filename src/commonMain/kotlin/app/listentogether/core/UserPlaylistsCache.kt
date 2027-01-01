package app.listentogether.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class UserPlaylistsCacheEntry(
    val accountKey: String = "",
    val updatedAtMs: Long = 0L,
    val playlists: List<Playlist> = emptyList(),
)

@Serializable
private data class UserPlaylistsDiskCache(
    val sources: Map<String, UserPlaylistsCacheEntry> = emptyMap(),
)

/**
 * 搜索页自建歌单的本地磁盘缓存（按平台与账号哈希隔离，不落明文 Cookie）。
 *
 * 懒加载设计：只有用户开启「在搜索页显示我的歌单」并实际打开搜索页时才读一次盘，
 * 命中后直接展示，避免每次启动重复请求平台接口；点击刷新或切换账号时更新/清理。
 */
class UserPlaylistsCache(private val storage: Storage) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private var loaded = false
    private var entries = LinkedHashMap<String, UserPlaylistsCacheEntry>()

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val raw = runCatching { storage.readText(FILE) }.getOrNull() ?: return
        val decoded = runCatching {
            json.decodeFromString(UserPlaylistsDiskCache.serializer(), raw)
        }.getOrNull() ?: return
        entries = LinkedHashMap(decoded.sources)
    }

    fun get(source: MusicSource, accountKey: String): List<Playlist>? {
        if (accountKey.isBlank()) return null
        ensureLoaded()
        val entry = entries[source.name] ?: return null
        if (entry.accountKey != accountKey || entry.playlists.isEmpty()) return null
        return entry.playlists
    }

    fun put(source: MusicSource, accountKey: String, playlists: List<Playlist>, nowMs: Long) {
        if (accountKey.isBlank()) return
        ensureLoaded()
        entries[source.name] = UserPlaylistsCacheEntry(
            accountKey = accountKey,
            updatedAtMs = nowMs,
            playlists = playlists,
        )
        persist()
    }

    fun remove(source: MusicSource) {
        ensureLoaded()
        if (entries.remove(source.name) != null) {
            persist()
        }
    }

    private fun persist() {
        runCatching {
            val payload = json.encodeToString(
                UserPlaylistsDiskCache.serializer(),
                UserPlaylistsDiskCache(entries.toMap()),
            )
            storage.writeText(FILE, payload)
        }.onFailure { err ->
            Log.e("user_playlists_cache 保存失败", err)
        }
    }

    companion object {
        private const val FILE = "user_playlists_cache.json"

        /** 64 位 FNV-1a 哈希：跨平台、跨重启完全稳定，用于账号隔离且不落盘明文凭证。 */
        fun accountHash(raw: String): String {
            var h = 0xcbf29ce484222325uL
            for (ch in raw) {
                h = (h xor ch.code.toULong()) * 0x100000001b3uL
            }
            return h.toString(16)
        }
    }
}
