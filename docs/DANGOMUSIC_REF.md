# DangoMusic 参考：音乐播放 & 登录持久化

> 仓库 `github.com/Sorihiko/DangoMusic`，main @ `d6ddc6a`（2026-11-21），浅克隆于 `.ref/DangoMusic/`。路径前缀省略 `common/core/src/main/kotlin/me/sorihiko/dango/`；`:n` 为行号。
> 总览：三个音源全部直连官方域名（`music.163.com` / `interface.music.163.com` / `u.y.qq.com` / `c.y.qq.com` / `*.kugou.com`），全仓库无第三方 API 镜像、无自建代理；播放一律「先解析 URL → 整首下载进内存 → 解码」，不落临时文件。

## A. 网易云：播放地址怎么拿

**照抄要点**
- 入口 `NeteaseApi.songUrl(track)` → `playerUrl(id)` → `NeteasePlayback.resolve(id)`；按音质档位从高到低循环，末尾追加 `"legacy"` 兜底。
- 首选 **eapi**（不是 weapi、不是裸 api）：`POST https://interface.music.163.com/eapi/song/enhance/player/url/v1`，`Content-Type: application/x-www-form-urlencoded`，body 只有 `params=<大写HEX>`。
- eapi 加密：明文 `path-36cd479b6b5-{json}-36cd479b6b5-{digest}`；`digest=md5("nobody"+path+"use"+json+"md5forencrypt")`；`path` 用**带 /api 前缀**的 `/api/song/enhance/player/url/v1`（拼 URL 时才去 /api）；AES-128-**ECB**、key `e82ckenh8dichen8`、输出大写 hex。
- eapi 的 JSON：`ids:"[歌曲id]"`、`level:"lossless|exhigh|standard"`、`encodeType:"flac|mp3"`，再加 `header{os:"pc",appver:"2.10.13",requestId,MUSIC_U,MUSIC_A,__csrf}`（本地 cookie 的登录项塞进加密体，服务端据此认登录）。
- 必备请求头：`Cookie: <本地cookie>; os=pc; appver=2.10.13`、`Referer: https://music.163.com/`、`User-Agent`（eapi 用 `Mozilla/5.0`，普通 GET 用 Chrome 124 UA 串）。**没有 RealIP / X-Real-IP / X-Forwarded-For**。
- 回退链 ①eapi 各档 →②legacy 明文 `GET https://music.163.com/api/song/enhance/player/url?ids=[id]&br=192000` →③变灰歌查替代版本 `GET /api/v3/song/detail?c=[{"id":id}]`（`privileges[0].st<0` 时取 `songs[0].noCopyrightRcmd.songId`）再走 ① →④外链 `https://music.163.com/song/media/outer/url?id=<id>.mp3`。
- 回包取值：根 `code==200`，`data[]` 中挑 `id ∈ {歌曲id, 云盘上传id}` 的行，读 `url/type/code/freeTrialInfo/gain/peak`；`type` 只接受 `mp3|ogg|vorbis|flac`，`freeTrialInfo` 是对象即「仅试听」。
- 错误码：`301`→登录过期（仅已登录时抛）、`-462/405/429`→被风控稍后重试、`url` 为空=无权限；云盘曲目用 `[上传id, 曲库id]` 双 id 依次试，**不**回退外链/替代版本。

