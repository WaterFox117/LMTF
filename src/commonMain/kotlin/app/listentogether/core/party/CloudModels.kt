package app.listentogether.core.party

import app.listentogether.core.MusicSource
import app.listentogether.core.Track
import app.listentogether.core.TrackMetaCache
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Firebase Realtime Database 的房间结构。
 *
 * 字段与 DangoMusic 的数据库规则严格对齐（规则里 `$other: { ".validate": false }`），
 * 所以不要往 state / req 里塞规则没有的自定义字段，否则会被拒绝（HTTP 401 Permission denied）。
 *
 * 同步原则：**只传身份，不传展示信息**。source / id / mediaId 是播放必需且无法由 id 推导的；
 * 歌名、歌手、封面、专辑等能按 id 查到的字段一律不进数据库，由接收端查 [TrackMetaCache]，
 * 缓存没有时再回源一次详情接口。
 */
@Serializable
data class CloudRoom(
    val host: String = "",
    val hostName: String = "",
    val protocol: Int = 1,
    val memberControl: Boolean = true,
    val addControl: Boolean = true,
    val createdAt: Long = 0L,
    val members: Map<String, CloudMember> = emptyMap(),
    val state: CloudState? = null,
    val req: CloudRequest? = null,
)

@Serializable
data class CloudMember(
    val name: String = "",
    val lastSeen: Long = 0L,
)

/**
 * 云房间里传输的最小歌曲身份。
 * mediaId 是 QQ 取流必需的 media_mid；网易云只用 id。
 */
@Serializable
data class TrackRef(
    val source: String = "",
    val id: String = "",
    val mediaId: String = "",
)

fun Track.toRef(): TrackRef = TrackRef(source.name, id, mediaId)

/** 队列压缩格式：一行一首 `NETEASE|1320625268|`，1000 首约 25KB。 */
fun encodeTrackRefs(tracks: List<Track>): String =
    tracks.joinToString("\n") { "${it.source.name}|${it.id}|${it.mediaId}" }

data class DecodedQueue(
    val refs: List<TrackRef> = emptyList(),
    /** 旧版本发的是完整 Track JSON，这里保留元信息用于写缓存和向后兼容。 */
    val legacy: List<Track> = emptyList(),
)

/** 解析 queue / req.tracks：既接受新的 `source|id|mediaId` 行格式，也兼容旧的 Track JSON 数组。 */
fun decodeTrackRefs(raw: String): DecodedQueue {
    val text = raw.trim()
    if (text.isEmpty()) return DecodedQueue()
    if (text.startsWith("[")) {
        val list = runCatching {
            Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
                .decodeFromString(ListSerializer(Track.serializer()), text)
        }.getOrDefault(emptyList())
        return DecodedQueue(list.map { it.toRef() }, list)
    }
    val refs = text.lineSequence().mapNotNull { line ->
        val parts = line.split('|')
        if (parts.size < 2 || parts[1].isBlank()) return@mapNotNull null
        TrackRef(parts[0].trim(), parts[1].trim(), parts.getOrElse(2) { "" }.trim())
    }.toList()
    return DecodedQueue(refs)
}

/** state 节点：当前这一首 + 播放位置/状态，只有身份字段，元信息由接收端回查。 */
@Serializable
data class CloudState(
    val trackId: Long = 0,
    val source: String = "",
    val nativeId: String = "",
    val mediaId: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val albumId: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val name: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val artists: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val cover: String = "",
    val duration: Long = 0,
    val pos: Long = 0,
    val playing: Boolean = false,
    val at: Long = 0,
    /** 队列版本号：房主改队列时自增，访客据此决定要不要拉 queue 节点。 */
    val queueRev: Int? = null,
)

/** req 节点：全房间共用一个请求位，`by` 标明发起人。注意规则里没有 playing 字段。 */
@Serializable
data class CloudRequest(
    val id: String = "",
    val by: String = "",
    val byName: String = "",
    val op: String = "",
    val trackId: Long = 0,
    val source: String = "",
    val nativeId: String = "",
    val mediaId: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val albumId: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val name: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val artists: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val cover: String = "",
    val duration: Long = 0,
    val pos: Long = 0,
    val at: Long = 0,
    /** 队列的身份列表（`source|id|mediaId` 行格式），只有“播放全部/加队列”时才带。 */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val tracks: String = "",
)

@Serializable
data class CloudChat(
    val from: String = "",
    val text: String = "",
    val at: Long = 0L,
)

private fun Track.numericId(): Long = id.toLongOrNull() ?: 0L

private fun sourceOf(raw: String): MusicSource =
    runCatching { MusicSource.valueOf(raw) }.getOrDefault(MusicSource.NETEASE)

private fun stubTrack(source: MusicSource, id: String, mediaId: String, durationMs: Long): Track =
    Track(source = source, id = id, name = "", artists = "", durationMs = durationMs, mediaId = mediaId)

