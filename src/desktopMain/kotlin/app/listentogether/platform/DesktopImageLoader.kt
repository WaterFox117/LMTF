package app.listentogether.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.listentogether.core.Storage
import app.listentogether.core.net.Http
import app.listentogether.core.platform.ImageLoader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 封面加载器：按「专辑封面规范 Key」三级去重缓存。
 *
 *  - L1：内存 LRU（最多 160 张，支持 [peek] 同步命中）；
 *  - L2：本地磁盘 `cache/covers/<sha256>.img`（同一专辑只落盘一份，无论网易云 p1/p2 子域名或不同缩略图尺寸）；
 *  - L3：并发请求合并（同一张专辑歌单展开时多首曲目共享同一次网络下载）。
 */
class DesktopImageLoader(
    private val http: Http,
    private val storage: Storage? = null,
) : ImageLoader {

    private val cache = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap?>>()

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
            val loaded = withContext(Dispatchers.IO) {
                loadDisk(key)?.let { return@withContext it }

                val headers = mapOf(
                    "Referer" to if (url.contains("qq.com") || url.contains("gtimg.cn")) "https://y.qq.com/" else "https://music.163.com/",
                    "Accept" to "image/avif,image/webp,image/*,*/*;q=0.8",
                )
                for (candidate in downloadCandidates(url)) {
                    val bytes = runCatching { http.getBytes(candidate, headers) }.getOrNull() ?: continue
                    val bitmap = decodeAndCache(key, bytes) ?: continue
                    saveDisk(key, bytes)
                    return@withContext bitmap
                }
                null
            }
            created.complete(loaded)
            loaded
        } catch (t: Throwable) {
            created.complete(null)
            null
        } finally {
            inFlight.remove(key, created)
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
            val https = if (trimmed.startsWith("http://")) "https://" + trimmed.removePrefix("http://") else trimmed
            if (https.contains("gtimg.cn") && QQ_ALBUM_REGEX.containsMatchIn(https)) {
                val base = https.substringBefore('?')
                val r800 = base.replace(Regex("R\\d+x\\d+"), "R800x800")
                val r500 = base.replace(Regex("R\\d+x\\d+"), "R500x500")
                val r300 = base.replace(Regex("R\\d+x\\d+"), "R300x300")
                return listOf(r800, r500, r300).distinct()
            }
            if (https.contains(".126.net") || https.contains(".163.com")) {
                val base = https.substringBefore('?')
                return listOf("$base?param=640y640", base).distinct()
            }
            return listOf(https, trimmed).distinct()
        }
    }
}
