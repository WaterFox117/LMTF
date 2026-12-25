package app.listentogether.platform

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.listentogether.core.net.Http
import app.listentogether.core.platform.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import java.io.File

/** 封面加载：内存 LRU，失败返回 null（界面显示渐变占位）。 */
class DesktopImageLoader(private val http: Http) : ImageLoader {
    private val cache = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)

    override suspend fun load(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        synchronized(cache) { cache[url] }?.let { return it }
        return withContext(Dispatchers.IO) {
            val headers = mapOf(
                "Referer" to if (url.contains("qq.com") || url.contains("gtimg.cn")) "https://y.qq.com/" else "https://music.163.com/",
                "Accept" to "image/avif,image/webp,image/*,*/*;q=0.8",
            )
            // QQ 个别专辑没有 800 大图，或者 800 图床会 404；依次退回 500 / 300。
            val candidates = if (url.contains("T002R800x800M000")) {
                listOf(
                    url,
                    url.replace("R800x800", "R500x500"),
                    url.replace("R800x800", "R300x300"),
                )
            } else {
                listOf(url)
            }
            for (candidate in candidates) {
                val bytes = runCatching { http.getBytes(candidate, headers) }.getOrNull() ?: continue
                decodeAndCache(url, bytes)?.let { return@withContext it }
            }
            null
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
            while (cache.size > 160) {
                val iterator = cache.entries.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
        }
        return bitmap
    }
}
