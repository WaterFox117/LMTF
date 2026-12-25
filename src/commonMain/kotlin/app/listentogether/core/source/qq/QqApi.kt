package app.listentogether.core.source.qq

import app.listentogether.core.Lyrics
import app.listentogether.core.MusicException
import app.listentogether.core.MusicSource
import app.listentogether.core.Playlist
import app.listentogether.core.Track
import app.listentogether.core.TrackMetaCache
import app.listentogether.core.lyrics.LyricsParser
import app.listentogether.core.net.CookieJar
import app.listentogether.core.net.Http
import app.listentogether.core.net.arr
import app.listentogether.core.net.int
import app.listentogether.core.net.long
import app.listentogether.core.net.obj
import app.listentogether.core.net.objects
import app.listentogether.core.net.str
import io.ktor.http.encodeURLParameter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * QQ 音乐 Web / 桌面端混合接口。
 *
 * 搜索、歌词、榜单可匿名；取播放地址需要登录 Cookie（uin + qqmusic_key）。
 * 登录方式：在设置里粘贴浏览器登录 y.qq.com 后的 Cookie。
 */
class QqApi(private val http: Http) {

    val cookies = CookieJar()
    private val guid: String = (1..10).map { ('0'..'9').random() }.joinToString("")

    var nickname: String = ""
        private set
    var avatarUrl: String = ""
        private set

    val loggedIn: Boolean get() = uin().isNotBlank() && key().isNotBlank()

    fun setCookie(raw: String) {
        // 必须整体替换：否则退出时传入空串不会清掉旧 Cookie，登录新账号也会残留旧字段。
        cookies.replace(raw)
        if (!loggedIn) {
            nickname = ""
            avatarUrl = ""
        }
    }

    fun cookieExport(): String = cookies.export()

    private fun uin(): String {
        val raw = cookies.value("uin") ?: cookies.value("wxuin") ?: return ""
        return raw.removePrefix("o").filter { it.isDigit() }
    }

    private fun key(): String =
        cookies.value("qqmusic_key") ?: cookies.value("qm_keyst") ?: ""

    private fun gtk(): String {
        var hash = 5381
        key().forEach { hash += (hash shl 5) + it.code }
        return (hash and 0x7fffffff).toString()
    }

    private fun headers(): Map<String, String> = mapOf(
        "Referer" to "https://y.qq.com/",
        "Accept" to "application/json",
        "Cookie" to cookies.header(),
    )

    // ---------------------------------------------------------------- 搜索

