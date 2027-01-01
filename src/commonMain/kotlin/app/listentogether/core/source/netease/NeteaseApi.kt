package app.listentogether.core.source.netease

import androidx.compose.ui.graphics.ImageBitmap
import app.listentogether.core.Log
import app.listentogether.core.Lyrics
import app.listentogether.core.MusicException
import app.listentogether.core.MusicSource
import app.listentogether.core.Playlist
import app.listentogether.core.QualityInfo
import app.listentogether.core.Track
import app.listentogether.core.TrackMetaCache
import app.listentogether.core.lyrics.LyricsParser
import app.listentogether.core.net.CookieJar
import app.listentogether.core.net.Http
import app.listentogether.core.net.arr
import app.listentogether.core.net.bool
import app.listentogether.core.net.int
import app.listentogether.core.net.long
import app.listentogether.core.net.obj
import app.listentogether.core.net.objects
import app.listentogether.core.net.str
import app.listentogether.core.platform.Platform
import app.listentogether.core.platform.QrRenderer
import app.listentogether.core.platform.neteaseEapiEncode
import app.listentogether.core.platform.neteaseWeapiEncode
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonPrimitive

/**
 * 网易云音乐 Web 接口。
 *
 * 说明：搜索、歌词、歌单可以匿名访问；真正取播放地址需要登录（MUSIC_U Cookie）。
 * 登录方式：网易云音乐 App 扫码。
 */
class NeteaseApi(private val http: Http) {

    val cookies = CookieJar()

    @Volatile
    var nickname: String = ""
        private set
    @Volatile
    var avatarUrl: String = ""
        private set
    @Volatile
    var userId: Long = 0L
        private set

    val loggedIn: Boolean get() = !cookies.value("MUSIC_U").isNullOrBlank()

    /** 稳定的账号缓存键（仅存哈希，不落明文 Cookie），用于区分不同网易云账号的本地歌单缓存。 */
    fun accountCacheKey(): String {
        val musicU = cookies.value("MUSIC_U")?.trim().orEmpty()
        if (musicU.isBlank()) return ""
        return "netease:${app.listentogether.core.UserPlaylistsCache.accountHash(musicU)}"
    }

    fun setCookie(raw: String) {
        // 必须整体替换：否则退出时传入空串不会清掉旧 Cookie，登录新账号也会残留旧字段。
        cookies.replace(raw)
        if (!loggedIn) {
            userId = 0L
            nickname = ""
            avatarUrl = ""
        }
    }

    fun cookieExport(): String = cookies.export()

    private fun headers(): Map<String, String> = mapOf(
        "Referer" to "https://music.163.com/",
        "Accept" to "application/json",
        "Cookie" to cookies.header("os=pc; appver=2.10.13"),
    )

    // ---------------------------------------------------------------- 搜索

    suspend fun search(keyword: String, limit: Int = 40): List<Track> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        // 新接口信息更全（带封面、时长）。失败再退回老接口。
        val cloud = runCatching {
            val text = http.getText(
                "https://music.163.com/api/cloudsearch/pc?s=${q.encodeURLParameter()}&type=1&offset=0&limit=$limit",
                headers(),
            )
            parseSearch(Json.parseToJsonElement(text).jsonObject)
        }.getOrNull()
        if (!cloud.isNullOrEmpty()) return cloud