/** 旧版本/旧数据里可能自带元信息；有就先用上并写缓存，没有才回查。 */
private fun embeddedTrack(
    source: MusicSource,
    id: String,
    name: String,
    artists: String,
    cover: String,
    duration: Long,
    mediaId: String,
): Track? {
    if (id.isBlank() || (name.isBlank() && cover.isBlank())) return null
    return Track(
        source = source,
        id = id,
        name = name,
        artists = artists,
        coverUrl = cover,
        durationMs = duration,
        mediaId = mediaId,
    )
}

suspend fun CloudState.toSnapshot(resolve: suspend (MusicSource, String, String) -> Track?): PartySnapshot {
    val musicSource = sourceOf(source)
    val id = nativeId.ifBlank { trackId.takeIf { it > 0 }?.toString().orEmpty() }
    val embedded = embeddedTrack(musicSource, id, name, artists, cover, duration, mediaId)
        ?.also { TrackMetaCache.remember(it) }
    val track = when {
        embedded != null -> embedded
        id.isBlank() -> null
        else -> resolve(musicSource, id, mediaId) ?: stubTrack(musicSource, id, mediaId, duration)
    }
    return PartySnapshot(
        track = track,
        positionMs = pos,
        playing = playing,
        queue = listOfNotNull(track),
        atEpochMs = at,
    )
}

fun PartySnapshot.toCloudState(): CloudState {
    val t = track
    return CloudState(
        trackId = t?.numericId() ?: 0L,
        source = t?.source?.name.orEmpty(),
        nativeId = t?.id.orEmpty(),
        mediaId = t?.mediaId.orEmpty(),
        duration = t?.durationMs ?: 0L,
        pos = positionMs,
        playing = playing,
        at = atEpochMs,
    )
}

/** 把玩家命令编码成规则允许的 op 字符串（没有 playing 字段可用）。 */
fun PartyCommand.toCloudRequest(id: String, by: String, byName: String, now: Long): CloudRequest {
    val t = track
    val opName = when (kind) {
        PartyCommandKind.PLAY_TRACK -> "PLAY_TRACK"
        PartyCommandKind.ADD_TRACK -> "ADD_TRACK"
        PartyCommandKind.TOGGLE -> if (playing) "RESUME" else "PAUSE"
        PartyCommandKind.SEEK -> "SEEK"
        PartyCommandKind.NEXT -> "NEXT"
        PartyCommandKind.PREV -> "PREV"
    }
    return CloudRequest(
        id = id,
        by = by,
        byName = byName,
        op = opName,
        trackId = t?.numericId() ?: 0L,
        source = t?.source?.name.orEmpty(),
        nativeId = t?.id.orEmpty(),
        mediaId = t?.mediaId.orEmpty(),
        duration = t?.durationMs ?: 0L,
        pos = positionMs,
        at = now,
        tracks = if (queue.isEmpty()) "" else encodeTrackRefs(queue),
    )
}

suspend fun CloudRequest.toCommand(
    resolveOne: suspend (MusicSource, String, String) -> Track?,
    resolveQueue: suspend (List<TrackRef>) -> List<Track>,
): PartyCommand {
    val kind = when (op) {
        "PLAY_TRACK" -> PartyCommandKind.PLAY_TRACK
        "ADD_TRACK" -> PartyCommandKind.ADD_TRACK
        "RESUME", "PAUSE", "TOGGLE" -> PartyCommandKind.TOGGLE
        "SEEK" -> PartyCommandKind.SEEK
        "NEXT" -> PartyCommandKind.NEXT
        "PREV" -> PartyCommandKind.PREV
        else -> PartyCommandKind.TOGGLE
    }
    val musicSource = sourceOf(source)
    val id = nativeId.ifBlank { trackId.takeIf { it > 0 }?.toString().orEmpty() }
    val embedded = embeddedTrack(musicSource, id, name, artists, cover, duration, mediaId)
        ?.also { TrackMetaCache.remember(it) }
    val track = when {
        embedded != null -> embedded
        id.isBlank() -> null
        else -> resolveOne(musicSource, id, mediaId) ?: stubTrack(musicSource, id, mediaId, duration)
    }
    val decoded = decodeTrackRefs(tracks)
    decoded.legacy.forEach { TrackMetaCache.remember(it) }
    var queue = if (decoded.refs.isEmpty()) emptyList() else resolveQueue(decoded.refs)
    queue = when {
        queue.isEmpty() -> listOfNotNull(track)
        track != null && queue.none { it.key == track.key } -> listOf(track) + queue
        else -> queue
    }
    return PartyCommand(
        kind = kind,
        track = track,
        queue = queue,
        positionMs = pos,
        playing = op != "PAUSE",
    )
}
