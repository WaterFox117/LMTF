package app.listentogether.core.party

import app.listentogether.core.MusicSource
import app.listentogether.core.Track
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Firebase Realtime Database 的房间结构。
 *
 * 字段与 DangoMusic 的数据库规则严格对齐（规则里 `$other: { ".validate": false }`），
 * 所以不要再往 state / req 里塞自定义字段，否则会被规则拒绝（HTTP 401 Permission denied）。
 */
@Serializable
data class CloudRoom(
    val host: String = "",
    val hostName: String = "",
    val protocol: Int = 1,
    val memberControl: Boolean = true,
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

/** state 节点：只有当前这一首，没有队列（队列只能通过 req.tracks 传）。 */
@Serializable
data class CloudState(
    val trackId: Long = 0,
    val source: String = "",
    val nativeId: String = "",
    val mediaId: String = "",
    val albumId: String = "",
    val name: String = "",
    val artists: String = "",
    val cover: String = "",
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
    val albumId: String = "",
    val name: String = "",
    val artists: String = "",
    val cover: String = "",
    val duration: Long = 0,
    val pos: Long = 0,
    val at: Long = 0,
    /** 队列的 JSON 字符串（规则要求是 string）。 */
    val tracks: String = "",
)

@Serializable
data class CloudChat(
    val from: String = "",
    val text: String = "",
    val at: Long = 0L,
)

private val trackJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

private fun Track.numericId(): Long = id.toLongOrNull() ?: 0L

private fun cloudTrack(
    source: String,
    nativeId: String,
    trackId: Long,
    name: String,
    artists: String,
    cover: String,
    duration: Long,
    mediaId: String,
): Track? {
    if (nativeId.isBlank() && name.isBlank()) return null
    val musicSource = runCatching { MusicSource.valueOf(source) }.getOrDefault(MusicSource.NETEASE)
    return Track(
        source = musicSource,
        id = nativeId.ifBlank { trackId.toString() },
        name = name,
        artists = artists,
        album = "",
        coverUrl = cover,
        durationMs = duration,
        mediaId = mediaId,
    )
}

fun CloudState.toSnapshot(): PartySnapshot {
    val track = cloudTrack(source, nativeId, trackId, name, artists, cover, duration, mediaId)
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
        albumId = "",
        name = t?.name.orEmpty(),
        artists = t?.artists.orEmpty(),
        cover = t?.coverUrl.orEmpty(),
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
        PartyCommandKind.TOGGLE -> if (playing) "RESUME" else "PAUSE"
        PartyCommandKind.SEEK -> "SEEK"
        PartyCommandKind.NEXT -> "NEXT"
        PartyCommandKind.PREV -> "PREV"
    }
    val queueJson = if (queue.isEmpty()) "" else trackJson.encodeToString(ListSerializer(Track.serializer()), queue)
    return CloudRequest(
        id = id,
        by = by,
        byName = byName,
        op = opName,
        trackId = t?.numericId() ?: 0L,
        source = t?.source?.name.orEmpty(),
        nativeId = t?.id.orEmpty(),
        mediaId = t?.mediaId.orEmpty(),
        albumId = "",
        name = t?.name.orEmpty(),
        artists = t?.artists.orEmpty(),
        cover = t?.coverUrl.orEmpty(),
        duration = t?.durationMs ?: 0L,
        pos = positionMs,
        at = now,
        tracks = queueJson,
    )
}

fun CloudRequest.toCommand(): PartyCommand {
    val kind = when (op) {
        "PLAY_TRACK" -> PartyCommandKind.PLAY_TRACK
        "RESUME", "PAUSE", "TOGGLE" -> PartyCommandKind.TOGGLE
        "SEEK" -> PartyCommandKind.SEEK
        "NEXT" -> PartyCommandKind.NEXT
        "PREV" -> PartyCommandKind.PREV
        else -> PartyCommandKind.TOGGLE
    }
    val track = cloudTrack(source, nativeId, trackId, name, artists, cover, duration, mediaId)
    val queue = runCatching {
        if (tracks.isBlank()) emptyList()
        else trackJson.decodeFromString(ListSerializer(Track.serializer()), tracks)
    }.getOrDefault(emptyList())
    return PartyCommand(
        kind = kind,
        track = track,
        queue = if (queue.isEmpty()) listOfNotNull(track) else queue,
        positionMs = pos,
        playing = op != "PAUSE",
    )
}