```kotlin
// music/NeteasePlayerRequest.kt:17-24  eapi 加密（path 参与 MD5）
    private fun encodePath(path: String, json: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(("nobody" + path + "use" + json + "md5forencrypt").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        val plain = path + "-36cd479b6b5-" + json + "-36cd479b6b5-" + digest
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec("e82ckenh8dichen8".toByteArray(Charsets.US_ASCII), "AES"))
        return cipher.doFinal(plain.toByteArray(Charsets.UTF_8)).joinToString("") { "%02X".format(it.toInt() and 255) }
    }
// music/NeteasePlayerRequest.kt:30,34-37,49（省略 header 组装，见要点 4）
        val conn = URL("https://interface.music.163.com/eapi" + path.removePrefix("/api")).openConnection() as HttpURLConnection
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.setRequestProperty("Cookie", cookies)
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            conn.setRequestProperty("Referer", "https://music.163.com/")
            conn.outputStream.use { it.write(("params=" + URLEncoder.encode(encodePath(path, payload.toString()), "UTF-8")).toByteArray(Charsets.US_ASCII)) }
// music/NeteaseApi.kt:530-531,526  两段式请求 + 最后外链回退
        if (stage == "v1") NeteasePlayerRequest.post(body, cookieHeader())
        else getJson("https://music.163.com/api/song/enhance/player/url?ids=" + enc("[$id]") + "&br=192000")
        return SongUrl("https://music.163.com/song/media/outer/url?id=${track.id}.mp3", false)
// music/NeteasePlayback.kt:57,60-62  回包取值（58-59 行为 URL 合法性检查）
        val url = row.text("url")
        val type = row.text("type").lowercase(java.util.Locale.ROOT)
        if (type.isNotEmpty() && type !in setOf("mp3", "ogg", "vorbis", "flac")) return null
        val trial = row.get("freeTrialInfo")?.isJsonObject == true
```

## B. 网易云：登录态保存 / 恢复 / 校验

**照抄要点**
- 存储：**纯文本** `config/dangomusic/netease_cookie.txt`（`DangoMusic.instance.clientDir` = `.minecraft/config/dangomusic/`），内容就是整条 cookie 串，无 JSON、无加密；首次启动 `ensureCookieFile()` 建空文件便于用户填。
- 恢复容错：文件里只有值没有 `=` 时自动补成 `MUSIC_U=<值>`；`loggedIn` 只判断本地串是否含 `MUSIC_U=`，**纯本地、不发请求**。
- 写入时机：扫码返回 `code==803` 后从 `Set-Cookie` 只挑 `MUSIC_U __csrf MUSIC_A_T MUSIC_R_T NMTID`，用 `"; "` 拼接后 `saveCookie()` 覆盖写盘，并清空缓存的 userId/nickname/avatar/红心。
- 服务端校验：**没有调用 `/api/login/status`**。校验是隐式的——`resolveUser()` 里 `GET https://music.163.com/api/nuser/account/get` 取 `profile.userId/nickname/avatarUrl`（退路 `account.id`）；失败再退读本机网易云 `webdata/file/recentListen` 的 `uid`。
- 触发点：`userPlaylists()`、`loadLiked()`、云盘、歌词都先调 `resolveUser()`，所以打开播放器拉歌单就等价完成一次 cookie 有效性验证。
- 请求统一用 `cookieHeader()` = `<cookie>; os=pc; appver=2.10.13`；`csrf_token` 从 `__csrf=` 取，weapi 写操作必带；退出=`saveCookie("")` 写空文件。

```kotlin
// music/NeteaseApi.kt:36,49,51,58-62  路径 + 读取容错 + 保存
    private val cookieFile: File get() = DangoMusic.instance.clientDir.resolve("netease_cookie.txt").toFile()
        var c = String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim()
        if (!c.contains("=")) c = "MUSIC_U=$c"
    fun saveCookie(cookie: String) {
        try {
            val f = cookieFile
            f.parentFile.mkdirs()
            f.writeText(cookie, StandardCharsets.UTF_8)
// music/NeteaseLogin.kt:106,111,113  扫码成功后只留这几项
        val wanted = setOf("MUSIC_U", "__csrf", "MUSIC_A_T", "MUSIC_R_T", "NMTID")
            if (name in wanted && kv.length > name.length + 1) parts += kv
        return parts.joinToString("; ")
// music/NeteaseApi.kt:100,103  唯一的服务端校验（account/get，不是 login/status）；104-108 行再填 nickname/avatar
                val o = getJson("https://music.163.com/api/nuser/account/get")
                val id = profile?.get("userId")?.asLong ?: account?.get("id")?.asLong ?: 0L
```

## C. QQ 音乐：登录态 + vkey

