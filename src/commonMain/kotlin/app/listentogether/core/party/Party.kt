package app.listentogether.core.party

import app.listentogether.core.MusicSource
import app.listentogether.core.QueueItem
import app.listentogether.core.RepeatMode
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
    /** 发送者成员 id；系统消息为空。用来判断是不是自己发的，比昵称可靠。 */
    val fromId: String = "",
)

/** 房间当前的权威播放与队列快照。 */
data class PartySnapshot(
    val track: Track? = null,
    val currentItemId: String = "",
    val playSeq: Long = 0L,
    val positionMs: Long = 0L,
    val playing: Boolean = false,
    val queue: List<QueueItem> = emptyList(),
    val repeat: RepeatMode = RepeatMode.ALL,
    val shuffle: Boolean = false,
    val atEpochMs: Long = 0L,
)

/** 一起听大厅的两类房间：服务端启动时自带的公共房间，以及需要口令的私人房间。 */
enum class PartyTab { PUBLIC, PRIVATE }

/** 房间左侧主内容卡：待播放队列 / 聊天（聊天需要客户端安装聊天插件）。 */
enum class RoomCard { QUEUE, CHAT }

/** 房间互动动作定义（由客户端互动插件提供，右键自己的成员胶囊展开菜单向全房触发）。 */
data class RoomInteractionAction(
    val id: String,
    val label: String,
    val emoji: String = "",
    val description: String = "",
)

/** 一次房间互动广播事件（面向整个房间触发动效与轻提示）。 */
data class PartyInteractionEvent(
    val id: String,
    val actionId: String,
    val fromId: String,
    val fromName: String,
    val emoji: String = "",
    val label: String = "",
    val text: String = "",
    val timeMs: Long = 0L,
)

/** 通用插件信封消息（客户端与服务端插件之间按 pluginId + action 透传，宿主不耦合业务）。 */
data class PartyPluginMessage(
    val pluginId: String,
    val action: String,
    val dataJson: String = "{}",
    val fromId: String = "",
    val fromName: String = "",
    val timeMs: Long = 0L,
)

/** 服务端下发的公告图片。hash 是图片内容的 SHA-256，path 是本地缓存路径（空 = 还没下载）。 */
data class PartyNoticeImage(
    val hash: String,
    val path: String = "",
    val name: String = "",
    val url: String = "",
)

enum class PartyNoticeMode { TEXT, IMAGES }

/** 房间右侧公告：默认文字，只有服主切到图片模式并上传图片后才会下载图片。 */
data class PartyNotice(
    val mode: PartyNoticeMode = PartyNoticeMode.TEXT,
    val text: String = "",
    val images: List<PartyNoticeImage> = emptyList(),
)

data class PartyUiState(
    val inRoom: Boolean = false,
    val isHost: Boolean = false,
    /** 当前是否在公共房间（服务端启动时创建的常驻房间，不需要口令）。 */
    val isPublic: Boolean = false,
    val roomCode: String = "",
    val address: String = "",
    val myName: String = "",
    /** 本机成员 id；和聊天消息的 fromId 比较判断是否自己。 */
    val myId: String = "",
    /** 服务端当前指定的主房主 id（用于主时钟心跳同步）。 */
    val hostId: String = "",
    val members: List<PartyMember> = emptyList(),
    val chats: List<PartyChatMessage> = emptyList(),
    val interactions: List<PartyInteractionEvent> = emptyList(),
    val snapshot: PartySnapshot? = null,
    val allowGuestControl: Boolean = true,
    val allowGuestAddToQueue: Boolean = true,
    /** 允许普通成员直接点播/插播切歌；关闭时成员点击歌曲自动改为加入待播队尾。 */
    val allowGuestPlayNow: Boolean = false,
    val connecting: Boolean = false,
    val status: String = "",
    val error: String? = null,
    /** 服务器公告（文字或服主上传的图片），默认文字、不下载图片。 */
    val notice: PartyNotice = PartyNotice(),
)