    suspend fun search(keyword: String, limit: Int = 40): List<Track> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        val text = http.getText(
            "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?ct=24&qqmusic_ver=1298" +
                "&remoteplace=txt.yqq.song&t=0&aggr=1&cr=1&catZhida=1&lossless=0&flag_qc=0" +
                "&p=1&n=$limit&w=${q.encodeURLParameter()}&format=json",
            headers(),
        )
        val root = Json.parseToJsonElement(text).jsonObject
        val list = root.obj("data")?.obj("song")?.arr("list")?.objects().orEmpty()
        return list.mapNotNull { song ->
            val mid = song.str("songmid")
            if (mid.isBlank()) return@mapNotNull null
            val singers = song.arr("singer")?.objects()?.mapNotNull { it.str("name") }.orEmpty()
            Track(
                source = MusicSource.QQ,
                id = mid,
                mediaId = song.str("strMediaMid").ifBlank { song.str("media_mid") },
                name = song.str("songname").ifBlank { song.str("title") },
                artists = singers.joinToString(" / ").ifEmpty { "未知歌手" },
                album = song.str("albumname"),
                coverUrl = cover(song.str("albummid")),
                durationMs = song.long("interval") * 1000L,
                fee = song.obj("pay")?.int("payplay") ?: 0,
                link = "https://y.qq.com/n/ryqq/songDetail/$mid",
            )
        }
    }

    suspend fun searchPlaylists(keyword: String, limit: Int = 20): List<Playlist> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        val payload = buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", 19)
                put("cv", 1859)
                put("uin", "0")
            })
            put("req_0", buildJsonObject {
                put("module", "music.search.SearchCgiService")
                put("method", "DoSearchForQQMusicDesktop")
                put("param", buildJsonObject {
                    put("num_per_page", limit)
                    put("page_num", 1)
                    put("query", q)
                    put("search_type", 3)
                })
            })
        }
        val text = runCatching {
            http.postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", payload.toString(), headers())
        }.getOrNull() ?: return emptyList()
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val list = root.obj("req_0")?.obj("data")?.obj("body")?.obj("songlist")?.arr("list")?.objects().orEmpty()
        return list.mapNotNull { p ->
            val id = p.str("dissid")
            if (id.isBlank()) return@mapNotNull null
            val cover = p.str("imgurl")
            Playlist(
                source = MusicSource.QQ,
                id = id,
                name = p.str("dissname"),
                coverUrl = if (cover.startsWith("http://")) "https://" + cover.removePrefix("http://") else cover,
                trackCount = p.int("song_count"),
                creator = p.obj("creator")?.str("name").orEmpty(),
                description = p.str("introduction"),
            )
        }
    }

    private fun cover(albumMid: String): String =
        if (albumMid.isBlank()) "" else "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"

    // ---------------------------------------------------------------- 歌曲详情（云房间按 ID 回查）

    /**
     * 按 songmid 查一首歌的详情。
     *
     * 云房间里只传身份，接收端缓存没有时用这个接口补歌名/歌手/封面。
     * 这个接口匿名可访问，不需要 Cookie。
     */
    suspend fun songDetail(mid: String, mediaId: String = ""): Track? {
        if (mid.isBlank()) return null
        val text = runCatching {
            http.getText(
                "https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg?songmid=${mid.encodeURLParameter()}&format=json&platform=yqq",
                headers(),
            )
        }.getOrNull() ?: return null
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val data = root.arr("data")?.objects()?.firstOrNull() ?: return null
        val name = data.str("name").ifBlank { data.str("title") }
        if (name.isBlank()) return null
        val album = data.obj("album")
        val singers = data.arr("singer")?.objects()?.mapNotNull { it.str("name") }.orEmpty()
        val track = Track(
            source = MusicSource.QQ,
            id = mid,
            mediaId = mediaId.ifBlank { data.obj("file")?.str("media_mid").orEmpty() },
            name = name,
            artists = singers.joinToString(" / ").ifEmpty { "未知歌手" },
            album = album?.str("name").orEmpty(),
            coverUrl = cover(album?.str("mid").orEmpty()),
            durationMs = data.long("interval") * 1000L,
            link = "https://y.qq.com/n/ryqq/songDetail/$mid",
        )
        TrackMetaCache.remember(track)
        return track
    }

    // ---------------------------------------------------------------- 播放地址

    suspend fun songUrl(track: Track): String {
        val mid = track.id
        if (mid.isBlank()) throw MusicException("QQ 音乐歌曲 ID 缺失。")
        var media = track.mediaId
        if (media.isBlank()) media = resolveMediaMid(mid).orEmpty()
        if (media.isBlank()) throw MusicException("QQ 音乐没有返回歌曲文件信息，请换一个版本试试。")

        val desktop = runCatching { requestDesktopVkey(mid, media) }.getOrNull()
        desktop?.let { return it }
        // 兼容旧 Web 接口
        val web = runCatching { requestWebVkey(mid) }.getOrNull()
        web?.let { return it }

        if (!loggedIn) {
            throw MusicException("QQ 音乐需要登录后才能取流。请在设置里粘贴 y.qq.com 的登录 Cookie。")
        }
        throw MusicException("QQ 音乐没有返回可播放的 MP3（可能需要会员，或该歌曲已下架）。")
    }

    private suspend fun requestDesktopVkey(mid: String, media: String): String? {
        val uin = uin().ifBlank { "0" }
        val comm = buildJsonObject {
            put("ct", 19)
            put("cv", 2201)
            put("uin", uin)
            if (loggedIn) {
                put("authst", key())
                put("g_tk", gtk())
            }
        }
        val filenames = buildJsonArray {
            add(JsonPrimitive("M800$media.mp3"))
            add(JsonPrimitive("M500$media.mp3"))
        }
        val songmids = buildJsonArray {
            add(JsonPrimitive(mid))
            add(JsonPrimitive(mid))
        }
        val songtypes = buildJsonArray {
            add(JsonPrimitive(0))
            add(JsonPrimitive(0))
        }
        val param = buildJsonObject {
            put("guid", guid)
            put("uin", uin)
            put("ctx", 0)
            put("filename", filenames)
            put("songmid", songmids)
            put("songtype", songtypes)
        }
        val req = buildJsonObject {
            put("comm", comm)
            put("req_0", buildJsonObject {
                put("module", "music.vkey.GetVkey")
                put("method", "UrlGetVkey")
                put("param", param)
            })
        }
        val text = http.postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", req.toString(), headers())
        return parseVkey(text)
    }

    private suspend fun requestWebVkey(mid: String): String? {
        val uin = uin().ifBlank { "0" }
        val param = buildJsonObject {
            put("guid", guid)
            put("songmid", buildJsonArray { add(JsonPrimitive(mid)) })
            put("songtype", buildJsonArray { add(JsonPrimitive(0)) })
            put("uin", uin)
            put("loginflag", 1)
            put("platform", "20")
        }
        val req = buildJsonObject {
            put("comm", buildJsonObject {
                put("uin", uin)
                put("format", "json")
                put("ct", 24)
                put("cv", 0)
                if (loggedIn) {
                    put("authst", key())
                    put("g_tk", gtk())
                }
            })
            put("req_0", buildJsonObject {
                put("module", "vkey.GetVkeyServer")
                put("method", "CgiGetVkey")
                put("param", param)
            })
        }
        val text = http.postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", req.toString(), headers())
        return parseVkey(text)
    }

    private fun parseVkey(text: String): String? {
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val data = root.obj("req_0")?.obj("data") ?: return null
        val hosts = data.arr("sip")?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        for (item in data.arr("midurlinfo")?.objects().orEmpty()) {
            val purl = item.str("purl")
            if (purl.isBlank()) continue
            val path = purl.substringBefore('?').lowercase()
            if (!path.endsWith(".mp3")) continue
            if (purl.startsWith("http://") || purl.startsWith("https://")) return purl
            val host = hosts.firstOrNull { it.startsWith("https://") }
                ?: hosts.firstOrNull()
                ?: "https://isure.stream.qqmusic.qq.com/"
            return host.trimEnd('/') + "/" + purl.trimStart('/')
        }
        return null
    }

    private suspend fun resolveMediaMid(mid: String): String? {
        val req = buildJsonObject {
            put("comm", buildJsonObject { put("ct", 24); put("cv", 0) })
            put("req_0", buildJsonObject {
                put("module", "music.pf_song_detail_svr")
                put("method", "get_song_detail_yqq")
                put("param", buildJsonObject { put("song_mid", mid) })
            })
        }
        return runCatching {
            val text = http.postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", req.toString(), headers())
            val root = Json.parseToJsonElement(text).jsonObject
            root.obj("req_0")?.obj("data")?.obj("track_info")?.obj("file")?.str("media_mid")
        }.getOrNull()
    }

    // ---------------------------------------------------------------- 歌词

    suspend fun lyrics(track: Track): Lyrics {
        val text = runCatching {
            http.getText(
                "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${track.id}" +
                    "&format=json&nobase64=1&g_tk=5381",
                headers() + ("Referer" to "https://y.qq.com/portal/player.html"),
            )
        }.getOrElse { return Lyrics(emptyList(), synced = false) }
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return Lyrics(emptyList(), synced = false)
        val lrc = decodeEntities(root.str("lyric"))
        val trans = decodeEntities(root.str("trans"))
        return LyricsParser.parse(lrc, trans, null)
    }

    private fun decodeEntities(text: String): String {
        if (text.isBlank()) return ""
        return text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#58;", ":")
            .replace("&#40;", "(")
            .replace("&#41;", ")")
            .replace("&#91;", "[")
            .replace("&#93;", "]")
            .replace("&nbsp;", " ")
    }

    // ---------------------------------------------------------------- 榜单 / 歌单

    suspend fun toplists(): List<Playlist> = listOf(
        Playlist(MusicSource.QQ, "top:26", "QQ 热歌榜", trackCount = 100, creator = "QQ 音乐"),
        Playlist(MusicSource.QQ, "top:4", "QQ 新歌榜", trackCount = 100, creator = "QQ 音乐"),
        Playlist(MusicSource.QQ, "top:62", "QQ 飙升榜", trackCount = 100, creator = "QQ 音乐"),
    )

    suspend fun topTracks(topId: String): List<Track> {
        val text = http.getText(
            "https://c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg?topid=$topId&format=json" +
                "&page=detail&tpl=3&type=top&g_tk=5381",
            headers() + ("Referer" to "https://y.qq.com/n/ryqq/toplist/$topId"),
        )
        val root = Json.parseToJsonElement(text).jsonObject
        return root.arr("songlist")?.objects()?.mapNotNull { row ->
            val data = row.obj("data") ?: return@mapNotNull null
            val mid = data.str("songmid")
            if (mid.isBlank()) return@mapNotNull null
            val singers = data.arr("singer")?.objects()?.mapNotNull { it.str("name") }.orEmpty()
            Track(
                source = MusicSource.QQ,
                id = mid,
                mediaId = data.str("strMediaMid").ifBlank { data.str("media_mid") },
                name = data.str("songname").ifBlank { data.str("title") },
                artists = singers.joinToString(" / ").ifEmpty { "未知歌手" },
                album = data.str("albumname"),
                coverUrl = cover(data.str("albummid")),
                durationMs = data.long("interval") * 1000L,
                fee = data.obj("pay")?.int("payplay") ?: 0,
                link = "https://y.qq.com/n/ryqq/songDetail/$mid",
            )
        }.orEmpty()
    }

    suspend fun playlistTracks(playlistId: String): List<Track> {
        if (playlistId.startsWith("top:")) return topTracks(playlistId.removePrefix("top:"))
        val text = http.getText(
            "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1" +
                "&onlysong=0&disstid=$playlistId&format=json&g_tk=5381",
            headers() + ("Referer" to "https://y.qq.com/n/ryqq/playlist/$playlistId"),
        )
        val root = Json.parseToJsonElement(text).jsonObject
        val cd = root.arr("cdlist")?.objects()?.firstOrNull() ?: return emptyList()
        return cd.arr("songlist")?.objects()?.mapNotNull { song ->
            val mid = song.str("songmid")
            if (mid.isBlank()) return@mapNotNull null
            val singers = song.arr("singer")?.objects()?.mapNotNull { it.str("name") }.orEmpty()
            Track(
                source = MusicSource.QQ,
                id = mid,
                mediaId = song.str("strMediaMid").ifBlank { song.str("media_mid") },
                name = song.str("songname"),
                artists = singers.joinToString(" / ").ifEmpty { "未知歌手" },
                album = song.str("albumname"),
                coverUrl = cover(song.str("albummid")),
                durationMs = song.long("interval") * 1000L,
                fee = song.obj("pay")?.int("payplay") ?: 0,
                link = "https://y.qq.com/n/ryqq/songDetail/$mid",
            )
        }.orEmpty()
    }
}