**照抄要点**
- 本仓库**不用 `qm_keyst`、不用 `getplaysongvkey`**。凭证是 cookie `qqmusic_uin`（数字 uin）+ `qqmusic_key`（musickey），可选 `login_type`；请求体里叫 `authst`，配 `g_tk=hash33(musickey)` 与 `tmeLoginType`。
- 存储：`config/dangomusic/qq_session.json`（`${source.key}_session.json`），结构 `source/userId/nickname/token/deviceId/loginType/avatarUrl/renewal/cookies[]{origin,name,value,domain,path,expires}`；写入 `.tmp` + `REPLACE_EXISTING` **原子替换**。
- 恢复校验：`source` 必须为 `qq`；cookie 的 `origin` 必须 https 且命中白名单（`y.qq.com`/`u.y.qq.com`/`c.y.qq.com`/`ptlogin2.qq.com`/`graph.qq.com`…）；`domain` 必须是 `qq.com` 或子域；`expires` 未过期（0=会话 cookie）；最后必须存在 `qqmusic_key` 且 `userId` 为 `[0-9]{1,20}` 且不全 0，否则整份会话作废、要求重新扫码。
- 登录：`CreateQRCode`（module `music.login.LoginServer`，`POST https://u.y.qq.com/cgi-bin/musicu.fcg`，**JSON 明文、无签名加密**），`comm{ct:23,cv:0}` + `param{tmeAppID:"qqmusic",ct:19,cv:2201}`；手机确认通过 **MQTT5 over WebSocket**（`mu.y.qq.com:443/ws/handshake`，topic `management.qrcode_login/<qrId>`）推 `cookies` 事件。
- 收票后必须再换一次票：`LoginServer.Login`，`param{musicid,qrCodeID,token,loginType:6,needCookie:1}`、`comm.tmeLoginType=6`；回包给 `musickey` + `refresh_key`，再调 `music.UserInfo.userInfoServer/GetLoginUserInfo` 校验（`1000/104400/104401` 重试一次）。
- 续期：`LoginServer.Login` 带 `loginMode:2` + `openid/refresh_token/str_musicid/musickey/unionid/refresh_key`；到期前 **36h** 触发，失败 10 分钟后再试，成功同样落盘。
- vkey：桌面 `module=music.vkey.GetVkey, method=UrlGetVkey`（`comm{ct:19,cv:2201}`）；回退 `vkey.GetVkeyServer/CgiGetVkey`（`comm{ct:24,cv:0}` + `param{loginflag:1,platform:"20"}`）。参数 `guid`（随机 10 位数字）、`uin`、`ctx:0`、`filename[]="M800<media_mid>.mp3"`（无损 `F000…flac`）、`songmid[]`、`songtype[]=0`。
- 取地址：`req_0.data.sip[]` + `midurlinfo[].purl`（相对路径，`result!=0` 跳过）；https 前缀优先，兜底 `https://isure.stream.qqmusic.qq.com/`，只收 `.mp3/.flac`；`purl` 为空且已登录时补调一次 `GetLoginUserInfo` 区分「过期」与「无资源」。

```kotlin
// music/NativeAccount.kt:40,109-112  会话文件与原子写
    private fun path(source: MusicSource) = DangoMusic.instance.clientDir.resolve("${source.key}_session.json")
        Files.createDirectories(target.parent)
        val temporary = target.resolveSibling(target.fileName.toString() + ".tmp")
        Files.write(temporary, root.toString().toByteArray(Charsets.UTF_8))
        Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
// music/NativeAccount.kt:76-77  qqmusic_key 是恢复的门槛
                    if (account.userId.matches(Regex("[0-9]{1,20}")) && account.userId.any { it != '0' } &&
                        (if (source == MusicSource.QQ) manager.cookieStore.cookies.any { it.name == "qqmusic_key" } else account.token.isNotEmpty())) accounts[source] = account
// music/QqPlayback.kt:62-66  登录态放 comm
                addProperty("ct", if (desktop) 19 else 24); addProperty("cv", if (desktop) 2201 else 0)
                if (account != null) {
                    val key = NativeAccounts.cookie(account.cookies,"qqmusic_key")
                    addProperty("uin",account.userId); addProperty("authst",key)
                    addProperty("g_tk",NativeAccounts.hash33(key)); addProperty("tmeLoginType",account.loginType)
                }
// music/QqPlayback.kt:29,32-35  vkey 请求参数（按音质列文件）
                addProperty("guid", guid); addProperty("uin", account?.userId ?: "0"); addProperty("ctx", 0)
                val files = PlaybackQuality.wanted.qqFiles
                add("filename", JsonArray().apply { for ((prefix, ext) in files) add(JsonPrimitive("$prefix$media.$ext")) })
                add("songmid", JsonArray().apply { repeat(files.size) { add(JsonPrimitive(track.nativeId)) } })
                add("songtype", JsonArray().apply { repeat(files.size) { add(JsonPrimitive(0)) } })
// music/QqRenewal.kt:51-55  续期（loginMode=2）
            addProperty("str_musicid", renewal.text("str_musicid").ifEmpty { account.userId })
            addProperty("musickey", key)
            addProperty("unionid", renewal.text("unionid"))
            addProperty("refresh_key", renewal.text("refresh_key"))
            addProperty("loginMode", 2)
```

