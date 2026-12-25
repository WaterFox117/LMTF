package app.listentogether.core.net

import app.listentogether.core.MusicException
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess

const val MUSIC_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

/** 轻量 HTTP 封装：每个平台自行带 Cookie 头，避免依赖 Ktor 的 Cookie 存储。 */
class Http(private val client: HttpClient) {

    /** 打开一个 WebSocket；QQ 音乐 App 扫码的状态推送走这条连接。 */
    suspend fun webSocket(
        url: String,
        headers: Map<String, String> = emptyMap(),
        block: suspend DefaultClientWebSocketSession.() -> Unit,
    ) {
        try {
            client.webSocket(url, request = {
                timeout {
                    requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                    socketTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                }
                headers.forEach { (name, value) -> header(name, value) }
            }) {
                block()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: MusicException) {
            throw e
        } catch (e: Exception) {
            throw MusicException("网络连接失败：${e.message ?: e::class.simpleName}", e)
        }
    }

    suspend fun getText(url: String, headers: Map<String, String> = emptyMap()): String =
        execute(url, HttpMethod.Get, null, ContentType.Text.Plain, headers).bodyAsText()

    suspend fun getBytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray =
        execute(url, HttpMethod.Get, null, null, headers).bodyAsBytes()

    suspend fun postForm(url: String, form: String, headers: Map<String, String> = emptyMap()): String =
        execute(url, HttpMethod.Post, form, ContentType.Application.FormUrlEncoded, headers).bodyAsText()

    suspend fun postJson(url: String, body: String, headers: Map<String, String> = emptyMap()): String =
        execute(url, HttpMethod.Post, body, ContentType.Application.Json, headers).bodyAsText()

    suspend fun putJson(url: String, body: String, headers: Map<String, String> = emptyMap()): String =
        execute(url, HttpMethod.Put, body, ContentType.Application.Json, headers).bodyAsText()

    suspend fun patchJson(url: String, body: String, headers: Map<String, String> = emptyMap()): String =
        execute(url, HttpMethod.Patch, body, ContentType.Application.Json, headers).bodyAsText()

    suspend fun delete(url: String, headers: Map<String, String> = emptyMap()): String =
        execute(url, HttpMethod.Delete, null, null, headers).bodyAsText()

    /** 需要读取 Set-Cookie 时用这个。 */
    suspend fun postFormResponse(
        url: String,
        form: String,
        headers: Map<String, String> = emptyMap(),
    ): HttpResponse = execute(url, HttpMethod.Post, form, ContentType.Application.FormUrlEncoded, headers)

    suspend fun getResponse(url: String, headers: Map<String, String> = emptyMap()): HttpResponse =
        execute(url, HttpMethod.Get, null, null, headers)

    /**
     * 只读响应头、不下载正文：用来判断一个地址到底是不是音频。
     * 网易云的 `song/media/outer/url` 在歌曲没有版权时会 302 到 `music.163.com/404` 的 HTML 页面，
     * 光看「有没有地址」判断不出来，只能真的请求一下看 Content-Type。
     */
    suspend fun probeContentType(url: String, headers: Map<String, String> = emptyMap()): String? = runCatching {
        var type: String? = null
        client.prepareGet(url) {
            header(HttpHeaders.UserAgent, MUSIC_USER_AGENT)
            header(HttpHeaders.Range, "bytes=0-1")
            headers.forEach { (k, v) -> header(k, v) }
        }.execute { response ->
            if (response.status.value in 200..299) {
                type = response.headers[HttpHeaders.ContentType]
            }
        }
        type
    }.getOrNull()

    private suspend fun execute(
        url: String,
        method: HttpMethod,
        body: String?,
        contentType: ContentType?,
        headers: Map<String, String>,
    ): HttpResponse {
        val response = try {
            client.request(url) {
                this.method = method
                header("User-Agent", MUSIC_USER_AGENT)
                headers.forEach { (k, v) -> header(k, v) }
                if (body != null) {
                    if (contentType != null) contentType(contentType)
                    setBody(body)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 取消要原样抛出，否则会被上层当成“网络失败”进而降级到试听地址。
            throw e
        } catch (e: Exception) {
            throw MusicException("网络连接失败：${e.message ?: e::class.simpleName}", e)
        }
        if (!response.status.isSuccess()) {
            val errorBody = runCatching { response.bodyAsText() }.getOrElse { "" }
            val detail = Regex("\"message\"\\s*:\\s*\"([^\"]+)\"").find(errorBody)?.groupValues?.getOrNull(1)
                ?: errorBody.takeIf { it.isNotBlank() && it.length < 200 }
            throw MusicException(
                "请求失败（HTTP ${response.status.value}）" + if (!detail.isNullOrBlank()) "：$detail" else "",
            )
        }
        return response
    }
}

/**
 * 最简单的 Cookie 容器：按 name=value 保存，支持从浏览器 Cookie 字符串导入、从响应 Set-Cookie 吸收。
 */
class CookieJar(initial: String = "") {
    private val values = LinkedHashMap<String, String>()

    init {
        load(initial)
    }

    fun clear() {
        values.clear()
    }

    /** 用一份新的 Cookie 完整替换当前内容，用于登录 / 退出。 */
    fun replace(raw: String) {
        values.clear()
        load(raw)
    }

    fun load(raw: String) {
        raw.split(';', '\n').forEach { part ->
            val p = part.trim()
            if (p.isEmpty()) return@forEach
            val eq = p.indexOf('=')
            if (eq <= 0) return@forEach
            values[p.substring(0, eq).trim()] = p.substring(eq + 1).trim()
        }
    }

    fun absorb(setCookies: List<String>) {
        setCookies.forEach { cookie ->
            val first = cookie.substringBefore(';').trim()
            val eq = first.indexOf('=')
            if (eq > 0) values[first.substring(0, eq).trim()] = first.substring(eq + 1).trim()
        }
    }

    fun value(name: String): String? = values[name]

    fun isEmpty(): Boolean = values.isEmpty()

    fun export(): String = values.entries.joinToString("; ") { "${it.key}=${it.value}" }

    fun header(extra: String = ""): String {
        val all = ArrayList<String>(values.size + 2)
        if (extra.isNotBlank()) all += extra
        values.forEach { (k, v) -> all += "$k=$v" }
        return all.joinToString("; ")
    }
}
