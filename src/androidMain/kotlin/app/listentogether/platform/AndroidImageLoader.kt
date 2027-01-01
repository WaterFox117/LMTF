package app.listentogether.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.listentogether.core.Log
import app.listentogether.core.Storage
import app.listentogether.core.net.Http
import app.listentogether.core.platform.ImageLoader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Android 图片加载器：内存 LRU + 磁盘缓存 + 并发去重 + 大图安全降采样。
 * 完整实现 peek / load / loadFile / loadBytes，供封面、房间公告图与 QQ 扫码二维码共用。
 */
class AndroidImageLoader(
    private val http: Http,
    private val storage: Storage,
) : ImageLoader {

    private val memory = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap?>>()

    override fun peek(url: String): ImageBitmap? {
        val key = canonicalKey(url)
        if (key.isEmpty()) return null
        return synchronized(memory) { memory[key] }
    }

    override suspend fun load(url: String): ImageBitmap? {
        val clean = url.trim()
        val key = canonicalKey(clean)
        if (key.isEmpty()) return null
        synchronized(memory) { memory[key] }?.let { return it }

        val existing = inFlight[key]
        if (existing != null) return existing.await()

        val deferred = CompletableDeferred<ImageBitmap?>()
        val prev = inFlight.putIfAbsent(key, deferred)
        if (prev != null) return prev.await()

        return try {
            val bitmap = withContext(Dispatchers.IO) {
                val diskFile = File(storage.cachePath("images/${sha256(key)}.img"))
                val diskBitmap = if (diskFile.isFile && diskFile.length() > 0L) {
                    decodeSampled(diskFile.readBytes())
                } else {
                    null
                }
                if (diskBitmap != null) {
                    return@withContext diskBitmap.asImageBitmap()
                }
                val bytes = runCatching {
                    http.getBytes(
                        clean,
                        mapOf(
                            "Referer" to if (clean.contains("qq.com", true)) "https://y.qq.com/" else "https://music.163.com/",
                            "Accept" to "image/avif,image/webp,image/*,*/*;q=0.8",
                        ),
                    )
                }.getOrNull() ?: return@withContext null
                val decoded = decodeSampled(bytes) ?: return@withContext null
                runCatching {
                    diskFile.parentFile?.mkdirs()
                    diskFile.writeBytes(bytes)
                }
                decoded.asImageBitmap()
            }
            if (bitmap != null) {
                putMemory(key, bitmap)
            } else {
                Log.i("image.load 失败 url=${clean.take(80)}")
            }
            deferred.complete(bitmap)
            bitmap
        } catch (t: Throwable) {
            deferred.complete(null)
            null
        } finally {
            inFlight.remove(key, deferred)
        }
    }

    override suspend fun loadFile(path: String): ImageBitmap? {
        val clean = path.trim()
        if (clean.isEmpty()) return null
        val key = "file:$clean"
        synchronized(memory) { memory[key] }?.let { return it }
        return withContext(Dispatchers.IO) {
            val file = File(clean)
            if (!file.isFile) return@withContext null
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@withContext null
            decodeSampled(bytes)?.asImageBitmap()?.also { putMemory(key, it) }
        }
    }

    override suspend fun loadBytes(bytes: ByteArray): ImageBitmap? {
        if (bytes.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    /** 供媒体通知栏读取 Android 原生 Bitmap。 */
    suspend fun loadAndroidBitmap(url: String): Bitmap? {
        val clean = url.trim()
        val key = canonicalKey(clean)
        if (key.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            val diskFile = File(storage.cachePath("images/${sha256(key)}.img"))
            if (diskFile.isFile && diskFile.length() > 0L) {
                return@withContext decodeSampled(diskFile.readBytes(), maxDim = 512)
            }
            val bytes = runCatching {
                http.getBytes(
                    clean,
                    mapOf(
                        "Referer" to if (clean.contains("qq.com", true)) "https://y.qq.com/" else "https://music.163.com/",
                        "Accept" to "image/avif,image/webp,image/*,*/*;q=0.8",
                    ),
                )
            }.getOrNull() ?: return@withContext null
            runCatching {
                diskFile.parentFile?.mkdirs()
                diskFile.writeBytes(bytes)
            }
            decodeSampled(bytes, maxDim = 512)
        }
    }

    private fun putMemory(key: String, bitmap: ImageBitmap) {
        synchronized(memory) {
            memory[key] = bitmap
            while (memory.size > 120) {
                val it = memory.entries.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
        }
    }

    private fun decodeSampled(bytes: ByteArray, maxDim: Int = 1024): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return@runCatching null
        var sample = 1
        while (w / sample > maxDim || h / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    private fun canonicalKey(url: String): String {
        val clean = url.trim()
        if (clean.isEmpty()) return ""
        val normalized = if (clean.startsWith("http://")) "https://" + clean.removePrefix("http://") else clean
        return normalized.substringBefore('?')
    }

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
