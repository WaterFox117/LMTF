package app.listentogether.core.source.qq

import app.listentogether.core.Log
import app.listentogether.core.Lyrics
import app.listentogether.core.MusicException
import app.listentogether.core.MusicSource
import app.listentogether.core.Playlist
import app.listentogether.core.QualityInfo
import app.listentogether.core.Track
import app.listentogether.core.TrackMetaCache
import app.listentogether.core.lyrics.LyricsParser
import app.listentogether.core.platform.Platform
import app.listentogether.core.net.CookieJar
import app.listentogether.core.net.Http
import app.listentogether.core.net.arr
import app.listentogether.core.net.int
import app.listentogether.core.net.long
import app.listentogether.core.net.obj
import app.listentogether.core.net.objects
import app.listentogether.core.net.str
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * QQ 音乐 Web / 桌面端混合接口。
 *
 * 搜索、歌词、榜单可匿名；取播放地址需要登录 Cookie（uin + qqmusic_key）。
 * 登录方式：QQ 音乐 App 扫码。
 */
class QqApi(private val http: Http) {

    val cookies = CookieJar()
    private val guid: String = (1..10).map { ('0'..'9').random() }.joinToString("")

    var nickname: String = ""
        private set
    var avatarUrl: String = ""
        private set
    private var renewal: JsonObject? = null

    val loggedIn: Boolean get() = uin().isNotBlank() && key().isNotBlank()

    /** 稳定的账号缓存键（基于 uin 哈希，自动续期 musickey 时不变），用于区分不同 QQ 账号的本地歌单缓存。 */
    fun accountCacheKey(): String {
        val id = uin().trim()
        if (id.isBlank()) return ""
        return "qq:${app.listentogether.core.UserPlaylistsCache.accountHash(id)}"
    }

    fun setCookie(raw: String) {
        // 必须整体替换：否则退出时传入空串不会清掉旧 Cookie，登录新账号也会残留旧字段。
        cookies.replace(raw)
        renewal = null
        if (!loggedIn) {
            nickname = ""
            avatarUrl = ""
        }
    }

    fun cookieExport(): String = cookies.export()

    private fun uin(): String {
        val raw = cookies.value("uin") ?: cookies.value("qqmusic_uin") ?: cookies.value("wxuin") ?: return ""
        return raw.removePrefix("o").filter { it.isDigit() }
    }

    private fun key(): String =
        cookies.value("qqmusic_key") ?: cookies.value("qm_keyst") ?: ""

    private fun gtk(): String = gtk(key())

    private fun gtk(key: String): String {
        var hash = 5381
        key.forEach { hash += (hash shl 5) + it.code }
        return (hash and 0x7fffffff).toString()
    }

    private fun headers(): Map<String, String> = mapOf(
        "Referer" to "https://y.qq.com/",
        "Accept" to "application/json",
        "Cookie" to cookies.header(),
    )

    // ---------------------------------------------------------------- 扫码登录

    data class QrCode(val id: String, val png: ByteArray)

    data class Session(
        val cookie: String,
        val userId: String,
        val key: String,
        val nickname: String,
        val avatarUrl: String,
        val loginType: Int,
        val renewal: JsonObject? = null,
    )

    private data class Candidate(
        val userId: String,
        val key: String,
        val loginType: Int,
        val nickname: String,
        val avatarUrl: String,
        val renewal: JsonObject? = null,
    ) {
        val cookie: String get() =
            "uin=$userId; qqmusic_uin=$userId; qqmusic_key=$key; login_type=${if (loginType == 1) 2 else 1}"
    }

    private val retryCodes = setOf(1000L, 104400L, 104401L)