## D. 播放器本身怎么取音频

**照抄要点**
- **不是流式播放**：`MusicPlayer.load()` 先把整首下载成 `ByteArray` 放内存，再从 `ByteArrayInputStream` 解码（JLayer 解 MP3、内置 JOrbis 解 Vorbis、自写 `FlacReader` 解 FLAC），seek 靠 `skipTo` 逐帧丢弃。无临时文件、无 `RandomAccessFile`。
- 网易云走 `NeteaseApi.request(url)`：手动跟 302（最多 6 跳，http↔https 均可）；**仅当 host 以 `music.163.com` 结尾**才加 `Referer` 与 `Cookie`，CDN（`*.music.126.net`）只带 `User-Agent + Accept`——正好覆盖 `song/media/outer/url` 302 到 CDN 的外链。
- QQ 走 `SourceHttp.bytes(url, "https://y.qq.com/")`：**必带** `Referer: https://y.qq.com/`、`User-Agent: Mozilla/5.0`、`Accept-Encoding: identity`，且**从不发 cookie**（CDN 与登录 cookie 隔离）；酷狗用 `https://m.kugou.com/`。
- 两者都 `instanceFollowRedirects=false` 手写跳转、8s 连接/15s 读取、`maxBytes=64MB`；失败判定 `bytes==null || empty || (非云盘 && size<10_000)` → 提示无权限，3 秒后自动跳下一首，连败 10 首停止。
- 拿到 bytes 后才算时长/响度（`AudioAnalysis`）、按 `gain/peak` 做响度均衡，输出到 Java Sound `SourceDataLine` 或游戏 OpenAL。

```kotlin
// music/MusicPlayer.kt:391,396-397,399-401  唯一取音频入口：整首下载进内存
            val url = if (track.source == MusicSource.KUGOU) kugou?.info else MusicSources.api(track.source).songUrl(track)
            val bytes = kugou?.bytes ?: if (track.source == MusicSource.NETEASE) NeteaseApi.request(url.url)
                else SourceHttp.bytes(url.url, if (track.source == MusicSource.QQ) "https://y.qq.com/" else "https://m.kugou.com/")
            if (bytes == null || bytes.isEmpty() || (!track.cloud && bytes.size < 10_000)) {
                return fail(gen, if (track.source != MusicSource.NETEASE) "Unable to download this guest MP3. Try another song."
                    else if (NeteaseApi.loggedIn) "这首歌没有播放权限" else "需要登录才能播放（VIP 歌曲）")
// music/NeteaseApi.kt:646-649  仅官方域带 Referer/Cookie
                if (URL(current).host.endsWith("music.163.com")) {
                    conn.setRequestProperty("Referer", "https://music.163.com/")
                    val c = cookie()
                    conn.setRequestProperty("Cookie", if (c.isEmpty()) "os=pc; appver=2.10.13" else "$c; os=pc; appver=2.10.13")
                }
// music/SourceHttp.kt:31-33  QQ/酷狗 CDN：Referer + UA，无 cookie
                conn.setRequestProperty("User-Agent", "Mozilla/5.0")
                conn.setRequestProperty("Referer", referer)
                conn.setRequestProperty("Accept-Encoding", "identity")
```
