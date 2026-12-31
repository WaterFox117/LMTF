package app.listentogether.core.party

import app.listentogether.core.RepeatMode
import app.listentogether.core.Track
import kotlinx.serialization.Serializable

/**
 * 房间同步协议数据结构（服务端权威队列 + 仅传歌曲身份）。
 *
 * 同步原则：**只传歌曲身份，不传展示信息**。`source / id / mediaId` 是播放必需字段；
 * 歌名、歌手、封面、专辑等能按 id 查到的字段一律不进消息，由接收端查 `TrackMetaCache`
 * 或回源平台详情接口。
 */
@Serializable
data class TrackRef(
    val source: String = "",
    val id: String = "",
    val mediaId: String = "",
)

fun Track.toRef(): TrackRef = TrackRef(source.name, id, mediaId)

/** 服务端下发的单条点歌实例。 */
@Serializable
data class CloudQueueItem(
    val itemId: String = "",
    val source: String = "",
    val id: String = "",
    val mediaId: String = "",
    val addedById: String = "",
    val addedByName: String = "",
    val addedAt: Long = 0L,
) {
    fun toTrackRef(): TrackRef = TrackRef(source = source, id = id, mediaId = mediaId)
}

/** 服务端下发的房间播放游标与状态。 */
@Serializable
data class CloudPlaybackState(
    val currentItemId: String = "",
    val playSeq: Long = 0L,
    val playing: Boolean = false,
    val pos: Long = 0L,
    val at: Long = 0L,
    val repeat: String = "ALL",
    val shuffle: Boolean = false,
    val queueRev: Int = 0,
) {
    fun repeatMode(): RepeatMode = runCatching { RepeatMode.valueOf(repeat.uppercase()) }.getOrDefault(RepeatMode.ALL)
}
