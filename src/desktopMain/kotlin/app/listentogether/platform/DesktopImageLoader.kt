package app.listentogether.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.listentogether.core.Log
import app.listentogether.core.Storage
import app.listentogether.core.net.Http
import app.listentogether.core.net.MUSIC_USER_AGENT
import app.listentogether.core.platform.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import java.io.File
import java.net.URI
import java.net.http.HttpClient as JavaHttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * 封面加载器：按「专辑封面规范 Key」三级去重缓存。
 *
 *  - L1：内存 LRU（最多 160 张，支持 [peek] 同步命中）；
 *  - L2：本地磁盘 `cache/covers/<sha256>.img`（同一专辑只落盘一份，无论网易云 p1/p2 子域名或不同缩略图尺寸）；
 *  - L3：并发请求合并（同一张专辑歌单展开时多首曲目共享同一次网络下载）。
 */
class DesktopImageLoader(
    @Suppress("UNUSED_PARAMETER") private val http: Http,
    private val storage: Storage? = null,
) : ImageLoader {

    private val cache = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap?>>()
    // 使用 JDK 原生 HttpClient：原生 JSSE TLS + HTTP/2 连接复用 + 独立短超时，避免 Ktor CIO 在图床边缘卡 35 秒。
    private val imageHttpClient: JavaHttpClient = JavaHttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4))
        .followRedirects(JavaHttpClient.Redirect.ALWAYS)
        .build()

    override fun peek(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        val key = canonicalKey(url)
        return synchronized(cache) { cache[key] }
    }

    override suspend fun load(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        val key = canonicalKey(url)
        synchronized(cache) { cache[key] }?.let { return it }

        // 合并同一专辑封面的并发下载请求，避免一张 20 首歌的专辑同时发起 20 次封面下载。
        val created = CompletableDeferred<ImageBitmap?>()
        val existing = inFlight.putIfAbsent(key, created)
        if (existing != null) return existing.await()

        return try {
            val fromDisk = withContext(Dispatchers.IO) { loadDisk(key) }
            if (fromDisk != null) {
                created.complete(fromDisk)
                return fromDisk
            }

            val candidates = downloadCandidates(url)
            var loaded: ImageBitmap? = null
            for (candidate in candidates) {
                val headers = buildHeaders(candidate)
                val bytes = fetchBytes(candidate, headers) ?: continue
                val bitmap = withContext(Dispatchers.IO + NonCancellable) {
                    val decoded = decodeAndCache(key, bytes)
                    if (decoded != null) saveDisk(key, bytes)
                    decoded
                }
                if (bitmap != null) {
                    loaded = bitmap
                    break
                } else {
                    Log.i("cover.decodeFail url=$candidate bytes=${bytes.size}")
                }
            }
            if (loaded == null) {
                Log.i("cover.allFailed url=$url tried=${candidates.size}")
            }
            created.complete(loaded)
            loaded
        } catch (ce: CancellationException) {
            created.complete(null)
            throw ce
        } catch (t: Throwable) {
            Log.e("cover.error url=$url", t)
            created.complete(null)
            null
        } finally {
            inFlight.remove(key, created)
        }
    }

    private fun buildHeaders(url: String): Map<String, String> {
        val lower = url.lowercase()
        val headers = LinkedHashMap<String, String>(2)
        when {
            lower.contains("qq.com") || lower.contains("gtimg.cn") || lower.contains("qpic.cn") || lower.contains("qlogo.cn") ->
                headers["Referer"] = "https://y.qq.com/"
            lower.contains("126.net") || lower.contains("163.com") ->
                headers["Referer"] = "https://music.163.com/"
        }
        // 不声明 image/avif：避免腾讯等图床协商下发桌面端 Skia 解码失败的 AVIF 格式。
        headers["Accept"] = "image/webp,image/jpeg,image/png,image/*;q=0.8"
        return headers
    }

    private suspend fun fetchBytes(url: String, headers: Map<String, String>): ByteArray? {
        val uri = runCatching { URI.create(url) }.getOrNull() ?: return null
        val reqBuilder = HttpRequest.newBuilder()
            .uri(uri)
            .timeout(Duration.ofSeconds(6))
            .GET()
            .header("User-Agent", MUSIC_USER_AGENT)
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        val request = reqBuilder.build()
        return suspendCancellableCoroutine { cont ->
            val future = imageHttpClient.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
            cont.invokeOnCancellation { future.cancel(true) }
            future.whenComplete { response, error ->
                if (!cont.isActive) return@whenComplete
                if (error != null) {
                    val cause = error.cause ?: error
                    Log.i("cover.fetchFail url=$url err=${cause::class.simpleName}: ${cause.message ?: ""}")
                    cont.resume(null)
                    return@whenComplete
                }
                val code = response.statusCode()
                val contentType = response.headers().firstValue("content-type").orElse("").lowercase()
                if (code !in 200..299 || contentType.contains("text/") || contentType.contains("html") || contentType.contains("json")) {
                    Log.i("cover.fetchFail url=$url status=$code type=$contentType")
                    cont.resume(null)
                    return@whenComplete
                }
                val body = response.body()
                cont.resume(if (body != null && body.isNotEmpty()) body else null)
            }
        }
    }

    override suspend fun loadFile(path: String): ImageBitmap? {
        if (path.isBlank()) return null
        val key = "file:$path"
        synchronized(cache) { cache[key] }?.let { return it }
        return withContext(Dispatchers.IO) {
            val bytes = runCatching { File(path).readBytes() }.getOrNull() ?: return@withContext null
            decodeAndCache(key, bytes)
        }
    }

    override suspend fun loadBytes(bytes: ByteArray): ImageBitmap? {
        if (bytes.isEmpty()) return null
        val key = "bytes:${bytes.size}:${bytes.contentHashCode()}"
        synchronized(cache) { cache[key] }?.let { return it }
        return withContext(Dispatchers.IO) { decodeAndCache(key, bytes) }
    }

    private fun decodeAndCache(key: String, bytes: ByteArray): ImageBitmap? {
        val bitmap = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull() ?: return null
        synchronized(cache) {
            cache[key] = bitmap
            while (cache.size > MAX_MEMORY_ENTRIES) {
                val iterator = cache.entries.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
        }
        return bitmap
    }

    private fun diskFile(canonicalKey: String): File? {
        val s = storage ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonicalKey.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(s.cachePath("covers/$digest.img"))
    }

    private fun loadDisk(canonicalKey: String): ImageBitmap? {
        val file = diskFile(canonicalKey) ?: return null
        if (!file.isFile || file.length() <= 0L) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val bitmap = decodeAndCache(canonicalKey, bytes)
        if (bitmap != null) {
            runCatching { file.setLastModified(System.currentTimeMillis()) }
        } else {
            runCatching { file.delete() }
        }
        return bitmap
    }

    private fun saveDisk(canonicalKey: String, bytes: ByteArray) {
        val target = diskFile(canonicalKey) ?: return
        runCatching {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
            tmp.writeBytes(bytes)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            trimDiskCacheIfNeeded(target.parentFile)
        }.onFailure {
            Log.e("cover.saveDiskFail key=$canonicalKey", it)
        }
    }

    private fun trimDiskCacheIfNeeded(dir: File?) {
        if (dir == null || !dir.isDirectory) return
        val files = dir.listFiles { f -> f.isFile && f.extension == "img" } ?: return
        if (files.size <= MAX_DISK_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - (MAX_DISK_FILES * 8 / 10))
            .forEach { runCatching { it.delete() } }
    }

    companion object {
        private const val MAX_MEMORY_ENTRIES = 160
        private const val MAX_DISK_FILES = 1500
        private val QQ_ALBUM_REGEX = Regex("T002R\\d+x\\d+M000([^.?/]+)")
        private val NETEASE_HOST_REGEX = Regex("^https?://[^/]*(?:126\\.net|163\\.com)(/[^?#]*)", RegexOption.IGNORE_CASE)

        /**
         * 把同一专辑的不同 CDN 节点 / 协议 / 尺寸参数归一化成唯一封面 Key：
         * - 网易云：`p1/p2/p3/p4.music.126.net/<path>?param=...` → `netease:<path>`
         * - QQ 音乐：`T002R800x800M000<mid>.jpg` / `T002R300x300M000<mid>.jpg` → `qq:album:<mid>`
         */
        fun canonicalKey(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            QQ_ALBUM_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { mid ->
                return "qq:album:$mid"
            }
            NETEASE_HOST_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { path ->
                return "netease:${path.trimStart('/')}"
            }
            return "url:${trimmed.removePrefix("https://").removePrefix("http://").substringBefore('#')}"
        }

        /** 为首次下载构造单一最佳清晰度地址，确保同专辑只需下载一次即可兼顾大图舞台与缩略图列表。 */
        private fun downloadCandidates(rawUrl: String): List<String> {
            val trimmed = rawUrl.trim()
            val https = if (trimmed.startsWith("http://", ignoreCase = true)) {
                "https://" + trimmed.substring(7)
            } else {
                trimmed
            }
            val httpFallback = if (https.startsWith("https://", ignoreCase = true)) {
                "http://" + https.substring(8)
            } else {
                trimmed
            }
            if (https.contains("gtimg.cn", ignoreCase = true) && QQ_ALBUM_REGEX.containsMatchIn(https)) {
                val base = https.substringBefore('?')
                val r800 = base.replace(Regex("R\\d+x\\d+"), "R800x800")
                val r500 = base.replace(Regex("R\\d+x\\d+"), "R500x500")
                val r300 = base.replace(Regex("R\\d+x\\d+"), "R300x300")
                return listOf(r800, r500, r300, httpFallback).distinct()
            }
            if (https.contains(".126.net", ignoreCase = true) || https.contains(".163.com", ignoreCase = true)) {
                val base = https.substringBefore('?')
                return listOf("$base?param=640y640", base).distinct()
            }
            val list = mutableListOf(https)
            if (https.contains("qpic.y.qq.com", ignoreCase = true)) {
                list += https.replace("qpic.y.qq.com", "p.qpic.cn", ignoreCase = true)
            } else if (https.contains("p.qpic.cn", ignoreCase = true)) {
                list += https.replace("p.qpic.cn", "qpic.y.qq.com", ignoreCase = true)
            }
            list += httpFallback
            list += trimmed
            return list.distinct()
        }
    }
}
