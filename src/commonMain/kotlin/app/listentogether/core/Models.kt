package app.listentogether.core

import kotlinx.serialization.Serializable

/** 音乐平台。 */
@Serializable
enum class MusicSource(val label: String, val shortLabel: String) {
    NETEASE("网易云音乐", "网易云"),
    QQ("QQ 音乐", "QQ"),
}

/** 一首歌的元数据。播放地址不在这里，由各平台实时解析。 */
@Serializable
data class Track(
    val source: MusicSource,
    val id: String,
    val name: String,
    val artists: String,
    val album: String = "",
    val coverUrl: String = "",
    val durationMs: Long = 0L,
    /** 平台付费标记：0 免费，1 会员，8 低码率免费等，仅用于界面提示。 */
    val fee: Int = 0,
    /** QQ 音乐需要 media_mid 才能取流。 */
    val mediaId: String = "",
    /** 原始链接，用于打开网页版。 */
    val link: String = "",
) {
    val key: String get() = "${source.name}:$id"
    val durationText: String get() = formatDuration(durationMs)
}

/**
 * 播放队列中的一条「点歌实例」。
 * 每次入队分配唯一 [itemId]，不去重，允许同一首歌连续排播。
 */
@Serializable
data class QueueItem(
    val itemId: String,
    val track: Track,
    val addedById: String = "",
    val addedByName: String = "",
    val addedAt: Long = 0L,
)

@Serializable
data class Playlist(
    val source: MusicSource,
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val trackCount: Int = 0,
    val creator: String = "",
    val description: String = "",
)

data class Artist(
    val source: MusicSource,
    val id: String,
    val name: String,
    val avatarUrl: String = "",
)

enum class RepeatMode { OFF, ALL, ONE }

/** 某个平台上这首歌实际能拿到的音质档位。 */
data class QualityInfo(
    val key: String,
    val label: String,
    /** MP3 的码率；FLAC 时为 0。 */
    val br: Int = 0,
    /** "mp3" / "flac"。 */
    val format: String = "mp3",
    /** FLAC 的采样率，例如 44100 / 96000；MP3 时为 0。 */
    val sampleRate: Int = 0,
)

data class PlayerState(
    val current: Track? = null,
    val currentItemId: String = "",
    val queue: List<QueueItem> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val buffering: Boolean = false,
    val bufferProgress: Float = 0f,
    val error: String? = null,
    val lyrics: Lyrics? = null,
    val lyricsLoading: Boolean = false,
    val volume: Float = 0.8f,
    val repeat: RepeatMode = RepeatMode.ALL,
    val shuffle: Boolean = false,
    val partyControlled: Boolean = false,
    /** 当前这首先用的音质档位。 */
    val quality: String = "exhigh",
    /** 当前这首歌实际可选的音质（探测后填充，切换播放页菜单用）。 */
    val qualityOptions: List<QualityInfo> = emptyList(),
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String = "",
    val words: List<LyricWord> = emptyList(),
)

data class LyricWord(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class Lyrics(
    val lines: List<LyricLine>,
    val synced: Boolean = true,
) {
    /** 当前时间对应的行；没有歌词时返回 -1。 */
    fun indexAt(positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var low = 0
        var high = lines.size - 1
        var ans = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs + 80L) {
                ans = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return ans
    }
}

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val total = ms / 1000L
    val m = total / 60L
    val s = total % 60L
    return if (m >= 60) {
        val h = m / 60
        val mm = m % 60
        "%d:%02d:%02d".format(h, mm, s)
    } else {
        "%02d:%02d".format(m, s)
    }
}

fun shorten(text: String, max: Int): String =
    if (text.length <= max) text else text.take(max - 1) + "…"

class MusicException(message: String, cause: Throwable? = null) : Exception(message, cause)