    /** 申请 QQ 音乐 App 扫码登录二维码。返回的图片是接口直接给的 PNG。 */
    @OptIn(ExperimentalEncodingApi::class)
    suspend fun createQr(): QrCode {
        val request = buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", 19)
                put("cv", 2201)
            })
            put("req_0", buildJsonObject {
                put("module", "music.login.LoginServer")
                put("method", "CreateQRCode")
                put("param", buildJsonObject {
                    put("tmeAppID", "qqmusic")
                    put("ct", 19)
                    put("cv", 2201)
                })
            })
        }
        val data = loginData(postLogin(request))
        val id = data.str("qrcodeID")
        val encoded = data.str("qrcode")
        if (id.isBlank() || encoded.isBlank()) throw MusicException("QQ 音乐没有返回登录二维码，请重试")
        val png = runCatching { Base64.Default.decode(encoded.substringAfter(',', encoded)) }.getOrElse {
            throw MusicException("QQ 音乐二维码图片无法解析，请重试")
        }
        return QrCode(id, png)
    }

    /**
     * App 扫码确认后的回调里带着 qqmusic_uin / qqmusic_key。
     * 先把它换成长效 musickey 并校验一次；换票失败时仍尝试直接验证手机推来的凭据。
     */
    suspend fun completeQrLogin(qrId: String, payload: ByteArray): Session {
        val root = runCatching { Json.parseToJsonElement(payload.decodeToString()).jsonObject }.getOrElse {
            throw MusicException("QQ 音乐登录回调格式异常，请刷新二维码重试")
        }
        val values = root.obj("cookies") ?: throw MusicException("手机确认后没有返回登录凭据，请刷新二维码重试")
        val user = values.obj("qqmusic_uin")?.str("value").orEmpty()
        val ticket = values.obj("qqmusic_key")?.str("value").orEmpty()
        if (user.isBlank() || ticket.isBlank()) {
            throw MusicException("手机确认后没有返回完整凭据，请刷新二维码重试")
        }

        val original = candidate(user, ticket, buildJsonObject {}, if (ticket.startsWith("W_X")) 1 else 2)
            ?: throw MusicException("手机确认后的登录凭据无效，请刷新二维码重试")

        val exchange = try {
            val request = loginRequest("Login", buildJsonObject {
                put("musicid", user.toLong())
                put("qrCodeID", qrId)
                put("token", ticket)
                put("loginType", 6)
                put("needCookie", 1)
            }, 6)
            loginData(postLogin(request))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        if (exchange != null) {
            val id = exchange.str("musicid").ifBlank { exchange.str("str_musicid") }
            val key = exchange.str("musickey")
            val type = if (exchange.containsKey("loginType")) exchange.int("loginType") else if (key.startsWith("W_X")) 1 else 2
            val converted = candidate(id, key, exchange, type)
            if (converted != null) {
                var verified = verify(converted)
                if (verified.first in retryCodes) {
                    delay(300)
                    verified = verify(converted)
                }
                if (verified.first == 0L) return converted.withProfile(verified.second)
            }
        }

        var verified = verify(original)
        if (verified.first in retryCodes) {
            delay(300)
            verified = verify(original)
        }
        if (verified.first == 0L) return original.withProfile(verified.second)
        throw MusicException(loginError(verified.first))
    }

    fun applySession(session: Session) {
        cookies.replace(session.cookie)
        nickname = session.nickname
        avatarUrl = session.avatarUrl
        renewal = session.renewal
    }

    /** 用当前 Cookie 拉一次昵称和头像；老版本配置缺资料时用。 */
    suspend fun refreshProfile(): Boolean {
        if (!loggedIn) return false
        val cookieAtStart = cookieExport()
        val currentKey = key()
        val candidate = Candidate(
            userId = uin(),
            key = currentKey,
            loginType = if (currentKey.startsWith("W_X")) 1 else 2,
            nickname = "",
            avatarUrl = "",
        )
        val verified = verify(candidate)
        if (verified.first != 0L) return false
        val profile = verified.second ?: return false
        // 请求期间退出或换了账号：这次拿到的资料不能写回当前会话。
        if (!loggedIn || cookieExport() != cookieAtStart) return false
        val name = nickname(profile)
        val image = avatar(profile)
        if (name.isNotBlank()) nickname = name
        if (image.isNotBlank()) avatarUrl = image
        return true
    }

    fun setRenewal(raw: String) {
        renewal = if (raw.isBlank()) null else runCatching {
            Json.parseToJsonElement(raw).jsonObject
        }.getOrNull()
    }

    fun renewalJson(): String = renewal?.toString().orEmpty()

    fun renewalDue(): Boolean = QqRenewal.due(renewal)

    /**
     * 用留存的 refresh_key 换一把新的 musickey。续不了（没有凭证、被拒、网络失败）返回 null，
     * 原来的登录不动，等下一轮再试。
     */
    suspend fun renew(): Session? {
        val current = renewal ?: return null
        val currentUin = uin()
        val currentKey = key()
        if (currentUin.isBlank() || currentKey.isBlank() || current.str("refresh_key").isBlank()) return null
        val loginType = if (currentKey.startsWith("W_X")) 1 else 2
        val request = buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", 19)
                put("cv", 2201)
                put("uin", currentUin)
                put("authst", currentKey)
                put("g_tk", gtk(currentKey))
                put("tmeLoginType", loginType)
            })
            put("req_0", buildJsonObject {
                put("module", "music.login.LoginServer")
                put("method", "Login")
                put("param", buildJsonObject {
                    put("openid", current.str("openid"))
                    put("refresh_token", current.str("refresh_token"))
                    put("str_musicid", current.str("str_musicid").ifBlank { currentUin })
                    put("musickey", currentKey)
                    put("unionid", current.str("unionid"))
                    put("refresh_key", current.str("refresh_key"))
                    put("loginMode", 2)
                })
            })
        }
        val data = try {
            loginData(postLogin(request, cookieOf(currentUin, currentKey, loginType)))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val id = data.str("musicid").ifBlank { data.str("str_musicid") }
        val freshKey = data.str("musickey")
        if (id.isBlank() || id != currentUin || freshKey.isBlank()) return null
        val converted = candidate(
            id,
            freshKey,
            data,
            if (data.containsKey("loginType")) data.int("loginType") else loginType,
        ) ?: return null
        val merged = QqRenewal.merge(converted.renewal, current) ?: return null
        val renewed = converted.copy(renewal = merged)
        val verified = verify(renewed)
        if (verified.first != 0L) return null
        return renewed.withProfile(verified.second)
    }

    private fun cookieOf(userId: String, key: String, loginType: Int): String =
        "uin=$userId; qqmusic_uin=$userId; qqmusic_key=$key; login_type=${if (loginType == 1) 2 else 1}"

    private suspend fun postLogin(request: JsonObject, cookie: String = ""): JsonObject {
        val headers = buildMap {
            put("Referer", "https://y.qq.com/")
            put("Accept", "application/json")
            if (cookie.isNotBlank()) put("Cookie", cookie)
        }
        val text = http.postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", request.toString(), headers)
        return runCatching { Json.parseToJsonElement(text).jsonObject }.getOrElse {
            throw MusicException("QQ 音乐登录响应异常，请重试")
        }
    }

    private fun loginRequest(method: String, params: JsonObject, loginType: Int? = null): JsonObject =
        buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", 19)
                put("cv", 2201)
                if (loginType != null) put("tmeLoginType", loginType)
            })
            put("req_0", buildJsonObject {
                put("module", "music.login.LoginServer")
                put("method", method)
                put("param", params)
            })
        }

    private fun loginData(response: JsonObject): JsonObject {
        val block = response.obj("req_0") ?: throw MusicException("QQ 音乐登录响应异常，请重试")
        val code = if (response.long("code") != 0L) response.long("code") else block.long("code")
        return when (code) {
            0L -> block.obj("data") ?: throw MusicException("QQ 音乐登录响应异常，请重试")
            20279L -> throw MusicException("QQ 音乐设备数量达到上限，请在手机 App 里删除不用的设备后重试")
            104604L -> throw MusicException("登录尝试过于频繁，请稍后再试")
            1000L, 104400L, 104401L -> throw MusicException("登录已过期，请刷新二维码")
            else -> throw MusicException("QQ 音乐拒绝了登录（$code），请刷新二维码重试")
        }
    }

    private fun candidate(id: String, key: String, data: JsonObject, loginType: Int): Candidate? {
        if (!id.matches(Regex("[1-9][0-9]{0,18}")) || key.isEmpty()) return null
        if (key.any { it == '\r' || it == '\n' || it == ';' }) return null
        return Candidate(id, key, loginType, nickname(data), avatar(data), QqRenewal.fields(data))
    }

    private suspend fun verify(candidate: Candidate): Pair<Long, JsonObject?> {
        val request = buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", 19)
                put("cv", 2201)
                put("uin", candidate.userId)
                put("authst", candidate.key)
                put("g_tk", gtk(candidate.key))
                put("tmeLoginType", candidate.loginType)
            })
            put("req_0", buildJsonObject {
                put("module", "music.UserInfo.userInfoServer")
                put("method", "GetLoginUserInfo")
                put("param", buildJsonObject {})
            })
        }
        val response = postLogin(request, candidate.cookie)
        val block = response.obj("req_0")
        val code = when {
            !response.containsKey("code") -> -1L
            response.long("code") != 0L -> response.long("code")
            block == null || !block.containsKey("code") -> -1L
            else -> block.long("code")
        }
        if (code != 0L) return code to null
        val data = block?.obj("data") ?: return -1L to null
        if (data.isEmpty()) return -1L to null
        val identity = data.str("musicid").ifBlank { data.str("str_musicid") }
        if (identity.isNotBlank() && identity != candidate.userId) return -2L to null
        return 0L to data
    }

    private fun Candidate.withProfile(profile: JsonObject?): Session {
        val name = profile?.let(::nickname).orEmpty().ifBlank { nickname }.ifBlank { "QQ 用户" }
        val image = profile?.let(::avatar).orEmpty().ifBlank { avatarUrl }
        return Session(cookie, userId, key, name, image, loginType, renewal)
    }

    private fun nickname(data: JsonObject): String =
        profileField(data, listOf("nick", "nickname", "nickName"))

    private fun avatar(data: JsonObject): String {
        val value = profileField(data, listOf("headurl", "headUrl", "logo", "avatarUrl", "avatar")).trim()
        val url = when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            else -> value
        }
        return if (url.startsWith("https://") && !url.any { it.isWhitespace() }) url else ""
    }

    private fun profileField(data: JsonObject, fields: List<String>): String {
        for (name in fields) data.str(name).takeIf { it.isNotEmpty() }?.let { return it }
        for (name in listOf("info", "userInfo", "userinfo", "base")) {
            val child = data.obj(name) ?: continue
            for (field in fields) child.str(field).takeIf { it.isNotEmpty() }?.let { return it }
            val base = child.obj("base") ?: continue
            for (field in fields) base.str(field).takeIf { it.isNotEmpty() }?.let { return it }
        }
        return ""
    }

    private fun loginError(code: Long): String = when (code) {
        20279L -> "QQ 音乐设备数量达到上限，请在手机 App 里删除不用的设备后重试"
        104604L -> "登录尝试过于频繁，请稍后再试"
        else -> "手机已确认，但桌面端登录校验失败，请刷新二维码重试"
    }

    // ---------------------------------------------------------------- 搜索

    suspend fun search(keyword: String, limit: Int = 40): List<Track> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        // 旧的 c.y.qq.com/soso 搜索接口已经会直接返回 500，改用 QQ 音乐桌面端的原生搜索接口。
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
                    put("search_type", 0)
                })
            })
        }
        val text = runCatching {
            http.postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", payload.toString(), headers())
        }.getOrNull() ?: return emptyList()
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val list = root.obj("req_0")?.obj("data")?.obj("body")?.obj("song")?.arr("list")?.objects().orEmpty()
        return list.mapNotNull { song ->
            val mid = song.str("mid").ifBlank { song.str("songmid") }
            if (mid.isBlank()) return@mapNotNull null
            val singers = song.arr("singer")?.objects()?.mapNotNull { it.str("name") }.orEmpty()
            val album = song.obj("album")
            val file = song.obj("file")
            Track(
                source = MusicSource.QQ,
                id = mid,
                mediaId = song.str("strMediaMid")
                    .ifBlank { song.str("media_mid") }
                    .ifBlank { file?.str("media_mid").orEmpty() },
                name = song.str("name").ifBlank { song.str("songname") }.ifBlank { song.str("title") },
                artists = singers.joinToString(" / ").ifEmpty { "未知歌手" },
                album = album?.str("name").orEmpty(),
                coverUrl = cover(album?.str("mid").orEmpty()),
                durationMs = song.long("interval") * 1000L,
                fee = song.obj("pay")?.int("pay_play") ?: song.obj("pay")?.int("payplay") ?: 0,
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
        // 300×300 / 500×500 在 330dp 的大封面上都会发虚；优先要 800×800，加载失败时由图片加载器降级。
        if (albumMid.isBlank()) "" else "https://y.gtimg.cn/music/photo_new/T002R800x800M000$albumMid.jpg"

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

    suspend fun songUrl(track: Track, quality: String = "exhigh"): String {
        val mid = track.id
        if (mid.isBlank()) throw MusicException("QQ 音乐歌曲 ID 缺失。")
        var media = track.mediaId
        if (media.isBlank()) media = resolveMediaMid(mid).orEmpty()
        if (media.isBlank()) throw MusicException("QQ 音乐没有返回歌曲文件信息，请换一个版本试试。")

        val files = qqFilesForQuality(quality)
        val desktop = runCatching { requestDesktopVkey(mid, media, files) }.getOrNull().orEmpty()
        pickVkeyUrl(desktop, files)?.let { return it }
        // 兼容旧 Web 接口
        val web = runCatching { requestWebVkey(mid) }.getOrNull()
        web?.let { return it }

        if (!loggedIn) {
            throw MusicException("QQ 音乐需要登录后才能取流。请到设置里扫码登录。")
        }
        throw MusicException("QQ 音乐没有返回可播放的音频（可能需要会员，或该歌曲已下架）。")
    }

    /** 探测当前歌曲实际能拿到的 QQ 音质档位，供播放栏的音质菜单使用。 */
    suspend fun probeQualities(track: Track): List<QualityInfo> {
        if (!loggedIn) return emptyList()
        val mid = track.id
        if (mid.isBlank()) return emptyList()
        var media = track.mediaId
        if (media.isBlank()) media = resolveMediaMid(mid).orEmpty()
        if (media.isBlank()) return emptyList()
        val files = listOf("F000" to "flac", "M800" to "mp3", "M500" to "mp3")
        val entries = runCatching { requestDesktopVkey(mid, media, files) }.getOrNull().orEmpty()
        val result = mutableListOf<QualityInfo>()
        if (pickVkeyUrl(entries, listOf("F000" to "flac")) != null) {
            result += QualityInfo("lossless", "无损 FLAC", br = 0, format = "flac")
        }
        if (pickVkeyUrl(entries, listOf("M800" to "mp3")) != null) {
            result += QualityInfo("exhigh", "极高 320k", br = 320_000, format = "mp3")
        }
        if (pickVkeyUrl(entries, listOf("M500" to "mp3")) != null) {
            result += QualityInfo("standard", "标准 128k", br = 128_000, format = "mp3")
        }
        return result
    }

    private fun qqFilesForQuality(quality: String): List<Pair<String, String>> = when (quality.lowercase()) {
        "lossless", "hires", "jymaster" -> listOf("F000" to "flac", "M800" to "mp3", "M500" to "mp3")
        "standard" -> listOf("M500" to "mp3")
        else -> listOf("M800" to "mp3", "M500" to "mp3")
    }

    private data class VkeyEntry(val filename: String, val url: String?)

    private suspend fun requestDesktopVkey(
        mid: String,
        media: String,
        files: List<Pair<String, String>>,
    ): List<VkeyEntry> {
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
            files.forEach { (prefix, ext) -> add(JsonPrimitive("$prefix$media.$ext")) }
        }
        val songmids = buildJsonArray { files.forEach { add(JsonPrimitive(mid)) } }
        val songtypes = buildJsonArray { files.forEach { add(JsonPrimitive(0)) } }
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
        return parseVkeyEntries(text)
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
        return parseVkeyEntries(text).firstOrNull { it.url != null }?.url
    }

    private fun parseVkeyEntries(text: String): List<VkeyEntry> {
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
        val data = root.obj("req_0")?.obj("data") ?: return emptyList()
        val hosts = data.arr("sip")?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        return data.arr("midurlinfo")?.objects().orEmpty().mapNotNull { item ->
            val filename = item.str("filename")
            val purl = item.str("purl")
            if (purl.isBlank()) return@mapNotNull null
            val url = if (purl.startsWith("http://") || purl.startsWith("https://")) {
                purl
            } else {
                val host = hosts.firstOrNull { it.startsWith("https://") }
                    ?: hosts.firstOrNull()
                    ?: "https://isure.stream.qqmusic.qq.com/"
                host.trimEnd('/') + "/" + purl.trimStart('/')
            }
            VkeyEntry(filename, url)
        }
    }

    private fun pickVkeyUrl(entries: List<VkeyEntry>, wanted: List<Pair<String, String>>): String? {
        for ((prefix, ext) in wanted) {
            val entry = entries.firstOrNull {
                it.filename.startsWith(prefix) && it.filename.lowercase().endsWith(".$ext")
            } ?: continue
            val url = entry.url ?: continue
            if (url.substringBefore('?').lowercase().endsWith(".$ext")) return url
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

    /**
     * QQ 音乐发现页推荐歌单：优先拉取官方热门歌单广场，若接口限流或返回空则自动回退到精选歌单搜索，
     * 保证发现页切到 QQ 音乐时总能稳定展示高清封面歌单。
     */
    suspend fun recommendPlaylists(limit: Int = 12): List<Playlist> {
        val fromSquare = runCatching {
            val payload = buildJsonObject {
                put("comm", buildJsonObject {
                    put("ct", 24)
                    put("cv", 0)
                })
                put("recomPlaylist", buildJsonObject {
                    put("module", "playlist.HotRecommendServer")
                    put("method", "get_new_hot_recommend")
                    put("param", buildJsonObject {
                        put("async", 1)
                        put("cmd", 2)
                    })
                })
            }
            val text = http.postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", payload.toString(), headers())
            val root = Json.parseToJsonElement(text).jsonObject
            val list = root.obj("recomPlaylist")?.obj("data")?.arr("v_hot")?.objects().orEmpty()
            list.mapNotNull { item ->
                val id = item.str("content_id").ifBlank { item.long("content_id").takeIf { it > 0L }?.toString().orEmpty() }
                if (id.isBlank()) return@mapNotNull null
                val rawCover = item.str("cover")
                Playlist(
                    source = MusicSource.QQ,
                    id = id,
                    name = item.str("title"),
                    coverUrl = if (rawCover.startsWith("http://")) "https://" + rawCover.removePrefix("http://") else rawCover,
                    trackCount = item.int("listen_num").let { 0 },
                    creator = item.str("username").ifBlank { "QQ 音乐" },
                )
            }.take(limit)
        }.getOrDefault(emptyList())
        if (fromSquare.isNotEmpty()) return fromSquare

        val fallback = searchPlaylists("热歌精选", limit).ifEmpty { searchPlaylists("流行", limit) }
        return fallback.take(limit)
    }

    suspend fun toplists(): List<Playlist> = listOf(
        Playlist(MusicSource.QQ, "top:26", "QQ 热歌榜", trackCount = 100, creator = "QQ 音乐"),
        Playlist(MusicSource.QQ, "top:4", "QQ 新歌榜", trackCount = 100, creator = "QQ 音乐"),
        Playlist(MusicSource.QQ, "top:62", "QQ 飙升榜", trackCount = 100, creator = "QQ 音乐"),
        Playlist(MusicSource.QQ, "top:27", "QQ 流行指数榜", trackCount = 100, creator = "QQ 音乐"),
        Playlist(MusicSource.QQ, "top:5", "QQ 内地榜", trackCount = 100, creator = "QQ 音乐"),
        Playlist(MusicSource.QQ, "top:60", "QQ 抖音排行榜", trackCount = 100, creator = "QQ 音乐"),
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
        val gTk = if (loggedIn) gtk() else "5381"
        val loginUin = uin().ifBlank { "0" }
        val fromLegacy = runCatching {
            val text = http.getText(
                "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1" +
                    "&onlysong=0&disstid=$playlistId&format=json&g_tk=$gTk&loginUin=$loginUin&hostUin=0",
                headers() + ("Referer" to "https://y.qq.com/n/ryqq/playlist/$playlistId"),
            )
            val root = Json.parseToJsonElement(text).jsonObject
            val cd = root.arr("cdlist")?.objects()?.firstOrNull() ?: return@runCatching emptyList()
            cd.arr("songlist")?.objects()?.mapNotNull { song ->
                val mid = song.str("songmid").ifBlank { song.str("mid") }
                if (mid.isBlank()) return@mapNotNull null
                val singers = song.arr("singer")?.objects()?.mapNotNull { it.str("name") }.orEmpty()
                val albumObj = song.obj("album")
                val fileObj = song.obj("file")
                Track(
                    source = MusicSource.QQ,
                    id = mid,
                    mediaId = song.str("strMediaMid")
                        .ifBlank { song.str("media_mid") }
                        .ifBlank { fileObj?.str("media_mid").orEmpty() },
                    name = song.str("songname").ifBlank { song.str("name") }.ifBlank { song.str("title") },
                    artists = singers.joinToString(" / ").ifEmpty { "未知歌手" },
                    album = song.str("albumname").ifBlank { albumObj?.str("name").orEmpty() },
                    coverUrl = cover(song.str("albummid").ifBlank { albumObj?.str("mid").orEmpty() }),
                    durationMs = song.long("interval") * 1000L,
                    fee = song.obj("pay")?.int("payplay") ?: song.obj("pay")?.int("pay_play") ?: 0,
                    link = "https://y.qq.com/n/ryqq/songDetail/$mid",
                )
            }.orEmpty()
        }.getOrDefault(emptyList())
        if (fromLegacy.isNotEmpty()) return fromLegacy

        // 兜底：部分已登录账号的「我喜欢」或私密歌单走 musicu.fcg 拉取更稳。
        val disstidLong = playlistId.toLongOrNull() ?: return emptyList()
        val currentKey = key()
        val loginType = if (currentKey.startsWith("W_X")) 1 else 2
        val payload = buildJsonObject {
            put("comm", buildJsonObject {
                put("ct", 19)
                put("cv", 2201)
                put("uin", loginUin)
                if (loggedIn) {
                    put("authst", currentKey)
                    put("g_tk", gTk)
                    put("tmeLoginType", loginType)
                }
            })
            put("req_0", buildJsonObject {
                put("module", "music.srfDissInfo.aiDissInfo")
                put("method", "uniform_get_Dissinfo")
                put("param", buildJsonObject {
                    put("disstid", disstidLong)
                    put("enc_host_uin", "")
                    put("tag", 1)
                    put("userinfo", 1)
                    put("song_begin", 0)
                    put("song_num", 300)
                    put("onlysonglist", 0)
                })
            })
        }
        return runCatching {
            val text = http.postJson("https://u.y.qq.com/cgi-bin/musicu.fcg", payload.toString(), headers())
            val root = Json.parseToJsonElement(text).jsonObject
            val list = root.obj("req_0")?.obj("data")?.arr("songlist")?.objects().orEmpty()
            list.mapNotNull { song ->
                val mid = song.str("mid").ifBlank { song.str("songmid") }
                if (mid.isBlank()) return@mapNotNull null
                val singers = song.arr("singer")?.objects()?.mapNotNull { it.str("name") }.orEmpty()
                val albumObj = song.obj("album")
                val fileObj = song.obj("file")
                Track(
                    source = MusicSource.QQ,
                    id = mid,
                    mediaId = song.str("strMediaMid")
                        .ifBlank { song.str("media_mid") }
                        .ifBlank { fileObj?.str("media_mid").orEmpty() },
                    name = song.str("name").ifBlank { song.str("title") }.ifBlank { song.str("songname") },
                    artists = singers.joinToString(" / ").ifEmpty { "未知歌手" },
                    album = albumObj?.str("name").orEmpty().ifBlank { song.str("albumname") },
                    coverUrl = cover(albumObj?.str("mid").orEmpty().ifBlank { song.str("albummid") }),
                    durationMs = song.long("interval") * 1000L,
                    fee = song.obj("pay")?.int("pay_play") ?: song.obj("pay")?.int("payplay") ?: 0,
                    link = "https://y.qq.com/n/ryqq/songDetail/$mid",
                )
            }
        }.getOrDefault(emptyList())
    }

    /** 拉取已登录 QQ 音乐账号自建歌单（含「我喜欢」，不含收藏歌单）。未登录时不发起请求。 */
    suspend fun userPlaylists(): List<Playlist> {
        if (!loggedIn) return emptyList()
        val uid = uin()
        if (uid.isBlank()) return emptyList()
        val gTk = gtk()
        val profileHeaders = headers() + ("Referer" to "https://y.qq.com/portal/profile.html")
        val found = LinkedHashMap<String, Playlist>()

        fun normalizeCover(raw: String): String {
            val trimmed = raw.trim()
            return when {
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("http://") -> "https://" + trimmed.removePrefix("http://")
                else -> trimmed
            }
        }

        // 1. 自建歌单（含 dirid=201「我喜欢」；「我喜欢」本身无独立封面，直接使用内置爱心图标）
        runCatching {
            val text = http.getText(
                "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss?hostuin=$uid&sin=0&size=200" +
                    "&r=${Platform.nowEpochMs()}&g_tk=$gTk&loginUin=$uid&hostUin=0&format=json" +
                    "&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0",
                profileHeaders,
            )
            val root = Json.parseToJsonElement(text).jsonObject
            root.obj("data")?.arr("disslist")?.objects().orEmpty().forEach { p ->
                val tid = p.long("tid").takeIf { it > 0L }?.toString()
                    ?: p.str("tid").takeIf { it.isNotBlank() && it != "0" }.orEmpty()
                if (tid.isBlank()) return@forEach
                val dirId = p.int("dirid")
                val name = p.str("diss_name").ifBlank { if (dirId == 201) "我喜欢" else "" }
                if (name.isBlank()) return@forEach
                val coverUrl = if (dirId == 201) {
                    "local:liked"
                } else {
                    normalizeCover(p.str("diss_cover"))
                }
                found.putIfAbsent(
                    tid,
                    Playlist(
                        source = MusicSource.QQ,
                        id = tid,
                        name = name,
                        coverUrl = coverUrl,
                        trackCount = p.int("song_cnt"),
                        creator = nickname.ifBlank { "QQ 音乐" },
                    ),
                )
            }
        }

        // 2. 兜底：若创建列表为空，回退到个人主页聚合接口（只取「我喜欢」与自建歌单，不含收藏）
        if (found.isEmpty()) {
            runCatching {
                val text = http.getText(
                    "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg?cid=205360838&ct=20" +
                        "&userid=$uid&reqfrom=1&reqtype=0&format=json&g_tk=$gTk&loginUin=$uid&hostUin=0",
                    profileHeaders,
                )
                val data = Json.parseToJsonElement(text).jsonObject.obj("data")
                data?.arr("mymusic")?.objects().orEmpty().forEach { item ->
                    val id = item.long("id").takeIf { it > 0L }?.toString()
                        ?: item.str("id").takeIf { it.isNotBlank() && it != "0" }.orEmpty()
                    if (id.isBlank()) return@forEach
                    val title = item.str("title").ifBlank { "我喜欢" }
                    found.putIfAbsent(
                        id,
                        Playlist(
                            source = MusicSource.QQ,
                            id = id,
                            name = title,
                            coverUrl = "local:liked",
                            trackCount = item.int("num0"),
                            creator = nickname.ifBlank { "QQ 音乐" },
                        ),
                    )
                }
                data?.obj("mydiss")?.arr("list")?.objects().orEmpty().forEach { item ->
                    val id = item.str("dissid").ifBlank { item.long("dissid").takeIf { it > 0L }?.toString().orEmpty() }
                    val title = item.str("title").ifBlank { item.str("diss_name") }
                    if (id.isBlank() || title.isBlank()) return@forEach
                    val count = item.int("song_cnt").takeIf { it > 0 }
                        ?: Regex("""\d+""").find(item.str("subtitle"))?.value?.toIntOrNull()
                        ?: 0
                    found.putIfAbsent(
                        id,
                        Playlist(
                            source = MusicSource.QQ,
                            id = id,
                            name = title,
                            coverUrl = normalizeCover(item.str("picurl")),
                            trackCount = count,
                            creator = nickname.ifBlank { "QQ 音乐" },
                        ),
                    )
                }
            }
        }

        val result = found.values.toList()
        Log.i("qq.userPlaylists count=${result.size}")
        return result
    }
}
