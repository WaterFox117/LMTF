package app.listentogether.platform

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import app.listentogether.core.Log
import java.io.File

/**
 * 全局唯一的 Media3 SimpleCache 单例。
 * ExoPlayer 要求同一个缓存目录在同一进程内只能有一个 SimpleCache 实例。
 */
@OptIn(UnstableApi::class)
object AndroidMediaCache {
    private const val MAX_BYTES = 256L * 1024L * 1024L
    private val lock = Any()

    @Volatile
    private var instance: SimpleCache? = null

    fun get(context: Context): SimpleCache {
        instance?.let { return it }
        return synchronized(lock) {
            instance ?: run {
                val dir = File(context.cacheDir, "media/exo_cache")
                dir.mkdirs()
                SimpleCache(
                    dir,
                    LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                    StandaloneDatabaseProvider(context.applicationContext),
                ).also { instance = it }
            }
        }
    }

    /** 线程安全地驱逐所有缓存键，不直接删除打开中的索引文件，避免 SimpleCache 异常。 */
    fun clear() {
        val cache = instance ?: return
        runCatching {
            cache.keys.toList().forEach { key ->
                runCatching { cache.removeResource(key) }
            }
        }.onFailure { Log.e("AndroidMediaCache.clear 失败", it) }
    }
}
