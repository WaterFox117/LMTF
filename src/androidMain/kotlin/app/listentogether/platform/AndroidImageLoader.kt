package app.listentogether.platform

import android.content.Context
import app.listentogether.core.Log
import app.listentogether.core.net.Http
import app.listentogether.core.platform.ImageLoader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 封面加载：Android 自带的 BitmapFactory + 内存 LRU。
 *
 * 没有引入 Coil：common 侧只暴露一个 `suspend load(url): ImageBitmap?`，
 * 用系统解码器 30 行就够，少一个图片库也少一层缓存/线程池。桌面端同理用 Skia 解码。
 */
class AndroidImageLoader(private val http: Http) : ImageLoader {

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
            val bitmap = runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
            if (bitmap != null) {
                synchronized(cache) {
                    cache[url] = bitmap
                    while (cache.size > 160) {
                        val iterator = cache.entries.iterator()
                        if (iterator.hasNext()) {
                            iterator.next()
                            iterator.remove()
                        }
                    }
                }
            }
            bitmap
        }.also { if (it == null) Log.i("image.load 失败 url=${url.take(80)}") }
    }
}
