package app.listentogether.platform

import app.listentogether.core.Log
import app.listentogether.core.Storage
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Windows / Linux / macOS 的用户目录与缓存。
 *
 * 关键点：某些环境下 %APPDATA% 不可写（受限令牌、漫游目录重定向、杀软拦截等），
 * 以前这里直接抛异常且异常被上层 runCatching 吞掉，表现为「登录后重启要重新扫码」「点播放没反应」。
 * 现在启动时逐个探测候选目录，选第一个真正能写的，并把选择结果写进日志。
 */
class DesktopStorage : Storage {

    private val probeNotes = mutableListOf<String>()
    private val root: Path = pickRoot()

    init {
        val logFile = runCatching { root.resolve("app.log") }.getOrNull()
        Log.sink = { line -> appendLine(logFile, line) }
        Log.i("DesktopStorage root=$root")
        probeNotes.forEach { Log.i("storage probe: $it") }
        Log.i("env APPDATA=${System.getenv("APPDATA")} LOCALAPPDATA=${System.getenv("LOCALAPPDATA")} user.home=${System.getProperty("user.home")}")
    }

    override fun appDir(): String = root.toString()

    override fun readText(name: String): String? {
        val file = root.resolve(name)
        if (!Files.isRegularFile(file)) {
            // 回退目录里可能有上一份数据（例如原来写在临时目录），尝试读一下
            val alt = fallbackRoots().map { it.resolve(name) }.firstOrNull { Files.isRegularFile(it) }
            if (alt == null) return null
            return runCatching { Files.readString(alt, StandardCharsets.UTF_8) }.getOrNull()
        }
        return runCatching { Files.readString(file, StandardCharsets.UTF_8) }.getOrNull()
    }

    override fun writeText(name: String, text: String) {
        Files.createDirectories(root)
        val target = root.resolve(name)
        val tmp = root.resolve("$name.tmp")
        Files.writeString(tmp, text, StandardCharsets.UTF_8)
        runCatching {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onFailure {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    override fun cachePath(name: String): String {
        val cache = runCatching {
            val dir = root.resolve("cache")
            Files.createDirectories(dir)
            ensureWritable(dir)
            dir
        }.getOrElse { error ->
            Log.e("cache dir 不可写，改用临时目录", error)
            val dir = Path.of(System.getProperty("java.io.tmpdir"), "ListenTogether", "cache")
            Files.createDirectories(dir)
            dir
        }
        val safe = name.replace("\\", "/").split('/').filter { it.isNotBlank() && it != ".." && it != "." }
        var path = cache
        safe.forEach { path = path.resolve(it) }
        runCatching { Files.createDirectories(path.parent) }
        return path.toString()
    }

    override fun cacheSizeBytes(): Long {
        val cache = root.resolve("cache")
        if (!Files.exists(cache)) return 0L
        return runCatching {
            Files.walk(cache).use { stream ->
                stream.filter { Files.isRegularFile(it) }.mapToLong { runCatching { Files.size(it) }.getOrDefault(0L) }.sum()
            }
        }.getOrDefault(0L)
    }

    override fun clearCache() {
        val cache = root.resolve("cache")
        if (!Files.exists(cache)) return
        runCatching {
            Files.walk(cache).use { stream ->
                stream.sorted(Comparator.reverseOrder()).forEach { p ->
                    if (p != cache) runCatching { Files.deleteIfExists(p) }
                }
            }
        }
    }

    private fun pickRoot(): Path {
        val candidates = candidateRoots()
        for (candidate in candidates) {
            val error = probeError(candidate)
            if (error == null) {
                if (candidate != candidates.first()) probeNotes.add("使用备用目录 $candidate")
                return candidate
            }
            probeNotes.add("跳过 $candidate（$error）")
        }
        return candidates.first()
    }

    /** 返回 null 表示可写，否则返回失败原因。 */
    private fun probeError(dir: Path): String? = try {
        Files.createDirectories(dir)
        ensureWritable(dir)
        null
    } catch (e: Exception) {
        (e::class.simpleName ?: "Error") + ": " + (e.message ?: "")
    }

    private fun candidateRoots(): List<Path> {
        val home = System.getProperty("user.home")
        val list = mutableListOf<Path>()
        // 优先用户目录：这样即使重新解压 zip / 覆盖程序目录，登录态和缓存也不会被一起删掉。
        System.getenv("APPDATA")?.takeIf { it.isNotBlank() }?.let { list.add(Path.of(it, "ListenTogether")) }
        System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { list.add(Path.of(it, "ListenTogether")) }
        list.add(Path.of(home, ".listentogether"))
        // 便携模式兜底：放在程序目录的上一级，重新解压覆盖 ListenTogether-windows-x64 时不会被删。
        exeSideRoot()?.let { list.add(it) }
        exeDirRoot()?.let { list.add(it) }
        System.getenv("TEMP")?.takeIf { it.isNotBlank() }?.let { list.add(Path.of(it, "ListenTogether")) }
        list.add(Path.of(System.getProperty("java.io.tmpdir"), "ListenTogether"))
        return list.distinct()
    }

    /** 程序目录的上一级 + userdata：解压出来的版本文件夹被整个替换时，这里的登录态还在。 */
    private fun exeSideRoot(): Path? = runCatching {
        appBaseDir()?.parent?.resolve("userdata")
    }.getOrNull()

    /** 程序目录本身的 userdata（最后兜底，兼容老版本）。 */
    private fun exeDirRoot(): Path? = runCatching {
        appBaseDir()?.resolve("userdata")
    }.getOrNull()

    private fun appBaseDir(): Path? = runCatching {
        val appPath = System.getProperty("jpackage.app-path")
        if (!appPath.isNullOrBlank()) Path.of(appPath).parent else Path.of(System.getProperty("user.dir"))
    }.getOrNull()

    private fun fallbackRoots(): List<Path> = candidateRoots().filter { it != root }

    /** 真正落一次盘再删掉，比 Files.isWritable 可靠（沙箱 ACL 下 isWritable 会误报 false）。 */
    private fun ensureWritable(dir: Path) {
        val probe = dir.resolve(".lt-write-probe")
        Files.writeString(probe, "1", StandardCharsets.UTF_8)
        Files.deleteIfExists(probe)
    }

    private fun canWrite(dir: Path): Boolean = runCatching {
        Files.createDirectories(dir)
        ensureWritable(dir)
        true
    }.getOrDefault(false)

    private fun appendLine(file: Path?, line: String) {
        if (file != null) {
            runCatching {
                Files.createDirectories(file.parent)
                Files.writeString(file, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            }
        }
        // 临时目录再写一份，方便找不到数据目录时也能拿到日志
        runCatching {
            val tmp = Path.of(System.getProperty("java.io.tmpdir"), "listentogether.log")
            Files.writeString(tmp, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        }
        println(line)
    }
}
