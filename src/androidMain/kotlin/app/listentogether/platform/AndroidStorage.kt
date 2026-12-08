package app.listentogether.platform

import android.content.Context
import app.listentogether.core.Log
import app.listentogether.core.Storage
import java.io.File

/**
 * Android 的存储：数据放 `Context.filesDir`，音频/图片缓存放 `Context.cacheDir`。
 *
 * 不写外部存储：不需要任何存储权限，卸载应用时数据和缓存一起清掉。
 */
class AndroidStorage(private val context: Context) : Storage {

    private val root: File = context.filesDir
    private val cacheRoot: File = File(context.cacheDir, "media")

    init {
        runCatching { cacheRoot.mkdirs() }
        Log.sink = { line ->
            runCatching { android.util.Log.i("LMTF", line) }
            runCatching { File(root, "app.log").appendText(line + "\n") }
        }
        Log.i("AndroidStorage root=${root.absolutePath} cache=${cacheRoot.absolutePath}")
    }

    override fun appDir(): String = root.absolutePath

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
        runCatching { cacheRoot.listFiles()?.forEach { it.deleteRecursively() } }
    }
}
