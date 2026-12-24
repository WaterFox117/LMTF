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
            val bytes = runCatching {
                http.getBytes(
                    url,
                    mapOf(
                        "Referer" to "https://music.163.com/",
                        "Accept" to "image/avif,image/webp,image/*,*/*;q=0.8",
                    ),
                )
            }.getOrNull() ?: return@withContext null
            decodeAndCache(url, bytes)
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