/** 播放器实现这个接口，供“一起听”把服务端权威状态应用到本地播放，并隔离进出房间时的本地队列。 */
interface PartyPlayback {
    fun onEnterPartyRoom() {}
    fun onLeavePartyRoom() {}
    fun applyRemoteSnapshot(snapshot: PartySnapshot)
    fun onPartyNotice(message: String, isError: Boolean = false) {}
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

/** 桌面端和 Android 共用 `jvmSharedMain` 里的 WebSocket 实现（ServerPartyService）。 */
interface PartyService {
    val state: StateFlow<PartyUiState>

    fun attach(playback: PartyPlayback)

    /** 创建需要口令的私人房间，返回可分享的地址。 */
    suspend fun host(port: Int, nickname: String, code: String): Result<String>

    suspend fun join(address: String, nickname: String, code: String, totp: String = ""): Result<Unit>

    /** 进入服务端启动时创建的公共房间；只需要昵称，不需要口令。 */
    suspend fun joinPublic(nickname: String): Result<Unit>

    fun leave()

    /** 把歌曲追加到房间待播放队列队尾（服务端生成唯一 itemId，不去重）。 */
    fun roomAddToTail(track: Track) {}

    /** 在当前播放曲目后立即插播此歌并切换播放（不清空原队列）。 */
    fun roomPlayNow(track: Track) {}

    /** 跳转到房间队列中的指定点歌实例。 */
    fun roomPlayItem(itemId: String) {}

    /** 房主专用：用整张歌单替换房间队列并从 startIndex 开播。 */
    fun roomReplaceQueue(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean? = null) {}

    /** 移除房间队列中的指定点歌实例（房主可删任意，成员可撤回自己点的歌）。 */
    fun roomRemoveItem(itemId: String) {}

    /** 房主专用：清空房间队列（upcomingOnly = true 时只清空当前曲之后的待播项）。 */
    fun roomClearQueue(upcomingOnly: Boolean = false) {}

    fun roomToggle(playing: Boolean, positionMs: Long) {}

    fun roomSeek(positionMs: Long) {}

    fun roomNext(fromItemId: String = "", auto: Boolean = false) {}

    fun roomPrevious() {}

    fun roomSetMode(repeat: RepeatMode? = null, shuffle: Boolean? = null) {}

    /** 主房主定时向服务端上报播放位置，用于全房漂移校准。 */
    fun roomHeartbeat(currentItemId: String, playing: Boolean, positionMs: Long) {}

    fun sendChat(text: String)

    /** 清空当前房间的客户端本地聊天记录（不影响服务端或其它房间）。 */
    fun clearChatHistory() {}

    /** 向整个房间触发一个互动动作（走通用 `plugin` 通道，服务端无需针对互动写死逻辑）。 */
    fun sendRoomInteraction(actionId: String) {}

    /** 发送一条通用插件消息（面向后续所有新插件，服务端无需改动即可中继或交由同名服务端插件处理）。 */
    fun sendPluginMessage(pluginId: String, action: String, dataJson: String = "{}") {}

    fun setAllowGuestControl(allow: Boolean)

    /** 房主是否允许成员把歌曲加入待播放队列。 */
    fun setAllowGuestAddToQueue(allow: Boolean) {}

    /** 房主是否允许成员直接点播/插播切歌；关闭时成员点击歌曲会自动加入待播队尾。 */
    fun setAllowGuestPlayNow(allow: Boolean) {}

    /** 房间服务器地址（`ws://host:port` 或 `wss://`）。 */
    fun updateServerConfig(url: String) {}

    /** 注入歌曲元信息解析器：房间消息只带歌曲身份，展示信息由这里补。 */
    fun setTrackResolver(resolver: PartyTrackResolver) {}

    /** 设置页的「测试连接」：请求服务器的 `/health`。 */
    suspend fun testConnection(): Result<String>

    /** 清除上一次断线留下的错误提示（服务器恢复可用时调用）。 */
    fun clearError() {}

    /** 公告图片懒加载：客户端真正要显示某张图时才按哈希下载。 */
    fun ensureNoticeImage(hash: String) {}
}
