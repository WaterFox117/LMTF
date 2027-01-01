package app.listentogether.platform

import android.content.Context
import app.listentogether.core.Log
import app.listentogether.core.Storage
import java.io.File

/**
 * Android 存储：配置与日志放 `Context.filesDir`，音视频/图片/公告缓存放 `Context.cacheDir/media`。
 * 不写外部存储，不需要任何存储权限，卸载应用时干净移除。
 */
class AndroidStorage(private val context: Context) : Storage {

    private val root: File = context.filesDir
    private val cacheRoot: File = File(context.cacheDir, "media")
    private val logFile: File = File(root, "app.log")
    private val logLock = Any()

    init {
        runCatching { cacheRoot.mkdirs() }
        Log.sink = { line ->
            runCatching { android.util.Log.i("ResonantFennec", line) }
            synchronized(logLock) {
                runCatching {
                    if (logFile.exists() && logFile.length() > 2L * 1024L * 1024L) {
                        val tail = logFile.readText().takeLast(256 * 1024)
                        logFile.writeText(tail)
                    }
                    logFile.appendText(line + "\n")
                }
            }
        }
        Log.i("AndroidStorage root=${root.absolutePath} cache=${cacheRoot.absolutePath}")
    }

    override fun appDir(): String = root.absolutePath

    override fun cacheDir(): String = cacheRoot.absolutePath

    override fun isDefaultCacheDir(): Boolean = true

    override fun readText(name: String): String? {
        val file = File(root, name)
        return runCatching { if (file.isFile) file.readText() else null }.getOrNull()
    }

    override fun writeText(name: String, text: String) {
        val target = File(root, name)
        target.parentFile?.mkdirs()
        val tmp = File(root, "$name.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.writeText(text)
            tmp.delete()
        }
    }

    override fun cachePath(name: String): String {
        val safe = name.replace('\\', '/').split('/')
            .filter { it.isNotBlank() && it != ".." && it != "." }
        var file = cacheRoot
        safe.forEach { file = File(file, it) }
        file.parentFile?.mkdirs()
        return file.absolutePath
    }

    override fun cacheSizeBytes(): Long = runCatching {
        cacheRoot.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

    override fun clearCache() {
        AndroidMediaCache.clear()
        runCatching {
            cacheRoot.listFiles()?.forEach { child ->
                // exo_cache 由 SimpleCache 持有索引，已通过 AndroidMediaCache.clear() 安全驱逐
                if (child.name != "exo_cache") {
                    child.deleteRecursively()
                }
            }
        }
    }

    fun readRecentLogs(maxChars: Int = 8000): String = synchronized(logLock) {
        runCatching {
            if (!logFile.isFile) "" else logFile.readText().takeLast(maxChars)
        }.getOrDefault("")
    }
}