        val old = runCatching {
            val text = http.getText(
                "https://music.163.com/api/search/get/web?s=${q.encodeURLParameter()}&type=1&offset=0&limit=$limit",
                headers(),
            )
            parseSearch(Json.parseToJsonElement(text).jsonObject)
        }.getOrNull()
        return old.orEmpty()
    }

    private fun parseSearch(root: kotlinx.serialization.json.JsonObject): List<Track> {
        val result = root.obj("result") ?: return emptyList()
        val songs = result.arr("songs")?.objects() ?: return emptyList()
        return songs.mapNotNull { song ->
            val id = song.long("id")
            if (id <= 0) return@mapNotNull null
            val ar = song.arr("ar")?.objects()?.mapNotNull { it.str("name") }
                ?: song.arr("artists")?.objects()?.mapNotNull { it.str("name") }
                ?: emptyList()
            val album = song.obj("al") ?: song.obj("album")
            val cover = album?.str("picUrl").orEmpty()
            Track(
                source = MusicSource.NETEASE,
                id = id.toString(),
                name = song.str("name"),
                artists = ar.joinToString(" / ").ifEmpty { "未知歌手" },
                album = album?.str("name").orEmpty(),
                coverUrl = cover,
                durationMs = song.long("dt").takeIf { it > 0 } ?: song.long("duration"),
                fee = song.int("fee"),
                link = "https://music.163.com/song?id=$id",
            )
        }
    }

    // ---------------------------------------------------------------- 歌曲详情（云房间按 ID 回查）

    /**
     * 按 ID 批量查歌曲详情。
     *
     * 云房间只传身份（source/id/mediaId），歌名、歌手、封面这些展示信息由接收端查本地缓存，
     * 缓存没有时用这个接口补一次；老接口一次可以带多个 id，匿名也能访问。
     */
    suspend fun songDetails(ids: List<String>): List<Track> {
        val clean = ids.map { it.trim() }
            .filter { it.isNotEmpty() && it.all(Char::isDigit) }
            .distinct()
        if (clean.isEmpty()) return emptyList()
        val text = runCatching {
            http.getText("https://music.163.com/api/song/detail?ids=[${clean.joinToString(",")}]", headers())
        }.getOrNull() ?: return emptyList()
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val songs = root.arr("songs")?.objects() ?: return emptyList()
        val tracks = songs.mapNotNull { parseDetail(it) }
        TrackMetaCache.rememberAll(tracks)
        return tracks
    }

    suspend fun songDetail(id: String): Track? = songDetails(listOf(id)).firstOrNull()

    private fun parseDetail(song: kotlinx.serialization.json.JsonObject): Track? {
        val id = song.long("id")
        if (id <= 0) return null
        val artists = song.arr("artists")?.objects()?.mapNotNull { it.str("name") }
            ?: song.arr("ar")?.objects()?.mapNotNull { it.str("name") }
            ?: emptyList()
        val album = song.obj("album") ?: song.obj("al")
        val name = song.str("name")
        if (name.isBlank()) return null
        return Track(
            source = MusicSource.NETEASE,
            id = id.toString(),
            name = name,
            artists = artists.joinToString(" / ").ifEmpty { "未知歌手" },
            album = album?.str("name").orEmpty(),
            coverUrl = album?.str("picUrl").orEmpty(),
            durationMs = song.long("duration").takeIf { it > 0 } ?: song.long("dt"),
            fee = song.int("fee"),
            link = "https://music.163.com/song?id=$id",
        )
    }

    // ---------------------------------------------------------------- 播放地址

    /**
     * 依次尝试目标音质与降级档位，MP3 和 FLAC 都接受（播放端按文件头自动选解码器）。
     * `freeTrialInfo` 非空表示平台只给了试听片段。
     */
    suspend fun songUrl(track: Track, quality: String = "exhigh"): String = resolve(track, quality).url

    suspend fun resolve(track: Track, quality: String = "exhigh"): ResolvedUrl {
        if (!loggedIn) {
            throw MusicException("网易云需要登录后才能获取播放地址，请先在设置里扫码登录。")
        }
        var lastCode = 0L
        var trialUrl: String? = null
        var trialFormat = "mp3"
        // 新版接口必须走 EAPI 加密，直接请求 /api 在已登录账号上经常拿不到 URL。
        for (level in levelsFor(quality)) {
            val result = eapi(track, level)
            if (result.url != null) {
                if (!result.trial) return ResolvedUrl(result.url, trial = false, format = result.format)
                if (trialUrl == null) {
                    trialUrl = result.url
                    trialFormat = result.format
                }
            }
            if (result.code != 0L) lastCode = result.code
        }

        // 兼容旧接口，部分账号/旧客户端仍然能从这里拿到地址。
        val csrf = cookies.value("__csrf").orEmpty()
        val form = "ids=${"[${track.id}]".encodeURLParameter()}&br=320000&csrf_token=$csrf"
        val legacy = try {
            http.postForm("https://music.163.com/api/song/enhance/player/url", form, headers())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val legacyUrl = parseSongUrl(legacy, track.id)
        if (legacyUrl != null && !legacyUrl.trial) {
            return ResolvedUrl(legacyUrl.url, trial = false, format = legacyUrl.format)
        }
        if (legacyUrl != null && trialUrl == null) trialUrl = legacyUrl.url

        if (trialUrl != null) {
            Log.i("netease.resolve 仅拿到试听片段 id=${track.id} level=$quality")
            return ResolvedUrl(trialUrl, trial = true, format = trialFormat)
        }

        // 最后兜底：官方外链（参考 DangoMusic 的回退链最后一环）。
        // 免费歌曲能正常播放；没版权的歌会被 302 到 music.163.com/404 的网页，
        // 所以这里先探一下 Content-Type，别把网页当音频交给播放器。
        val outer = "https://music.163.com/song/media/outer/url?id=${track.id}.mp3"
        val outerType = http.probeContentType(outer, headers()).orEmpty().lowercase()
        val playable = outerType.contains("audio") || outerType.contains("octet-stream") || outerType.contains("mpeg")
        Log.i("netease.resolve 降级外链 id=${track.id} lastCode=$lastCode type=$outerType playable=$playable")
        if (playable) return ResolvedUrl(outer, trial = true)
        throw MusicException("该歌曲暂无版权，暂时无法播放。")
    }

    /** 探测当前歌曲实际能拿到的档位（MP3 按 kbps、FLAC 按采样率），供音质切换菜单使用。 */
    suspend fun probeQualities(track: Track): List<QualityInfo> {
        if (!loggedIn) return emptyList()
        val found = LinkedHashMap<String, QualityInfo>()
        for (level in listOf("standard", "higher", "exhigh", "lossless", "hires")) {
            val result = eapi(track, level)
            if (result.url != null && !result.trial) {
                found[level] = QualityInfo(
                    key = level,
                    label = qualityLabel(level, result.br, result.format, result.sampleRate),
                    br = result.br,
                    format = result.format,
                    sampleRate = result.sampleRate,
                )
            }
        }
        // FLAC 排在 MP3 上面，同格式内按码率/采样率降序；同一档位重复的只留一个
        return found.values
            .distinctBy { it.label }
            .sortedWith(compareByDescending<QualityInfo> { it.format == "flac" }
                .thenByDescending { if (it.format == "flac") it.sampleRate else it.br })
    }

    /**
     * MP3 显示码率（320k），FLAC 显示采样率（44.1kHz / 48kHz / 96kHz）。
     */
    private fun qualityLabel(level: String, br: Int, format: String, sampleRate: Int): String {
        if (format == "flac") {
            val khz = if (sampleRate > 0) formatKhz(sampleRate) else "无损"
            return "无损 $khz"
        }
        val kbps = if (br > 0) "${br / 1000}k" else "MP3"
        return when (level.lowercase()) {
            "standard" -> "标准 $kbps"
            "higher" -> "较高 $kbps"
            else -> "极高 $kbps"
        }
    }

    private fun formatKhz(sampleRate: Int): String {
        val value = sampleRate / 1000.0
        return if (value % 1.0 == 0.0) "${value.toInt()}kHz" else String.format(java.util.Locale.US, "%.1fkHz", value)
    }

    private class EapiResult(
        val url: String?,
        val trial: Boolean,
        val br: Int,
        val format: String = "mp3",
        val sampleRate: Int = 0,
        val code: Long,
    )

    private fun encodeTypeFor(level: String): String = when (level.lowercase()) {
        "lossless", "hires", "jymaster" -> "flac"
        else -> "mp3"
    }

    private suspend fun eapi(track: Track, level: String): EapiResult {
        val payload = buildJsonObject {
            put("ids", "[${track.id}]")
            put("level", level)
            put("encodeType", encodeTypeFor(level))
            put(
                "header",
                buildJsonObject {
                    put("os", "pc")
                    put("appver", "2.10.13")
                    put("requestId", "${Platform.nowEpochMs()}_${Random.nextInt(1000)}")
                    listOf("MUSIC_U", "MUSIC_A", "__csrf").forEach { key ->
                        cookies.value(key)?.takeIf { it.isNotBlank() }?.let { value -> put(key, value) }
                    }
                },
            )
        }
        val params = neteaseEapiEncode("/api/song/enhance/player/url/v1", payload.toString())
        val text = try {
            http.postForm(
                "https://interface.music.163.com/eapi/song/enhance/player/url/v1",
                "params=${params.encodeURLParameter()}",
                headers(),
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("netease eapi 请求失败 level=$level", e)
            return EapiResult(null, false, 0, code = 0)
        }
        val parsed = parseSongUrl(text, track.id)
        return EapiResult(
            url = parsed?.url,
            trial = parsed?.trial ?: false,
            br = parsed?.br ?: 0,
            format = parsed?.format ?: "mp3",
            sampleRate = parsed?.sampleRate ?: 0,
            code = codeOf(text),
        )
    }

    private fun levelsFor(quality: String): List<String> = when (quality.lowercase()) {
        "standard" -> listOf("standard", "higher", "exhigh", "lossless")
        "higher" -> listOf("higher", "exhigh", "lossless", "standard")
        "lossless" -> listOf("lossless", "exhigh", "higher", "standard")
        "hires" -> listOf("hires", "lossless", "exhigh", "higher", "standard")
        else -> listOf("exhigh", "lossless", "higher", "standard")
    }

    private class ParsedSong(
        val url: String,
        val trial: Boolean,
        val br: Int,
        val format: String,
        val sampleRate: Int,
    )

    private fun parseSongUrl(text: String?, id: String): ParsedSong? {
        if (text.isNullOrBlank()) return null
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val row = root.arr("data")?.objects()?.firstOrNull { it.str("id") == id || it.long("id").toString() == id }
            ?: return null
        val url = row.str("url")
        if (url.isBlank()) return null
        val type = row.str("type").lowercase()
        val path = url.substringBefore('?').lowercase()
        val flac = type == "flac" || path.endsWith(".flac")
        val mp3 = type == "mp3" || path.endsWith(".mp3")
        if (!mp3 && !flac) return null
        return ParsedSong(
            url = url,
            trial = row.obj("freeTrialInfo") != null,
            br = row.int("br"),
            format = if (flac) "flac" else "mp3",
            sampleRate = row.int("sr"),
        )
    }

    private fun codeOf(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        return runCatching {
            Json.parseToJsonElement(text).jsonObject["code"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
        }.getOrDefault(0L)
    }

    // ---------------------------------------------------------------- 歌词

    suspend fun lyrics(track: Track): Lyrics {
        val text = runCatching {
            http.getText(
                "https://music.163.com/api/song/lyric?id=${track.id}&lv=-1&kv=-1&tv=-1",
                headers(),
            )
        }.getOrElse { return Lyrics(emptyList(), synced = false) }
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return Lyrics(emptyList(), synced = false)
        val lrc = root.obj("lrc")?.str("lyric")
        val tlyric = root.obj("tlyric")?.str("lyric")
        val yrc = root.obj("yrc")?.str("lyric")
        return LyricsParser.parse(lrc, tlyric, yrc)
    }

    // ---------------------------------------------------------------- 歌单

    suspend fun recommendPlaylists(limit: Int = 12): List<Playlist> {
        val text = http.getText("https://music.163.com/api/personalized/playlist?limit=$limit", headers())
        val root = Json.parseToJsonElement(text).jsonObject
        return root.arr("result")?.objects()?.mapNotNull { p ->
            val id = p.long("id")
            if (id <= 0) return@mapNotNull null
            Playlist(
                source = MusicSource.NETEASE,
                id = id.toString(),
                name = p.str("name"),
                coverUrl = p.str("picUrl"),
                trackCount = p.int("trackCount"),
                creator = p.obj("creator")?.str("nickname").orEmpty(),
            )
        }.orEmpty()
    }

    suspend fun toplists(): List<Playlist> {
        val text = http.getText("https://music.163.com/api/toplist", headers())
        val root = Json.parseToJsonElement(text).jsonObject
        return root.arr("list")?.objects()?.mapNotNull { p ->
            val id = p.long("id")
            if (id <= 0) return@mapNotNull null
            Playlist(
                source = MusicSource.NETEASE,
                id = id.toString(),
                name = p.str("name"),
                coverUrl = p.str("coverImgUrl"),
                trackCount = p.int("trackCount"),
                description = p.str("updateFrequency"),
            )
        }.orEmpty()
    }

    suspend fun searchPlaylists(keyword: String, limit: Int = 20): List<Playlist> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        val text = runCatching {
            http.getText(
                "https://music.163.com/api/cloudsearch/pc?s=${q.encodeURLParameter()}&type=1000&offset=0&limit=$limit",
                headers(),
            )
        }.getOrNull() ?: return emptyList()
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        return root.obj("result")?.arr("playlists")?.objects().orEmpty().mapNotNull { p ->
            val id = p.long("id")
            if (id <= 0) return@mapNotNull null
            val cover = p.str("coverImgUrl")
            Playlist(
                source = MusicSource.NETEASE,
                id = id.toString(),
                name = p.str("name"),
                coverUrl = if (cover.startsWith("http://")) "https://" + cover.removePrefix("http://") else cover,
                trackCount = p.int("trackCount"),
                creator = p.obj("creator")?.str("nickname").orEmpty(),
                description = p.str("description"),
            )
        }
    }

    suspend fun playlistTracks(playlistId: String): List<Track> {
        val text = http.getText(
            "https://music.163.com/api/v6/playlist/detail?id=$playlistId&n=500&s=0",
            headers(),
        )
        val root = Json.parseToJsonElement(text).jsonObject
        val playlist = root.obj("playlist") ?: return emptyList()
        val known = LinkedHashMap<String, Track>()
        playlist.arr("tracks")?.objects()?.forEach { song ->
            parseDetailTrack(song)?.let { known[it.id] = it }
        }
        val ids = playlist.arr("trackIds")?.objects()?.mapNotNull { it.long("id").takeIf { id -> id > 0 }?.toString() }
            ?: known.keys.toList()
        val missing = ids.filter { it !in known }.take(500)
        missing.chunked(100).forEach { batch ->
            runCatching {
                val url = "https://music.163.com/api/song/detail?ids=" +
                    "[${batch.joinToString(",")}]".encodeURLParameter()
                val detailText = http.getText(url, headers())
                val detailRoot = Json.parseToJsonElement(detailText).jsonObject
                detailRoot.arr("songs")?.objects()?.forEach { song ->
                    parseDetailTrack(song)?.let { known[it.id] = it }
                }
            }
        }
        return ids.mapNotNull { known[it] }
    }

    private fun parseDetailTrack(song: kotlinx.serialization.json.JsonObject): Track? {
        val id = song.long("id")
        if (id <= 0) return null
        val ar = song.arr("ar")?.objects()?.mapNotNull { it.str("name") }
            ?: song.arr("artists")?.objects()?.mapNotNull { it.str("name") }
            ?: emptyList()
        val album = song.obj("al") ?: song.obj("album")
        return Track(
            source = MusicSource.NETEASE,
            id = id.toString(),
            name = song.str("name"),
            artists = ar.joinToString(" / ").ifEmpty { "未知歌手" },
            album = album?.str("name").orEmpty(),
            coverUrl = album?.str("picUrl").orEmpty(),
            durationMs = song.long("dt").takeIf { it > 0 } ?: song.long("duration"),
            fee = song.int("fee"),
            link = "https://music.163.com/song?id=$id",
        )
    }

    /** 拉取已登录网易云账号自建歌单（含「我喜欢的音乐」，不含收藏歌单）。 */
    suspend fun userPlaylists(): List<Playlist> {
        if (!loggedIn) return emptyList()
        val uid = ensureUserId()
        if (uid <= 0) return emptyList()
        val text = http.getText(
            "https://music.163.com/api/user/playlist/?uid=$uid&limit=1000&offset=0",
            headers(),
        )
        val root = Json.parseToJsonElement(text).jsonObject
        return root.arr("playlist")?.objects()?.mapNotNull { p ->
            val id = p.long("id")
            if (id <= 0) return@mapNotNull null
            if (p.bool("subscribed", false)) return@mapNotNull null
            val creatorId = p.obj("creator")?.long("userId") ?: 0L
            val ownerId = p.long("userId")
            if ((creatorId > 0L && creatorId != uid) || (creatorId == 0L && ownerId > 0L && ownerId != uid)) {
                return@mapNotNull null
            }
            val name = p.str("name")
            if (name.isBlank()) return@mapNotNull null
            val rawCover = p.str("coverImgUrl")
            Playlist(
                source = MusicSource.NETEASE,
                id = id.toString(),
                name = name,
                coverUrl = if (rawCover.startsWith("http://")) "https://" + rawCover.removePrefix("http://") else rawCover,
                trackCount = p.int("trackCount"),
                creator = p.obj("creator")?.str("nickname").orEmpty(),
            )
        }.orEmpty()
    }

    // ---------------------------------------------------------------- 账号 / 登录

    suspend fun refreshAccount(): Boolean {
        if (!loggedIn) return false
        val cookieAtStart = cookieExport()
        val text = runCatching { http.getText("https://music.163.com/api/nuser/account/get", headers()) }
            .getOrElse { return false }
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return false
        // 请求期间退出或换了账号：返回的是旧账号资料，不能再写进当前会话。
        if (!loggedIn || cookieExport() != cookieAtStart) return false
        val profile = root.obj("profile") ?: return false
        userId = profile.long("userId")
        nickname = profile.str("nickname")
        avatarUrl = profile.str("avatarUrl")
        return userId > 0
    }

    private suspend fun ensureUserId(): Long {
        if (userId > 0) return userId
        refreshAccount()
        return userId
    }

    suspend fun requestQrKey(): String {
        val response = http.postFormResponse(
            "https://music.163.com/weapi/login/qrcode/unikey",
            neteaseWeapiEncode("""{"type":1}"""),
            headers(),
        )
        absorb(response.headers.getAll(HttpHeaders.SetCookie).orEmpty())
        val text = response.bodyAsText()
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
        return root?.str("unikey").orEmpty()
    }

    /** 返回 code（800 过期 / 801 等待 / 802 已扫描 / 803 成功）与提示。 */
    suspend fun pollQr(key: String): Pair<Int, String> {
        val response = http.postFormResponse(
            "https://music.163.com/weapi/login/qrcode/client/login",
            neteaseWeapiEncode("""{"key":"$key","type":1}"""),
            headers(),
        )
        absorb(response.headers.getAll(HttpHeaders.SetCookie).orEmpty())
        val text = response.bodyAsText()
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
        // 部分接口把登录 Cookie 放在 JSON 的 cookie 字段里，而不是 Set-Cookie。
        root?.str("cookie")?.takeIf { it.contains("MUSIC_U=") }?.let { cookies.load(it) }
        return (root?.int("code") ?: -1) to (root?.str("message") ?: "")
    }

    private fun absorb(setCookie: List<String>) {
        cookies.absorb(setCookie)
    }

    fun qrLoginContent(key: String): String = "https://music.163.com/login?codekey=$key"
}

/**
 * 网易云扫码登录状态机。二维码由桌面端渲染为 ImageBitmap。
 */
class NeteaseQrLogin(
    private val api: NeteaseApi,
    private val qrRenderer: QrRenderer,
    private val scope: CoroutineScope,
    private val onSuccess: (cookie: String, nickname: String) -> Unit,
) {
    enum class Phase { IDLE, LOADING, WAITING, SCANNED, SUCCESS, EXPIRED, ERROR }

    data class State(
        val phase: Phase = Phase.IDLE,
        val qr: ImageBitmap? = null,
        val message: String = "",
        val nickname: String = "",
        val url: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = State(Phase.LOADING, message = "正在获取二维码…")
            val key = runCatching { api.requestQrKey() }.getOrElse {
                _state.value = State(Phase.ERROR, message = it.message ?: "获取二维码失败")
                return@launch
            }
            if (key.isBlank()) {
                _state.value = State(Phase.ERROR, message = "网易云没有返回二维码，请重试")
                return@launch
            }
            val qr = qrRenderer.render(api.qrLoginContent(key), 520)
            _state.value = State(
                Phase.WAITING,
                qr = qr,
                url = api.qrLoginContent(key),
                message = if (qr == null) "二维码图片生成失败，请点刷新或复制登录链接" else "请用网易云音乐 App 扫码",
            )
            var scanned = false
            repeat(90) {
                delay(2000)
                val (code, message) = runCatching { api.pollQr(key) }.getOrElse { return@repeat }
                when (code) {
                    800 -> {
                        _state.value = State(Phase.EXPIRED, message = "二维码已过期，请重新获取")
                        return@launch
                    }
                    801 -> Unit
                    802 -> {
                        scanned = true
                        _state.value = _state.value.copy(phase = Phase.SCANNED, message = "已扫码，请在手机上确认")
                    }
                    803 -> {
                        if (!api.loggedIn) {
                            _state.value = State(
                                Phase.ERROR,
                                message = "登录响应里没有拿到 MUSIC_U，请刷新二维码重试",
                                url = _state.value.url,
                            )
                            return@launch
                        }
                        val accountOk = api.refreshAccount()
                        if (!accountOk) {
                            _state.value = State(
                                Phase.ERROR,
                                message = "扫码成功，但账号校验失败（Cookie 不完整），请刷新二维码重试",
                                url = _state.value.url,
                            )
                            return@launch
                        }
                        val name = api.nickname.ifBlank { "网易云用户" }
                        _state.value = State(
                            Phase.SUCCESS,
                            message = message.ifBlank { "登录成功" },
                            nickname = name,
                            url = _state.value.url,
                        )
                        onSuccess(api.cookieExport(), name)
                        return@launch
                    }
                    else -> {
                        if (message.isNotBlank() && !message.contains("等待")) {
                            _state.value = _state.value.copy(phase = Phase.ERROR, message = message)
                        }
                    }
                }
            }
            _state.value = State(Phase.EXPIRED, message = "二维码已过期，请重新获取")
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = State()
    }
}

/** 播放地址解析结果。trial=true 表示平台只给了试听片段（免费账号 / 会员歌未授权）。 */
data class ResolvedUrl(val url: String, val trial: Boolean, val format: String = "mp3")
