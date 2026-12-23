package app.listentogether.core.party

import app.listentogether.core.MusicSource
import app.listentogether.core.Track
import kotlinx.coroutines.flow.StateFlow

data class PartyMember(
    val id: String,
    val name: String,
    val isHost: Boolean = false,
    val latencyMs: Int = 0,
)

data class PartyChatMessage(
    val id: String,
    val from: String,
    val text: String,
    val timeMs: Long,
    val system: Boolean = false,
)

/** 房主在某一时刻的播放状态。atEpochMs 使用房主本机时间。 */
data class PartySnapshot(
    val track: Track? = null,
    val positionMs: Long = 0L,
    val playing: Boolean = false,
    val queue: List<Track> = emptyList(),
    val atEpochMs: Long = 0L,
)

enum class PartyCommandKind { PLAY_TRACK, ADD_TRACK, TOGGLE, SEEK, NEXT, PREV }

data class PartyCommand(
    val kind: PartyCommandKind,
    val track: Track? = null,
    val queue: List<Track> = emptyList(),
    val positionMs: Long = 0L,
    val playing: Boolean = false,
)

/**
 * 一起听的连接方式。
 *  - SERVER   自建服务器（主方案）：一条 WebSocket，房间在服务端内存里；
 *  - FIREBASE 备用：没有自己的服务器时，用 Firebase 实时数据库凑一个房间。
 * 局域网直连已弃用。
 */
enum class PartyMode(val label: String) {
    SERVER("自建服务器"),
    FIREBASE("Firebase（备用）"),
}

data class PartyUiState(
    val inRoom: Boolean = false,
    val isHost: Boolean = false,
    val mode: PartyMode = PartyMode.SERVER,
    val roomCode: String = "",
    val address: String = "",
    val myName: String = "",
    val members: List<PartyMember> = emptyList(),
    val chats: List<PartyChatMessage> = emptyList(),
    val snapshot: PartySnapshot? = null,
    val allowGuestControl: Boolean = true,
    val allowGuestAddToQueue: Boolean = true,
    val connecting: Boolean = false,
    val status: String = "",
    val error: String? = null,
)

/** 播放器实现这个接口，供“一起听”把远端状态应用到本地播放。 */
interface PartyPlayback {
    fun applyRemoteSnapshot(snapshot: PartySnapshot)
    fun handleRemoteCommand(command: PartyCommand)
    fun currentSnapshot(): PartySnapshot
}

/**
 * 云房间的歌曲元信息解析器：房间消息里只有身份（source/id/mediaId），
 * 展示信息（歌名、歌手、封面）由这里查本地缓存，查不到再回源平台接口。
 */
interface PartyTrackResolver {
    suspend fun resolveOne(source: MusicSource, id: String, mediaId: String): Track?

    /** 批量解析队列。缓存命中的不应再发网络请求；平台支持批量时一次查完。 */
    suspend fun resolveMany(refs: List<TrackRef>): List<Track>
}

/** 桌面端用 TCP 实现；Android 端以后可换成 WebSocket 或 Nearby 实现。 */
interface PartyService {
    val state: StateFlow<PartyUiState>

    fun attach(playback: PartyPlayback)

    /** 创建房间，返回可分享的地址（IP:端口）。 */
    suspend fun host(port: Int, nickname: String, code: String): Result<String>

    suspend fun join(address: String, nickname: String, code: String): Result<Unit>

    fun leave()

    /** 房主在本地状态变化后调用，广播给房间成员。 */
    fun publish(snapshot: PartySnapshot)

    fun requestPlayTrack(track: Track, queue: List<Track>)

    /** 客人请求把一首歌加进待播放队列；房主收到后按自己的权限决定是否加入。 */
    fun requestAddToQueue(track: Track) {}

    fun requestToggle(playing: Boolean, positionMs: Long)

    fun requestSeek(positionMs: Long)

    fun requestNext()

    fun requestPrevious()

    fun sendChat(text: String)

    fun setAllowGuestControl(allow: Boolean)

    /** 房主是否允许成员把歌曲加入待播放队列；和播放控制权限互相独立。 */
    fun setAllowGuestAddToQueue(allow: Boolean) {}

    /** Firebase 模式下由 AppState 注入连接参数；TCP 实现忽略。 */
    fun updateCloudConfig(apiKey: String, databaseUrl: String, relayUrl: String = "") {}

    /** 自建服务器地址（`ws://host:port`）；Firebase 实现忽略。 */
    fun updateServerConfig(url: String) {}

    /** 云房间注入歌曲元信息解析器；局域网实现忽略。 */
    fun setTrackResolver(resolver: PartyTrackResolver) {}

    /** 设置页的“测试连接”；TCP 模式返回不支持。 */
    suspend fun testCloudConnection(): Result<String> =
        Result.failure(Exception("当前不是 Firebase 云房间模式"))
}
